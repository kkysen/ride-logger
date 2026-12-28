//! Rail anywhere in the world, from OpenStreetMap: stations, lines, each line's track with its stops in order,
//! and all physical track, one compact file per map square ([`Square`]).
//!
//! The same code builds a square on the phone, from an Overpass server's answer to [`overpass_query`]
//! ([`read_overpass`]), and on a computer, from `.osm.pbf` extracts (the `ride-rail` program, feature `pbf`).
//! Both fill an [`OsmData`], and [`build`] first cuts that to what the query asks for,
//! so both give the same file for the same data.

mod build;
mod format;
mod geo;
mod geojson;
mod graph;
mod join;
mod osm;
#[cfg(feature = "pbf")]
pub mod pbf;
mod routes;
mod select;
mod square;
mod stations;
mod tracks;

pub use build::{Report, build};
pub use format::{ATTRIBUTION, Kind, Line, Region, Shape, ShapeStop, Station, Track, VERSION};
pub use geo::meters;
pub use geojson::{lines_geojson, tracks_geojson};
pub use join::join;
pub use osm::{
    ElementId, Member, Node, OsmData, Relation, Tags, Way, overpass_query, read_overpass,
    write_overpass,
};
pub use select::select;
pub use square::{Bounds, SQUARE_DEG, Square, square_of};
