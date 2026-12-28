//! Each route relation as a shape: its stops in order, and the track between them.

use std::collections::{BTreeMap, HashMap};

use crate::build::Report;
use crate::format::{Kind, Line};
use crate::geo::{E7, meters_e7, reverses, simplify};
use crate::graph::{Graph, Path, Place};
use crate::osm::{ElementId, OsmData, Relation, STATIONS, Tags};
use crate::select::is_route;
use crate::square::Bounds;
use crate::stations::Groups;

/// How far a stop position or platform may be from the route's track.
const STOP_M: f64 = 150.0;
const PLATFORM_M: f64 = 300.0;
/// A platform this near one of the route's stops is that stop's, whatever it's called.
const OWN_PLATFORM_M: f64 = 250.0;
/// Track without stops shorter than this isn't worth a shape.
const SHORT_M: f64 = 200.0;

/// A shape before its stations and line have their final places in the file.
#[derive(Clone, Debug)]
pub(crate) struct Draft {
    /// Index into the groups of [`Groups`], and into `points`.
    pub stops: Vec<(usize, usize)>,
    pub points: Vec<E7>,
    pub gaps: Vec<usize>,
    pub relations: Vec<i64>,
}

/// The stop positions and platforms of a route, in its order.
pub(crate) fn stop_members(data: &OsmData, r: &Relation) -> (Vec<ElementId>, Vec<ElementId>) {
    let mut stops = Vec::new();
    let mut platforms = Vec::new();
    for m in &r.members {
        let tags = data.tags(m.id);
        let tagged = |key: &str, values: &[&str]| tags.is_some_and(|t| t.is(key, values));
        let is_node = matches!(m.id, ElementId::Node(_));
        if m.role.starts_with("platform")
            || tagged("railway", &["platform"])
            || tagged("public_transport", &["platform"]) && !tagged("railway", &["tram_stop"])
        {
            platforms.push(m.id);
        } else if is_node
            && (m.role.is_empty()
                || m.role.starts_with("stop")
                || tagged("railway", &["stop"])
                || tagged("railway", STATIONS)
                || tagged("public_transport", &["stop_position", "station"]))
        {
            stops.push(m.id);
        }
    }
    (stops, platforms)
}

pub(crate) struct Routes<'a> {
    pub data: &'a OsmData,
    pub graph: &'a Graph,
    pub groups: &'a Groups,
    pub inside: Bounds,
}

/// A stop of one route.
struct Stop {
    group: usize,
    id: ElementId,
    at: E7,
    /// Whether the stop before it is missing from the data, so the track from there leads elsewhere.
    after_missing: bool,
}

