//! All physical track in a square.

use std::collections::HashMap;

use crate::format::{Kind, Track};
use crate::geo::{E7, rounded, simplify};
use crate::osm::{OsmData, TRACK, Tags, Way};
use crate::square::Bounds;

pub(crate) fn is_track(tags: &Tags) -> bool {
    tags.is("railway", TRACK) && !tags.out_of_use() && tags.get("service") != Some("display")
}

/// What must match for two ways to be one track.
#[derive(Clone, Copy, PartialEq)]
struct Attributes {
    kind: Kind,
    underground: bool,
    service: bool,
    max_speed: Option<f64>,
}

/// The track, cut to one point past the square on each side.
pub(crate) fn tracks(data: &OsmData, inside: Bounds) -> Vec<Track> {
    let mut chains = Vec::new();
    let mut uses: HashMap<i64, u32> = HashMap::new();
    for way in data.ways.iter().filter(|w| is_track(&w.tags)) {
        let Some(attributes) = attributes(&way.tags) else {
            continue;
        };
        for run in runs(data, way, inside) {
            for &(id, _) in &run {
                *uses.entry(id).or_default() += 1;
            }
            chains.push((attributes, run));
        }
    }
    chain(&mut chains);
    chains
        .into_iter()
        .map(|(attributes, run)| {
            let points: Vec<E7> = run.iter().map(|&(_, at)| at).collect();
            // Where three or more ways meet is a switch or a crossing, kept so the tracks still meet there.
            let keep = simplify(&points, |i| uses[&run[i].0] > 2);
            Track {
                kind: attributes.kind,
                underground: attributes.underground,
                service: attributes.service,
                max_speed: attributes.max_speed,
                points: keep.into_iter().map(|i| rounded(points[i])).collect(),
            }
        })
        .collect()
}

fn attributes(tags: &Tags) -> Option<Attributes> {
    Some(Attributes {
        kind: Kind::from_osm(tags.get("railway")?)?,
        underground: tags.yes("tunnel") || tags.get("location") == Some("underground"),
        service: tags.yes("service") || tags.is("usage", &["industrial", "military", "test"]),
        max_speed: tags.get("maxspeed").and_then(max_speed),
    })
}

/// The parts of a way in the square, with the segments that cross its edge kept whole.
fn runs(data: &OsmData, way: &Way, inside: Bounds) -> Vec<Vec<(i64, E7)>> {
    let mut runs = Vec::new();
    let mut run: Vec<(i64, E7)> = Vec::new();
    let mut last: Option<(i64, E7)> = None;
    for &id in &way.nodes {
        let next = data.node(id).map(|n| (id, n.at));
        match (last, next) {
            (Some(a), Some(b)) if inside.crosses(a.1, b.1) => {
                if run.is_empty() {
                    run.push(a);
                }
                run.push(b);
            }
            _ => {
                if !run.is_empty() {
                    runs.push(std::mem::take(&mut run));
                }
            }
        }
        last = next;
    }
    if !run.is_empty() {
        runs.push(run);
    }
    runs
}

/// Joins runs end to end wherever exactly two with the same attributes meet, which a long track's many ways do.
fn chain(chains: &mut Vec<(Attributes, Vec<(i64, E7)>)>) {
    let mut ends: HashMap<i64, Vec<usize>> = HashMap::new();
    let mut inner: HashMap<i64, u32> = HashMap::new();
    for (i, (_, run)) in chains.iter().enumerate() {
        ends.entry(run[0].0).or_default().push(i);
        ends.entry(run[run.len() - 1].0).or_default().push(i);
        for (id, _) in &run[1..run.len() - 1] {
            *inner.entry(*id).or_default() += 1;
        }
    }
    let mut used = vec![false; chains.len()];
    let mut out = Vec::new();
    for i in 0..chains.len() {
        if used[i] {
            continue;
        }
        used[i] = true;
        let (attributes, mut run) = (chains[i].0, std::mem::take(&mut chains[i].1));
        // Extend the far end until it can't be, then turn around and do the other.
        for _ in 0..2 {
            loop {
                let end = run[run.len() - 1].0;
                let next = match ends[&end][..] {
                    [a, b] if !inner.contains_key(&end) => [a, b].into_iter().find(|&j| !used[j]),
                    _ => None,
                };
                let Some(j) = next.filter(|&j| chains[j].0 == attributes) else {
                    break;
                };
                used[j] = true;
                let mut more = std::mem::take(&mut chains[j].1);
                if more[0].0 != end {
                    more.reverse();
                }
                run.extend(more.drain(1..));
            }
            run.reverse();
        }
        out.push((attributes, run));
    }
    *chains = out;
}

/// m/s from a `maxspeed` value: `80`, `50 mph`, `40 km/h`. Of several (`50;30`), the highest.
fn max_speed(value: &str) -> Option<f64> {
    value
        .split(';')
        .filter_map(|part| {
            let part = part.trim();
            let digits = part
                .find(|c: char| !c.is_ascii_digit() && c != '.')
                .unwrap_or(part.len());
            let (number, unit) = part.split_at(digits);
            let per = match unit.trim() {
                "" | "km/h" | "kmh" | "kph" => 1.0 / 3.6,
                "mph" => 0.44704,
                "knots" => 1852.0 / 3600.0,
                _ => return None,
            };
            let speed = number.parse::<f64>().ok()? * per;
            // No train is faster than 200 m/s, and 0 isn't a limit.
            (0.1..200.0)
                .contains(&speed)
                .then(|| (speed * 100.0).round() / 100.0)
        })
        .max_by(f64::total_cmp)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn speeds() {
        assert_eq!(max_speed("80"), Some(22.22));
        assert_eq!(max_speed("50 mph"), Some(22.35));
        assert_eq!(max_speed("50mph"), Some(22.35));
        assert_eq!(max_speed("40 km/h; 60 km/h"), Some(16.67));
        for none in [
            "",
            "signals",
            "none",
            "mph",
            "-5",
            "1e9",
            "0",
            "9999999999",
            "\u{20ac}5",
        ] {
            assert_eq!(max_speed(none), None, "{none}");
        }
    }
}
