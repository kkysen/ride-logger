//! The elements [`crate::overpass_query`] asks for, chosen from any larger data.

use std::collections::HashSet;

use crate::osm::{ElementId, OsmData, ROUTES, Relation, STATIONS, TRACK, Way};
use crate::square::{Bounds, Square};

/// What the Overpass query for the square gives, from data with at least that. Needs `data` normalized.
/// Selecting again changes nothing.
pub fn select(data: &OsmData, square: Square) -> OsmData {
    let inside = square.bounds();
    let near = inside.padded();
    let crosses = |way: &Way, b: Bounds| crosses(data, way, b);

    let track: HashSet<i64> = data
        .ways
        .iter()
        .filter(|w| w.tags.is("railway", TRACK) && crosses(w, inside))
        .map(|w| w.id)
        .collect();
    let mut ways = track.clone();
    let mut relations: HashSet<i64> = HashSet::new();
    let mut points: HashSet<i64> = HashSet::new();
    let mut outlines: HashSet<i64> = HashSet::new();
    let near_way = |id: i64| {
        data.way_index(id)
            .is_some_and(|i| crosses(&data.ways[i], near))
    };
    let near_node = |id: i64| data.node(id).is_some_and(|n| near.contains(n.at));

    for r in data.relations.iter().filter(|r| is_route(r)) {
        let on_track = |id: ElementId| matches!(id, ElementId::Way(w) if track.contains(&w));
        if !r.members.iter().any(|m| on_track(m.id)) {
            continue;
        }
        relations.insert(r.id);
        for m in &r.members {
            match m.id {
                ElementId::Node(id) => {
                    points.insert(id);
                }
                ElementId::Way(id) => {
                    if near_way(id) {
                        ways.insert(id);
                    }
                }
                ElementId::Relation(id) => {
                    if data.relation(id).is_some_and(|r| r.tags.platform_outline()) {
                        outlines.insert(id);
                    }
                }
            }
        }
    }
    let routes = relations.clone();

    points.extend(
        data.nodes
            .iter()
            .filter(|n| n.tags.is("railway", STATIONS) && near.contains(n.at))
            .map(|n| n.id),
    );
    ways.extend(
        data.ways
            .iter()
            .filter(|w| w.tags.is("railway", STATIONS) && crosses(w, near))
            .map(|w| w.id),
    );
    for r in &data.relations {
        let is_near = |id: ElementId| match id {
            ElementId::Node(id) => near_node(id),
            ElementId::Way(id) => near_way(id),
            ElementId::Relation(_) => false,
        };
        if r.tags.is("railway", STATIONS) && r.members.iter().any(|m| is_near(m.id)) {
            outlines.insert(r.id);
        }
    }
    for r in outlines.iter().filter_map(|&id| data.relation(id)) {
        for m in &r.members {
            if let ElementId::Way(id) = m.id
                && near_way(id)
            {
                ways.insert(id);
            }
        }
    }
    for r in &data.relations {
        let chosen = |id: ElementId| match id {
            ElementId::Node(id) => points.contains(&id),
            ElementId::Way(id) => ways.contains(&id),
            ElementId::Relation(id) => outlines.contains(&id),
        };
        let has_route =
            |id: ElementId| matches!(id, ElementId::Relation(id) if routes.contains(&id));
        if r.tags.is("public_transport", &["stop_area"]) && r.members.iter().any(|m| chosen(m.id))
            || r.tags.is("type", &["route_master"]) && r.members.iter().any(|m| has_route(m.id))
        {
            relations.insert(r.id);
        }
    }
    relations.extend(outlines);

    let ways: Vec<Way> = data
        .ways
        .iter()
        .filter(|w| ways.contains(&w.id))
        .cloned()
        .collect();
    points.extend(ways.iter().flat_map(|w| &w.nodes));
    OsmData {
        nodes: data
            .nodes
            .iter()
            .filter(|n| points.contains(&n.id))
            .cloned()
            .collect(),
        ways,
        relations: data
            .relations
            .iter()
            .filter(|r| relations.contains(&r.id))
            .cloned()
            .collect(),
    }
}

pub(crate) fn is_route(r: &Relation) -> bool {
    r.tags.is("type", &["route"]) && r.tags.is("route", ROUTES)
}

pub(crate) fn crosses(data: &OsmData, way: &Way, bounds: Bounds) -> bool {
    let mut last = None;
    way.nodes.iter().any(|&n| {
        let at = data.node(n).map(|n| n.at);
        let hit = match (last, at) {
            (Some(a), Some(b)) => bounds.crosses(a, b),
            (None, Some(b)) => bounds.contains(b),
            _ => false,
        };
        last = at;
        hit
    })
}
