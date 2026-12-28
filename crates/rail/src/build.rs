//! From OpenStreetMap elements to a square's region.

use std::collections::BTreeSet;

use crate::format::{Region, Shape, ShapeStop, Station, along};
use crate::geo::rounded;
use crate::graph::Graph;
use crate::osm::OsmData;
use crate::routes::{Routes, stop_members};
use crate::select::{is_route, select};
use crate::square::Square;
use crate::{stations, tracks};

/// What was found wrong in the data, all of it worked around or left out.
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
pub struct Report {
    /// Route relations in the square, including those below.
    pub routes: usize,
    /// Skipped: planned or closed.
    pub routes_out_of_use: usize,
    /// Skipped: no track of theirs is in the data.
    pub routes_without_track: usize,
    /// Track only: OpenStreetMap lists fewer than two stops.
    pub routes_without_stops: usize,
    /// Stops were listed out of order, and put in order along the track.
    pub routes_reordered: usize,
    /// Pairs of neighboring stops that the track doesn't connect, so the shape is cut there.
    pub routes_broken: usize,
    /// Places where a little of a route's track is missing, or goes past the data, so a straight line stands in.
    pub gaps: usize,
    /// Stops that aren't in the data.
    pub stops_missing: usize,
    /// Stops left out for having no name, nor anything named nearby.
    pub stops_unnamed: usize,
}

/// Builds a square's region, from the answer to its Overpass query or any larger data.
pub fn build(data: &OsmData, square: Square) -> (Region, Report) {
    let data = if normal(data) {
        select(data, square)
    } else {
        let mut data = data.clone();
        data.normalize();
        select(&data, square)
    };
    let inside = square.bounds();
    let mut report = Report::default();
    let mut stops = Vec::new();
    for r in data.relations.iter().filter(|r| is_route(r)) {
        let (positions, platforms) = stop_members(&data, r);
        stops.extend(positions);
        stops.extend(platforms);
    }
    let groups = stations::groups(&data, &stops);
    let graph = Graph::new(&data);
    let lines = Routes {
        data: &data,
        graph: &graph,
        groups: &groups,
        inside,
    }
    .lines(&mut report);

    // Stations here, and those the lines go to next.
    let used: BTreeSet<usize> = lines
        .iter()
        .flat_map(|(_, drafts)| drafts)
        .flat_map(|d| d.stops.iter().map(|s| s.0))
        .collect();
    let mut place = vec![usize::MAX; groups.groups.len()];
    let mut region = Region {
        squares: vec![square],
        ..Region::default()
    };
    for (i, group) in groups.groups.iter().enumerate() {
        if used.contains(&i) || group.station && inside.contains(group.at) {
            place[i] = region.stations.len();
            region.stations.push(Station {
                name: group.name.clone(),
                at: rounded(group.at),
                lines: Vec::new(),
            });
        }
    }
    for (line, drafts) in lines {
        let index = region.lines.len();
        region.lines.push(line);
        for d in drafts {
            let points: Vec<(f64, f64)> = d.points.into_iter().map(rounded).collect();
            region.shapes.push(Shape {
                line: index,
                along: along(&points),
                points,
                stops: d
                    .stops
                    .into_iter()
                    .map(|(group, point)| ShapeStop {
                        station: place[group],
                        point,
                    })
                    .collect(),
                gaps: d.gaps,
                relations: d.relations,
            });
        }
    }
    region.list_lines();
    region.tracks = tracks::tracks(&data, inside);
    (region, report)
}

/// Whether the elements are sorted, with none repeated.
fn normal(data: &OsmData) -> bool {
    data.nodes.is_sorted_by(|a, b| a.id < b.id)
        && data.ways.is_sorted_by(|a, b| a.id < b.id)
        && data.relations.is_sorted_by(|a, b| a.id < b.id)
}

impl Region {
    /// Fills in each station's lines from the shapes that stop there.
    pub(crate) fn list_lines(&mut self) {
        self.stations.iter_mut().for_each(|s| s.lines.clear());
        for shape in &self.shapes {
            for stop in &shape.stops {
                self.stations[stop.station].lines.push(shape.line);
            }
        }
        for station in &mut self.stations {
            station.lines.sort_unstable();
            station.lines.dedup();
        }
    }
}