impl Routes<'_> {
    /// Every route's line and shapes, with doubles left out.
    pub(crate) fn lines(&self, report: &mut Report) -> Vec<(Line, Vec<Draft>)> {
        let mut masters: HashMap<i64, &Relation> = HashMap::new();
        for r in &self.data.relations {
            if r.tags.is("type", &["route_master"]) {
                for m in &r.members {
                    if let ElementId::Relation(id) = m.id {
                        masters.entry(id).or_insert(r);
                    }
                }
            }
        }
        let mut lines: BTreeMap<String, (Line, Vec<Draft>)> = BTreeMap::new();
        for r in self.data.relations.iter().filter(|r| is_route(r)) {
            report.routes += 1;
            if r.tags.out_of_use() {
                report.routes_out_of_use += 1;
                continue;
            }
            let Some(line) = line(r, masters.get(&r.id).copied()) else {
                report.routes_without_track += 1;
                continue;
            };
            let drafts = self.drafts(r, report);
            if drafts.is_empty() {
                continue;
            }
            let entry = lines
                .entry(line.id.clone())
                .or_insert_with(|| (line.clone(), Vec::new()));
            entry.0.color = entry.0.color.or(line.color);
            entry.0.operator = entry.0.operator.take().or(line.operator);
            entry.1.extend(drafts);
        }
        lines
            .into_values()
            .map(|(line, drafts)| (line, distinct(drafts)))
            .collect()
    }

    fn drafts(&self, r: &Relation, report: &mut Report) -> Vec<Draft> {
        let mut own = vec![false; self.data.ways.len()];
        let mut ways = Vec::new();
        for m in &r.members {
            if let ElementId::Way(id) = m.id
                && !m.role.starts_with("platform")
                && let Some(w) = self.data.way_index(id)
                && self.graph.is_track(w)
                && !own[w]
            {
                own[w] = true;
                ways.push(w);
            }
        }
        if ways.is_empty() {
            report.routes_without_track += 1;
            return Vec::new();
        }
        let stops = self.stops(r, report);
        if stops.len() < 2 {
            report.routes_without_stops += 1;
            return self.without_stops(r, &own, &ways);
        }
        let stops = in_order(stops, report);
        let places: Vec<Place> = stops
            .iter()
            .map(|s| {
                let (node, within) = match s.id {
                    ElementId::Node(id) => (Some(id), STOP_M),
                    _ => (None, PLATFORM_M),
                };
                self.graph.place(node, s.at, &own, &ways, within)
            })
            .collect();

        let mut drafts = Vec::new();
        let mut draft: Option<Draft> = None;
        for i in 0..stops.len() - 1 {
            let path = (!stops[i + 1].after_missing)
                .then(|| self.needed(&places[i], &places[i + 1], &own, &ways, report))
                .flatten();
            let Some(path) = path else {
                drafts.extend(draft.take());
                continue;
            };
            let d = draft.get_or_insert_with(|| Draft {
                stops: vec![(stops[i].group, 0)],
                points: vec![places[i].at],
                gaps: Vec::new(),
                relations: vec![r.id],
            });
            let start = d.points.len() - 1;
            d.gaps.extend(path.gaps.iter().map(|g| start + g));
            report.gaps += path.gaps.len();
            d.points.extend(&path.points[1..]);
            d.stops.push((stops[i + 1].group, d.points.len() - 1));
        }
        drafts.extend(draft);
        drafts.iter_mut().for_each(Draft::simplify);
        drafts
    }

    /// The path between two neighboring stops, if either is in the square, or the track between them is partly.
    fn needed(
        &self,
        a: &Place,
        b: &Place,
        own: &[bool],
        ways: &[usize],
        report: &mut Report,
    ) -> Option<Path> {
        let ends = self.inside.contains(a.at) || self.inside.contains(b.at);
        // Track that bends this far around the square between stops outside it isn't looked for.
        if !ends && !self.inside.near(a.at, b.at) {
            return None;
        }
        let Some(path) = self.graph.path(a, b, own, ways) else {
            report.routes_broken += 1;
            return None;
        };
        let crosses = || {
            path.points
                .windows(2)
                .enumerate()
                .any(|(i, w)| !path.gaps.contains(&i) && self.inside.crosses(w[0], w[1]))
        };
        (ends || crosses()).then_some(path)
    }

    /// The route's stops, one for each time it's at a station.
    fn stops(&self, r: &Relation, report: &mut Report) -> Vec<Stop> {
        let (positions, platforms) = stop_members(self.data, r);
        let mut find = |ids: Vec<ElementId>| {
            let mut out: Vec<Stop> = Vec::new();
            let mut after_missing = false;
            for id in ids {
                let Some(at) = self.data.middle(id) else {
                    report.stops_missing += 1;
                    after_missing = true;
                    continue;
                };
                let Some(group) = self.groups.of(id) else {
                    report.stops_unnamed += 1;
                    continue;
                };
                if out.last().is_none_or(|last| last.group != group) {
                    out.push(Stop {
                        group,
                        id,
                        at,
                        after_missing,
                    });
                }
                after_missing = false;
            }
            out
        };
        let mut stops = find(positions);
        let platforms = find(platforms);
        // Some stations have only a platform: put each after the stop of the platform before it.
        let mut before: Option<usize> = None;
        for platform in platforms {
            let own = |s: &Stop| {
                s.group == platform.group || meters_e7(s.at, platform.at) < OWN_PLATFORM_M
            };
            // The next one after the last, so a loop's second time at a station isn't taken for its first.
            let from = before.map_or(0, |b| b + 1);
            let known = (from..stops.len())
                .chain(0..from.min(stops.len()))
                .find(|&i| own(&stops[i]));
            before = Some(known.unwrap_or_else(|| {
                let platform = Stop {
                    after_missing: false,
                    ..platform
                };
                stops.insert(from, platform);
                from
            }));
        }
        // Both directions in one relation, out and back: one is enough.
        let n = stops.len();
        if n >= 5 && (0..n / 2).all(|i| stops[i].group == stops[n - 1 - i].group) {
            stops.truncate(n / 2 + 1);
        }
        stops
    }

    /// The parts of the route's track in the square.
    fn without_stops(&self, r: &Relation, own: &[bool], ways: &[usize]) -> Vec<Draft> {
        let mut drafts = Vec::new();
        for path in self.graph.ends(own, ways) {
            let mut runs: Vec<Vec<E7>> = vec![Vec::new()];
            for w in path.windows(2) {
                if let Some(run) = runs.last_mut()
                    && self.inside.crosses(w[0], w[1])
                {
                    if run.is_empty() {
                        run.push(w[0]);
                    }
                    run.push(w[1]);
                } else {
                    runs.push(Vec::new());
                }
            }
            for points in runs {
                if points
                    .windows(2)
                    .map(|w| meters_e7(w[0], w[1]))
                    .sum::<f64>()
                    < SHORT_M
                {
                    continue;
                }
                let mut draft = Draft {
                    stops: Vec::new(),
                    points,
                    gaps: Vec::new(),
                    relations: vec![r.id],
                };
                draft.simplify();
                drafts.push(draft);
            }
        }
        drafts
    }
}

