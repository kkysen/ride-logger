//! The stations and tracks known: New York's, built in, and those of the map squares loaded ([`load`]),
//! from OpenStreetMap (`ride-rail`).
//!
//! New York's come first and stay as they are: a square's station by one of theirs isn't added,
//! so rides there read the same with its squares loaded as without.

use std::collections::HashMap;
use std::sync::{OnceLock, RwLock};

use ride_rail::{Kind, Region};

use crate::stations::{self, Station, meters};
use crate::track::{self, Shape, TrackGrid};
use crate::trips;

/// A list for each station, worked out once it's asked for.
pub(crate) type Kept<T> = Vec<OnceLock<Vec<T>>>;

#[derive(Default)]
pub(crate) struct World {
    pub stations: Vec<Station>,
    /// Stop IDs and positions: the GTFS parent stations, and `osm:` ones for the squares' stations.
    pub stops: Vec<(String, f64, f64)>,
    pub shapes: Vec<Shape>,
    /// [`Self::shapes`] by place, with each line's name.
    pub grid: OnceLock<(TrackGrid, Vec<String>)>,
    /// The squares' track, but not yards and sidings.
    pub rail: RailGrid,
    pub complex_lines: Kept<String>,
    pub same_spot_lines: Kept<String>,
    pub stop_ids: Kept<&'static str>,
    pub own_stop_ids: Kept<&'static str>,
}

/// A point of the squares' track, for finding what's near a place (see [`rail_near`]).
pub(crate) struct RailPoint {
    at: (f64, f64),
    train: bool,
    open: bool,
    max_speed_mps: Option<f64>,
}

/// By cell of [`RAIL_CELL_DEG`].
pub(crate) type RailGrid = HashMap<(i32, i32), Vec<RailPoint>>;

const RAIL_CELL_DEG: f64 = 1e-3;
/// Track points are at most this far apart (m).
const RAIL_STEP_M: f64 = 10.0;

fn rail_cell(at: (f64, f64)) -> (i32, i32) {
    let cell = |deg: f64| (deg / RAIL_CELL_DEG).floor() as i32;
    (cell(at.0), cell(at.1))
}

/// How far (m) the nearest open track of the squares is from a place, if within about 100 m:
/// a railroad's, and any other's (a subway, a tram).
#[derive(Clone, Copy, Debug, Default, PartialEq)]
pub(crate) struct RailNear {
    pub train_m: Option<f64>,
    pub other_m: Option<f64>,
}

pub(crate) fn rail_near(at: (f64, f64)) -> RailNear {
    let rail = &world().rail;
    let mut near = RailNear::default();
    if rail.is_empty() {
        return near;
    }
    let (ca, co) = rail_cell(at);
    for cell in (-1..=1).flat_map(|a| (-1..=1).map(move |o| (ca + a, co + o))) {
        for p in rail.get(&cell).into_iter().flatten().filter(|p| p.open) {
            let best = if p.train {
                &mut near.train_m
            } else {
                &mut near.other_m
            };
            let d = meters(at, p.at);
            *best = Some(best.map_or(d, |b| b.min(d)));
        }
    }
    near
}

/// How far around the last place known (degrees) [`max_speed_near`] looks: about 5 km, past a tunnel's far end.
const LIMIT_WITHIN_DEG: f64 = 0.045;

/// The highest speed limit (m/s) of the squares' track around a place, a railroad's or any other's.
pub(crate) fn max_speed_near(at: (f64, f64), train: bool) -> Option<f64> {
    let rail = &world().rail;
    if rail.is_empty() {
        return None;
    }
    let (ca, co) = rail_cell(at);
    let n = (LIMIT_WITHIN_DEG / RAIL_CELL_DEG) as i32;
    (-n..=n)
        .flat_map(|a| (-n..=n).map(move |o| (ca + a, co + o)))
        .filter_map(|cell| rail.get(&cell))
        .flatten()
        .filter(|p| p.train == train)
        .filter_map(|p| p.max_speed_mps)
        .reduce(f64::max)
}

static WORLD: RwLock<Option<&'static World>> = RwLock::new(None);

