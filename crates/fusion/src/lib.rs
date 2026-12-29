//! Sensor fusion shared by the app and offline processing.

pub mod aboard;
pub mod aranet;
pub mod car_beacons;
pub mod doors;
pub mod fusion;
pub mod gtfs_rt;
pub mod heard;
pub mod live_speed;
pub mod path;
pub mod position;
pub mod replay;
pub mod satellites;
pub mod service;
pub mod speed_colors;
pub mod stations;
pub mod stats;
pub mod stops;
// Its matrices are written as their formulas are, by index.
#[allow(clippy::needless_range_loop)]
pub mod strapdown;
pub mod subway;
pub mod summary;
pub mod track;
pub mod trips;
pub mod vertical;
pub mod walking;
pub mod world;