/// Older relations list some or all stops in no order, so going through them doubles back.
/// Those are put in the order that's shortest, if that's much shorter.
fn in_order(mut stops: Vec<Stop>, report: &mut Report) -> Vec<Stop> {
    let turns = stops
        .windows(3)
        .filter(|w| reverses(w[0].at, w[1].at, w[2].at))
        .count();
    // A real route has a few terminals to reverse in, but hardly two. Long lists would take too long.
    if turns < 2 || stops.len() > 200 {
        return stops;
    }
    let points: Vec<E7> = stops.iter().map(|s| s.at).collect();
    let order = shortest_order(&points);
    let length = |order: &mut dyn Iterator<Item = usize>| {
        let mut last = None;
        order
            .map(|i| {
                last.replace(i)
                    .map_or(0.0, |l| meters_e7(points[l], points[i]))
            })
            .sum::<f64>()
    };
    if length(&mut order.iter().copied()) > 0.7 * length(&mut (0..points.len())) {
        return stops;
    }
    report.routes_reordered += 1;
    let mut place = vec![0; order.len()];
    for (new, &old) in order.iter().enumerate() {
        place[old] = new;
    }
    let mut old = 0..;
    stops.sort_by_cached_key(|_| old.next().map(|i: usize| place[i]));
    // The order no longer says which stops the missing ones were between.
    stops.iter_mut().for_each(|s| s.after_missing = false);
    stops.dedup_by_key(|s| s.group);
    stops
}

