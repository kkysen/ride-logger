//! Which stop positions, platforms, and station points are one station.

use std::collections::{BTreeMap, HashMap};

use crate::geo::{E7, meters_e7};
use crate::osm::{ElementId, OsmData, STATIONS};

/// How near (m) things of the same name must be to be one station.
/// 23 St's stations on neighboring avenues in New York are 280 m apart.
const SAME_NAME_M: f64 = 200.0;
/// The same for two mapped as whole stations, which are only drawn twice where they're one place:
/// 50 St's on Broadway and on 8 Av are 200 m apart, and not connected.
const SAME_STATION_M: f64 = 100.0;
/// How far a stop may be from its station's point: half a long platform and a concourse.
const STATION_M: f64 = 500.0;
/// How far a stop may be from a station whose name only contains its own (`Trenton` and `Trenton Transit Center`).
const PART_NAME_M: f64 = 250.0;
/// How far an unnamed stop may be from the named one it's part of.
const UNNAMED_M: f64 = 150.0;
/// A `uic_ref` is one station's, but it's typed by hand.
const UIC_M: f64 = 1000.0;

#[derive(Clone, Debug)]
pub(crate) struct Group {
    pub name: String,
    pub at: E7,
    /// Whether it's mapped as a station, not only as a stop of some route.
    pub station: bool,
}

pub(crate) struct Groups {
    pub groups: Vec<Group>,
    of: HashMap<ElementId, usize>,
}

impl Groups {
    /// The element's station; none if it has no name, nor anything named nearby.
    pub(crate) fn of(&self, id: ElementId) -> Option<usize> {
        self.of.get(&id).copied()
    }
}

struct Item {
    id: ElementId,
    at: E7,
    name: Option<String>,
    words: Vec<String>,
    station: bool,
    tram: bool,
}

struct Union(Vec<usize>, Vec<bool>);

impl Union {
    fn find(&mut self, mut i: usize) -> usize {
        while self.0[i] != i {
            self.0[i] = self.0[self.0[i]];
            i = self.0[i];
        }
        i
    }

    fn join(&mut self, a: usize, b: usize) {
        let (a, b) = (self.find(a), self.find(b));
        let (low, high) = (a.min(b), a.max(b));
        self.0[high] = low;
        self.1[low] |= self.1[high];
    }

    /// Whether anything joined with it is mapped as a station.
    fn has_station(&mut self, i: usize) -> bool {
        let root = self.find(i);
        self.1[root]
    }
}

/// Groups everything mapped as a station with `stops`, the routes' stop positions and platforms.
pub(crate) fn groups(data: &OsmData, stops: &[ElementId]) -> Groups {
    let nodes = data.nodes.iter().map(|n| (ElementId::Node(n.id), &n.tags));
    let ways = data.ways.iter().map(|w| (ElementId::Way(w.id), &w.tags));
    let relations = data
        .relations
        .iter()
        .map(|r| (ElementId::Relation(r.id), &r.tags));
    let mut all: BTreeMap<ElementId, bool> = stops.iter().map(|&id| (id, false)).collect();
    for (id, tags) in nodes.chain(ways).chain(relations) {
        if tags.is("railway", STATIONS) && !tags.out_of_use() {
            all.insert(id, true);
        }
    }
    let items: Vec<Item> = all
        .into_iter()
        .filter_map(|(id, station)| {
            let name = data.tags(id).and_then(|t| t.get("name")).map(str::to_owned);
            Some(Item {
                id,
                at: data.middle(id)?,
                words: words(name.as_deref().unwrap_or("")),
                name,
                station,
                tram: data
                    .tags(id)
                    .is_some_and(|t| t.is("railway", &["tram_stop"])),
            })
        })
        .collect();
    let index: HashMap<ElementId, usize> =
        items.iter().enumerate().map(|(i, x)| (x.id, i)).collect();
    let mut union = Union(
        (0..items.len()).collect(),
        items.iter().map(|i| i.station).collect(),
    );

    let mut areas: Vec<(usize, &str)> = Vec::new();
    for r in &data.relations {
        if !r.tags.is("public_transport", &["stop_area"]) {
            continue;
        }
        let mut members = r.members.iter().filter_map(|m| index.get(&m.id).copied());
        let Some(first) = members.next() else {
            continue;
        };
        members.for_each(|m| union.join(first, m));
        areas.extend(r.tags.get("name").map(|name| (first, name)));
    }
    by_reference(data, &items, &mut union);
    by_name(&items, &mut union);
    by_place(&items, &mut union);
    collect(&items, union, &areas)
}

