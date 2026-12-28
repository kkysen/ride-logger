//! The stations and tracks known: New York's, built in, and those of the map squares loaded ([`load`]),
//! from OpenStreetMap (`ride-rail`).
//!
//! New York's come first and stay as they are: a square's station by one of theirs isn't added,
//! so rides there read the same with its squares loaded as without.

use std::collections::HashMap;
use std::path::{Path, PathBuf};
use std::sync::{Mutex, OnceLock, RwLock};

use anyhow::Context;
use ride_rail::{Bounds, Kind, Region, Square};

use crate::live_speed::SUBWAY_MAX_SPEED_MPS;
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
    /// The squares' subways', light rail's, and trams' lines' colors, by name.
    pub line_colors: HashMap<String, [u8; 3]>,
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

/// The squares loaded so far.
static LOADED: Mutex<Vec<Region>> = Mutex::new(Vec::new());

/// Adds squares to those known, but for any already loaded.
/// They're only ever added, so replaying a ride elsewhere doesn't take them from the one being recorded.
/// The world before is never freed, so this is for when a square is new, not for every fix.
pub fn load(regions: impl IntoIterator<Item = Region>) {
    let mut loaded = LOADED.lock().unwrap_or_else(|e| e.into_inner());
    let before = loaded.len();
    for region in regions {
        if !loaded.iter().any(|l| l.squares == region.squares) {
            loaded.push(region);
        }
    }
    if loaded.len() == before {
        return;
    }
    let mut world = new_york();
    add(&mut world, &ride_rail::join(&loaded));
    *WORLD.write().unwrap_or_else(|e| e.into_inner()) = Some(kept(world));
}

/// [`load`]s squares' files, all of them or, on an error, none.
pub fn load_files<T: AsRef<[u8]>>(files: impl IntoIterator<Item = T>) -> anyhow::Result<()> {
    let regions = files
        .into_iter()
        .map(|f| Region::decode(f.as_ref()))
        .collect::<anyhow::Result<Vec<_>>>()?;
    load(regions);
    Ok(())
}

/// Where a session keeps the squares it was recorded with, relative to its directory.
pub const SESSION_RAIL_DIR: &str = "rail";

/// Loads the squares a session was recorded with. One that can't be read is left out, and returned as an error.
pub fn load_session(session_dir: &Path) -> Vec<anyhow::Error> {
    let Ok(dir) = std::fs::read_dir(session_dir.join(SESSION_RAIL_DIR)) else {
        return Vec::new();
    };
    let mut paths: Vec<PathBuf> = dir
        .filter_map(|f| Some(f.ok()?.path()))
        .filter(|p| p.extension().is_some_and(|e| e == "bin"))
        .collect();
    paths.sort();
    let (mut regions, mut errors) = (Vec::new(), Vec::new());
    for path in paths {
        match read(&path) {
            Ok(region) => regions.push(region),
            Err(e) => errors.push(e),
        }
    }
    load(regions);
    errors
}

fn read(path: &Path) -> anyhow::Result<Region> {
    let file = std::fs::read(path).with_context(|| path.display().to_string())?;
    Region::decode(&file).with_context(|| path.display().to_string())
}

/// How near its edge (degrees, about 10 km) the square next to a place's is wanted too.
const NEXT_WITHIN_DEG: f64 = 0.1;

/// The squares wanted around a place: none in New York, whose data is built in.
fn wanted(at: (f64, f64)) -> Vec<Square> {
    if stations::in_new_york(at) {
        return Vec::new();
    }
    around(at)
}

fn around(at: (f64, f64)) -> Vec<Square> {
    let mut squares = Square::covering(Bounds {
        south: at.0 - NEXT_WITHIN_DEG,
        west: at.1 - NEXT_WITHIN_DEG,
        north: at.0 + NEXT_WITHIN_DEG,
        east: at.1 + NEXT_WITHIN_DEG,
    });
    // The one the place is in first.
    squares.sort_by_key(|s| !s.contains(at));
    squares
}

/// Loads the squares around a place that `cache_dir` has, keeping a copy of each in the session for its replays,
/// and returns those still to download: ask an Overpass server for [`ride_rail::overpass_query`],
/// then give its answer to [`keep_answer`].
pub fn load_near(
    session_dir: &Path,
    cache_dir: &Path,
    at: (f64, f64),
) -> anyhow::Result<Vec<Square>> {
    let mut missing = Vec::new();
    for square in wanted(at) {
        let name = square.file_name();
        if session_dir.join(SESSION_RAIL_DIR).join(&name).exists() {
            continue;
        }
        // None yet, damaged, or of an older format: downloaded again.
        match std::fs::read(cache_dir.join(&name)) {
            Ok(file) if Region::decode(&file).is_ok() => {
                keep_in_session(session_dir, &name, &file)?
            }
            _ => missing.push(square),
        }
    }
    Ok(missing)
}

/// Places along a recorded ride are asked about this far (m) apart, well within [`NEXT_WITHIN_DEG`] of a square's edge.
const PLACES_APART_M: f64 = 5_000.0;
/// A speed this sure (m/s) counts as faster than the subway goes.
const FAST_SURE_MPS: f32 = 1.0;