/// An order to go through the points that no reversal or move of a few in a row makes shorter,
/// starting from the order given.
fn shortest_order(points: &[E7]) -> Vec<usize> {
    let n = points.len();
    let mut order: Vec<usize> = (0..n).collect();
    // Going from or to nowhere, before the first or after the last, is free.
    let d = |a: Option<&usize>, b: Option<&usize>| match (a, b) {
        (Some(&a), Some(&b)) => meters_e7(points[a], points[b]),
        _ => 0.0,
    };
    // Each pass only shortens the order; the bound is for the time it may take.
    for _ in 0..50 {
        let mut better = false;
        for i in 0..n {
            for j in i + 1..n {
                let before = i.checked_sub(1).map(|b| order[b]);
                let old = d(before.as_ref(), order.get(i)) + d(order.get(j), order.get(j + 1));
                let new = d(before.as_ref(), order.get(j)) + d(order.get(i), order.get(j + 1));
                if new + 1.0 < old {
                    order[i..=j].reverse();
                    better = true;
                }
            }
        }
        for len in 1..=3.min(n - 1) {
            for i in 0..=n - len {
                let mut rest = order.clone();
                let moved: Vec<usize> = rest.drain(i..i + len).collect();
                let (first, last) = (moved.first(), moved.last());
                let cost = |k: usize| {
                    let before = k.checked_sub(1).map(|b| rest[b]);
                    let after = rest.get(k);
                    d(before.as_ref(), first) + d(last, after) - d(before.as_ref(), after)
                };
                let best = (0..=rest.len()).min_by(|&a, &b| cost(a).total_cmp(&cost(b)));
                if let Some(k) = best
                    && cost(k) + 1.0 < cost(i)
                {
                    rest.splice(k..k, moved);
                    order = rest;
                    better = true;
                }
            }
        }
        if !better {
            break;
        }
    }
    order
}

impl Draft {
    fn simplify(&mut self) {
        let mut fixed = vec![false; self.points.len()];
        self.stops.iter().for_each(|s| fixed[s.1] = true);
        for &g in &self.gaps {
            fixed[g] = true;
            fixed[g + 1] = true;
        }
        let keep = simplify(&self.points, |i| fixed[i]);
        let mut place = vec![0; self.points.len()];
        for (new, &old) in keep.iter().enumerate() {
            place[old] = new;
        }
        self.stops.iter_mut().for_each(|s| s.1 = place[s.1]);
        self.gaps.iter_mut().for_each(|g| *g = place[*g]);
        self.points = keep.into_iter().map(|i| self.points[i]).collect();
    }

    fn groups(&self) -> Vec<usize> {
        self.stops.iter().map(|s| s.0).collect()
    }
}

/// One of each order of stops, in either direction, and none that are only part of another.
fn distinct(mut drafts: Vec<Draft>) -> Vec<Draft> {
    // Longest first, then the most complete, so what's kept covers what's dropped.
    drafts.sort_by_key(|d| {
        (
            std::cmp::Reverse(d.stops.len()),
            d.gaps.len(),
            d.relations[0],
        )
    });
    let any_stops = drafts.iter().any(|d| !d.stops.is_empty());
    let mut kept: Vec<(Vec<usize>, Draft)> = Vec::new();
    for d in drafts {
        let groups = d.groups();
        let reverse: Vec<usize> = groups.iter().rev().copied().collect();
        if groups.is_empty() && any_stops {
            continue;
        }
        let covered = kept.iter_mut().find(|(other, k)| {
            if groups.is_empty() {
                return same_ends(&k.points, &d.points);
            }
            other
                .windows(groups.len())
                .any(|w| w == groups || w == reverse)
        });
        match covered {
            Some((_, k)) => k.relations.extend(d.relations),
            None => kept.push((groups, d)),
        }
    }
    kept.into_iter()
        .map(|(_, mut d)| {
            d.relations.sort_unstable();
            d.relations.dedup();
            d
        })
        .collect()
}

/// Whether two shapes without stops are likely the same track, in either direction.
fn same_ends(a: &[E7], b: &[E7]) -> bool {
    let near = |a: E7, b: E7| meters_e7(a, b) < PLATFORM_M;
    let (a0, a1, b0, b1) = (a[0], a[a.len() - 1], b[0], b[b.len() - 1]);
    near(a0, b0) && near(a1, b1) || near(a0, b1) && near(a1, b0)
}