fn by_reference(data: &OsmData, items: &[Item], union: &mut Union) {
    let mut references: HashMap<&str, usize> = HashMap::new();
    for (i, item) in items.iter().enumerate() {
        let Some(uic) = data.tags(item.id).and_then(|t| t.get("uic_ref")) else {
            continue;
        };
        let first = *references.entry(uic).or_insert(i);
        if meters_e7(items[first].at, item.at) < UIC_M {
            union.join(first, i);
        }
    }
}

/// Stops with stations of the same name, then stops with each other.
fn by_name(items: &[Item], union: &mut Union) {
    let mut names: BTreeMap<&[String], Vec<usize>> = BTreeMap::new();
    for (i, item) in items.iter().enumerate() {
        if !item.words.is_empty() {
            names.entry(&item.words).or_default().push(i);
        }
    }
    for same in names.values() {
        let apart = |a: usize, b: usize| meters_e7(items[a].at, items[b].at);
        let (stations, stops): (Vec<usize>, Vec<usize>) =
            same.iter().partition(|&&i| items[i].station);
        for (k, &a) in stations.iter().enumerate() {
            for &b in &stations[k + 1..] {
                // Each direction's tram stop is its own point, though.
                let limit = if items[a].tram || items[b].tram {
                    SAME_NAME_M
                } else {
                    SAME_STATION_M
                };
                if apart(a, b) < limit {
                    union.join(a, b);
                }
            }
        }
        for &stop in &stops {
            if union.has_station(stop) {
                continue;
            }
            let nearest = stations
                .iter()
                .map(|&s| (apart(stop, s), s))
                .min_by(|a, b| a.0.total_cmp(&b.0));
            if let Some((_, s)) = nearest.filter(|n| n.0 < STATION_M) {
                union.join(stop, s);
            }
        }
        let alone: Vec<usize> = stops
            .into_iter()
            .filter(|&s| !union.has_station(s))
            .collect();
        for (k, &a) in alone.iter().enumerate() {
            for &b in &alone[k + 1..] {
                if apart(a, b) < SAME_NAME_M {
                    union.join(a, b);
                }
            }
        }
    }
}

/// Stops still without a station: with one whose name has theirs in it; unnamed ones with whatever is nearest.
fn by_place(items: &[Item], union: &mut Union) {
    for (i, item) in items.iter().enumerate() {
        if item.station && item.name.is_some() || union.has_station(i) {
            continue;
        }
        let limit = if item.name.is_some() {
            PART_NAME_M
        } else {
            UNNAMED_M
        };
        let nearest = items
            .iter()
            .enumerate()
            .filter(|(j, other)| {
                // 1e-7 degrees of latitude is about 1.1 cm.
                *j != i
                    && (i64::from(other.at.0) - i64::from(item.at.0)).abs() < (limit * 100.0) as i64
                    && if item.name.is_some() {
                        other.station && part_of(&item.words, &other.words)
                    } else {
                        other.name.is_some()
                    }
            })
            .map(|(j, other)| (meters_e7(item.at, other.at), j))
            .min_by(|a, b| a.0.total_cmp(&b.0));
        if let Some((_, j)) = nearest.filter(|n| n.0 < limit) {
            union.join(i, j);
        }
    }
}

