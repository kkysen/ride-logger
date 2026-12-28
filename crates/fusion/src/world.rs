//! The stations and tracks known: New York's, built in, and those of the map squares loaded ([`load`]),
//! from OpenStreetMap (`ride-rail`).
//!
//! New York's come first and stay as they are: a square's station by one of theirs isn't added,
//! so rides there read the same with its squares loaded as without.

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
    pub complex_lines: Kept<String>,
    pub same_spot_lines: Kept<String>,
    pub stop_ids: Kept<&'static str>,
    pub own_stop_ids: Kept<&'static str>,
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