fn line(r: &Relation, master: Option<&Relation>) -> Option<Line> {
    let master_tags = master.map(|m| &m.tags);
    let tag = |key: &str| {
        r.tags
            .get(key)
            .or_else(|| master_tags.and_then(|t| t.get(key)))
    };
    let kind = Kind::from_osm(r.tags.get("route")?)?;
    let reference = tag("ref");
    let system = tag("network").or_else(|| tag("operator"));
    let id = match (system, reference) {
        (Some(system), Some(reference)) => format!("{}/{system}/{reference}", kind.name()),
        _ => format!("relation/{}", master.map_or(r.id, |m| m.id)),
    };
    let name = reference.map(str::to_owned).unwrap_or_else(|| {
        let name = master_tags
            .and_then(|t| t.get("name"))
            .or_else(|| r.tags.get("name"));
        short_name(name.unwrap_or(""), &r.tags)
    });
    Some(Line {
        id,
        name,
        kind,
        color: tag("colour").and_then(color),
        operator: tag("operator").map(str::to_owned),
    })
}

/// `Northeast Regional` from `Amtrak Northeast Regional: Boston => Washington`.
fn short_name(name: &str, tags: &Tags) -> String {
    let mut short = name.split(':').next().unwrap_or("").trim();
    for system in ["network", "operator"] {
        if let Some(rest) = tags.get(system).and_then(|s| short.strip_prefix(s))
            && rest.starts_with(' ')
        {
            short = rest.trim_start();
        }
    }
    short.to_owned()
}

/// `#rrggbb`, `#rgb`, or one of the basic names.
fn color(value: &str) -> Option<[u8; 3]> {
    if let Some(hex) = value.strip_prefix('#') {
        let digits: Vec<u8> = hex
            .chars()
            .map(|c| c.to_digit(16).map(|d| d as u8))
            .collect::<Option<_>>()?;
        return match digits[..] {
            [r, g, b] => Some([r * 17, g * 17, b * 17]),
            [a, b, c, d, e, f] => Some([a * 16 + b, c * 16 + d, e * 16 + f]),
            _ => None,
        };
    }
    Some(match &*value.to_lowercase() {
        "black" => [0, 0, 0],
        "gray" | "grey" => [128, 128, 128],
        "silver" => [192, 192, 192],
        "white" => [255, 255, 255],
        "red" => [255, 0, 0],
        "maroon" => [128, 0, 0],
        "orange" => [255, 165, 0],
        "yellow" => [255, 255, 0],
        "olive" => [128, 128, 0],
        "lime" => [0, 255, 0],
        "green" => [0, 128, 0],
        "teal" => [0, 128, 128],
        "aqua" | "cyan" => [0, 255, 255],
        "blue" => [0, 0, 255],
        "navy" => [0, 0, 128],
        "purple" => [128, 0, 128],
        "fuchsia" | "magenta" => [255, 0, 255],
        "pink" => [255, 192, 203],
        "brown" => [165, 42, 42],
        _ => return None,
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn order() {
        // A line heading north with its stops shuffled, and one out of place in another.
        for shuffled in [vec![4, 0, 3, 1, 5, 2, 7, 6], vec![0, 1, 2, 6, 3, 4, 5, 7]] {
            let points: Vec<E7> = shuffled.iter().map(|i| (i * 100_000, i * 7_000)).collect();
            let mut found: Vec<i32> = shortest_order(&points)
                .iter()
                .map(|&i| shuffled[i])
                .collect();
            if found[0] > found[1] {
                found.reverse();
            }
            assert_eq!(found, (0..8).collect::<Vec<_>>());
        }
    }

    #[test]
    fn colors() {
        assert_eq!(color("#DB5450"), Some([0xdb, 0x54, 0x50]));
        assert_eq!(color("#fa0"), Some([255, 170, 0]));
        assert_eq!(color("Red"), Some([255, 0, 0]));
        for none in ["", "#", "#12", "#\u{e9}abcd", "mauve-ish"] {
            assert_eq!(color(none), None, "{none}");
        }
    }
}