fn collect(items: &[Item], mut union: Union, areas: &[(usize, &str)]) -> Groups {
    let mut members: BTreeMap<usize, Vec<usize>> = BTreeMap::new();
    for i in 0..items.len() {
        members.entry(union.find(i)).or_default().push(i);
    }
    let mut area_names: HashMap<usize, &str> = HashMap::new();
    for &(i, name) in areas {
        area_names.entry(union.find(i)).or_insert(name);
    }
    let mut out = Groups {
        groups: Vec::new(),
        of: HashMap::new(),
    };
    for (root, members) in members {
        let names = |wanted: &dyn Fn(&Item) -> bool| {
            commonest(
                members
                    .iter()
                    .map(|&i| &items[i])
                    .filter(|i| wanted(i))
                    .filter_map(|i| i.name.as_deref()),
            )
        };
        let is_node = |i: &Item| matches!(i.id, ElementId::Node(_));
        let name = names(&|i| i.station)
            .or(area_names.get(&root).copied())
            .or_else(|| names(&is_node))
            .or_else(|| names(&|_| true));
        let Some(name) = name else { continue };
        // Trains stop at stop positions; a station's own point can be at its entrance.
        let middle = |wanted: &dyn Fn(&Item) -> bool| {
            let (mut n, mut lat, mut lon) = (0, 0, 0);
            for item in members.iter().map(|&i| &items[i]).filter(|i| wanted(i)) {
                n += 1;
                lat += i64::from(item.at.0);
                lon += i64::from(item.at.1);
            }
            (n > 0).then(|| ((lat / n) as i32, (lon / n) as i32))
        };
        let Some(at) = middle(&|i| !i.station && is_node(i)).or_else(|| middle(&|_| true)) else {
            continue;
        };
        for &i in &members {
            out.of.insert(items[i].id, out.groups.len());
        }
        out.groups.push(Group {
            name: name.to_owned(),
            at,
            station: members.iter().any(|&i| items[i].station),
        });
    }
    out
}

/// The most frequent, or the first of those.
fn commonest<'a>(names: impl Iterator<Item = &'a str>) -> Option<&'a str> {
    let mut counts: Vec<(&str, u32)> = Vec::new();
    for name in names {
        match counts.iter_mut().find(|c| c.0 == name) {
            Some(c) => c.1 += 1,
            None => counts.push((name, 1)),
        }
    }
    let most = counts.iter().map(|c| c.1).max()?;
    counts.into_iter().find(|c| c.1 == most).map(|c| c.0)
}

/// A name's words, so different ways to write it compare equal.
pub(crate) fn words(name: &str) -> Vec<String> {
    let all: Vec<String> = name
        .replace('&', " and ")
        .split(|c: char| !c.is_alphanumeric())
        .filter(|w| !w.is_empty())
        .map(|w| match &*w.to_lowercase() {
            "street" => "st".to_owned(),
            "avenue" | "ave" => "av".to_owned(),
            other => other.to_owned(),
        })
        .collect();
    let without: Vec<String> = all.iter().filter(|w| *w != "station").cloned().collect();
    if without.is_empty() { all } else { without }
}

/// Whether one name is a longer way to say the other, rather than an intersection with it.
pub(crate) fn part_of(a: &[String], b: &[String]) -> bool {
    let (short, long) = if a.len() < b.len() { (a, b) } else { (b, a) };
    let crossing = |w: &String| w == "and" || w == "at";
    !short.is_empty()
        && long.windows(short.len()).any(|w| w == short)
        && long.iter().any(crossing) == short.iter().any(crossing)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn names() {
        assert_eq!(words("23rd Street Station"), words("23rd St"));
        assert_eq!(words("Station"), ["station"]);
        let part = |a: &str, b: &str| part_of(&words(a), &words(b));
        assert!(part("Trenton", "Trenton Transit Center"));
        assert!(part(
            "30th Street",
            "William H Gray III 30th Street Station"
        ));
        assert!(!part("36th St", "Lancaster Av & 36th St"));
        assert!(!part("1 Av", "21 Av"));
    }
}