/// As [`load_near`], for everywhere a recorded ride went: for one recorded before squares were downloaded, or offline.
/// Its replay loads them ([`load_session`]), so this only gives the session those `cache_dir` has.
pub fn squares_along(
    session: &ride_session::read::Session,
    cache_dir: &Path,
) -> anyhow::Result<Vec<Square>> {
    use ride_session::proto::record::Payload;
    if !session.stream_path("location").exists() {
        return Ok(Vec::new());
    }
    let mut squares: Vec<Square> = Vec::new();
    let mut last: Option<(f64, f64)> = None;
    let mut railroad = false;
    for record in session
        .read_records("location")?
        .chunks
        .into_iter()
        .flat_map(|c| c.records)
    {
        let Some(Payload::Location(l)) = record.payload else {
            continue;
        };
        let at = (l.latitude_degrees, l.longitude_degrees);
        // What's built in for New York has no railroads, and the subway doesn't go this fast.
        let fast = !railroad
            && l.speed_meters_per_second
                .is_some_and(|v| f64::from(v) > SUBWAY_MAX_SPEED_MPS)
            && l.speed_accuracy_meters_per_second
                .is_some_and(|a| a < FAST_SURE_MPS);
        if l.is_mock || (!fast && last.is_some_and(|p| meters(p, at) < PLACES_APART_M)) {
            continue;
        }
        railroad |= fast;
        last = Some(at);
        for square in if railroad { around(at) } else { wanted(at) } {
            if !squares.contains(&square) {
                squares.push(square);
            }
        }
    }
    let rail = session.dir.join(SESSION_RAIL_DIR);
    let mut missing = Vec::new();
    for square in squares {
        let name = square.file_name();
        if rail.join(&name).exists() {
            continue;
        }
        match std::fs::read(cache_dir.join(&name)) {
            Ok(file) if Region::decode(&file).is_ok() => write_whole(&rail.join(name), &file)?,
            _ => missing.push(square),
        }
    }
    Ok(missing)
}

/// Builds a square's file from an Overpass server's answer, keeps it in `cache_dir` and the session, and loads it.
pub fn keep_answer(
    session_dir: &Path,
    cache_dir: &Path,
    square: Square,
    answer: &Path,
) -> anyhow::Result<()> {
    let data = ride_rail::read_overpass(std::fs::File::open(answer)?)?;
    let file = ride_rail::build(&data, square).0.encode()?;
    let kept = cache_dir.join(square.file_name());
    // An older one's files for the map aren't this one's.
    for old in ["tracks.geojson", "lines.geojson"] {
        let _ = std::fs::remove_file(kept.with_extension(old));
    }
    write_whole(&kept, &file)?;
    keep_in_session(session_dir, &square.file_name(), &file)
}

/// A kept square's files for the map (see [`ride_rail::tracks_geojson`] and [`ride_rail::lines_geojson`]).
#[derive(Clone, Debug, PartialEq)]
pub struct MapFiles {
    pub name: String,
    pub tracks: PathBuf,
    pub lines: PathBuf,
}

/// The map's files of every square in `cache_dir`, written beside it if they aren't there yet.
/// One that can't be read is left out: it's downloaded again when next near it.
pub fn map_files(cache_dir: &Path) -> anyhow::Result<Vec<MapFiles>> {
    let Ok(dir) = std::fs::read_dir(cache_dir) else {
        return Ok(Vec::new());
    };
    let mut squares: Vec<PathBuf> = dir
        .filter_map(|f| Some(f.ok()?.path()))
        .filter(|p| p.extension().is_some_and(|e| e == "bin"))
        .collect();
    squares.sort();
    let mut out = Vec::new();
    for square in squares {
        let files = MapFiles {
            name: square
                .file_stem()
                .unwrap_or_default()
                .to_string_lossy()
                .into_owned(),
            tracks: square.with_extension("tracks.geojson"),
            lines: square.with_extension("lines.geojson"),
        };
        if !files.tracks.exists() || !files.lines.exists() {
            let Ok(region) = read(&square) else {
                continue;
            };
            write_whole(&files.tracks, ride_rail::tracks_geojson(&region).as_bytes())?;
            write_whole(&files.lines, ride_rail::lines_geojson(&region).as_bytes())?;
        }
        out.push(files);
    }
    Ok(out)
}

fn keep_in_session(session_dir: &Path, name: &str, file: &[u8]) -> anyhow::Result<()> {
    load_files([file])?;
    write_whole(&session_dir.join(SESSION_RAIL_DIR).join(name), file)
}

/// Writes beside and renames over, so a file is there whole or not at all.
fn write_whole(path: &Path, bytes: &[u8]) -> anyhow::Result<()> {
    if let Some(dir) = path.parent() {
        std::fs::create_dir_all(dir)?;
    }
    let mut tmp = path.as_os_str().to_owned();
    tmp.push(".part");
    std::fs::write(&tmp, bytes)?;
    std::fs::rename(&tmp, path).with_context(|| path.display().to_string())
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
    for line in region.lines.iter().filter(|l| l.kind != Kind::Train) {
        if let Some(color) = line.color {
            world.line_colors.entry(line.name.clone()).or_insert(color);
        }
    }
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