/// What's loaded now. One replaced since is never freed, so its stations are still good.
pub(crate) fn world() -> &'static World {
    if let Some(world) = *WORLD.read().unwrap_or_else(|e| e.into_inner()) {
        return world;
    }
    let mut world = WORLD.write().unwrap_or_else(|e| e.into_inner());
    world.get_or_insert_with(|| kept(new_york()))
}

/// Sets the squares known besides New York's own data: all of them, already joined ([`ride_rail::join`]),
/// in place of any loaded before.
/// The ones before are never freed, so this is for once a ride or a new square, not for every fix.
pub fn load(region: &Region) {
    let mut world = new_york();
    add(&mut world, region);
    *WORLD.write().unwrap_or_else(|e| e.into_inner()) = Some(kept(world));
}

/// [`load`]s squares' files, all of them or, on an error, none.
pub fn load_files<T: AsRef<[u8]>>(files: impl IntoIterator<Item = T>) -> anyhow::Result<()> {
    let regions = files
        .into_iter()
        .map(|f| Region::decode(f.as_ref()))
        .collect::<anyhow::Result<Vec<_>>>()?;
    load(&ride_rail::join(&regions));
    Ok(())
}

fn new_york() -> World {
    World {
        stations: stations::new_york(),
        stops: trips::new_york_stops(),
        shapes: track::new_york_shapes(),
        ..World::default()
    }
}

fn kept(mut world: World) -> &'static World {
    fn empty<T>(n: usize) -> Kept<T> {
        (0..n).map(|_| OnceLock::new()).collect()
    }
    let n = world.stations.len();
    world.complex_lines = empty(n);
    world.same_spot_lines = empty(n);
    world.stop_ids = empty(n);
    world.own_stop_ids = empty(n);
    Box::leak(Box::new(world))
}

fn add(world: &mut World, region: &Region) {
    let own = world.stations.len();
    let id = |i: usize| format!("osm:{i}");
    for (i, s) in region.stations.iter().enumerate() {
        world.stops.push((id(i), s.at.0, s.at.1));
        let by_new_yorks = world.stations[..own]
            .iter()
            .any(|n| meters(s.at, (n.lat, n.lon)) <= stations::COMPLEX_M);
        if !by_new_yorks {
            let mut lines: Vec<String> = s
                .lines
                .iter()
                .map(|&l| region.lines[l].name.clone())
                .collect();
            lines.sort();
            lines.dedup();
            world.stations.push(Station {
                name: s.name.clone(),
                lines: stations::in_order(lines),
                lat: s.at.0,
                lon: s.at.1,
                mapped: true,
            });
        }
    }
    let new_yorks = |i: usize| {
        let at = region.stations[i].at;
        world.stations[..own]
            .iter()
            .any(|n| meters(at, (n.lat, n.lon)) <= stations::COMPLEX_M)
    };
    for t in region.tracks.iter().filter(|t| !t.service) {
        for w in t.points.windows(2) {
            let n = (meters(w[0], w[1]) / RAIL_STEP_M).ceil().max(1.0) as usize;
            for i in 0..n {
                let f = i as f64 / n as f64;
                let at = (
                    w[0].0 + (w[1].0 - w[0].0) * f,
                    w[0].1 + (w[1].1 - w[0].1) * f,
                );
                world
                    .rail
                    .entry(rail_cell(at))
                    .or_default()
                    .push(RailPoint {
                        at,
                        train: t.kind == Kind::Train,
                        open: !t.underground,
                        max_speed_mps: t.max_speed,
                    });
            }
        }
    }
    for s in &region.shapes {
        let line = &region.lines[s.line];
        // New York's subway has its own.
        if line.kind == Kind::Subway && s.stops.iter().all(|stop| new_yorks(stop.station)) {
            continue;
        }
        world.shapes.push(Shape {
            route: line.name.clone(),
            points: s.points.clone(),
            along: s.along.clone(),
            stops: s
                .stops
                .iter()
                .map(|stop| (id(stop.station), stop.point))
                .collect(),
        });
    }
}
