//! Whether the phone is in the subway (on a train, or in a station), from what it senses:
//! the subway's own Wi-Fi, or no GNSS fix with few networks around, as underground.
//! Never from the rider's marks, which only score it (`python/experiments/subway.py`).
//!
//! On the first five rides (2026-10-20 and 21) this is on for 97 to 100% of the time on underground trains,
//! and mostly off on the street; where it's on with a good fix, it's nearly always on a platform or in a station.
//! Elevated lines keep GNSS and see street Wi-Fi, so it misses them (61% on the 7), which matters less:
//! there, GNSS keeps the speed from running away.
//!
//! Two guards, from an NJ Transit bus out of Port Authority on 2026-10-22 (`20261022-002914`): the MTA Wi-Fi seen in
//! the terminal (the 42 St subway is under it) held "subway" onto the ramps outside, and the Lincoln Tunnel had no fix
//! and few networks. So a good fix while moving ends the Wi-Fi's hold, and no fix counts as underground only with the
//! trains' magnetic field: the traction current swings |B| by over [`MAG_BURST_UT`] (std over 10 s) within every
//! 90 s on every subway ride so far, and never did on the bus in the tunnel (at most 7.3 uT).

use crate::live_speed::SUBWAY_MAX_SPEED_MPS;
use crate::stations::{in_new_york, meters};
use crate::world::{max_speed_near, rail_near};

/// The subway's Wi-Fi (Boldyn, formerly Transit Wireless, and the MTA's own), by exact SSID or prefix.
/// Not `BoldynPasspoint`: despite the name it's outdoors, up to -31 dBm on the street and never seen on a train.
const SUBWAY_SSIDS: &[&str] = &["BoldynWiFi", "PasspointBoldyn", "NYCTA", "FINDSystem"];
const SUBWAY_SSID_PREFIXES: &[&str] = &["OFMTA", "TW_Survey_"];

/// Subway Wi-Fi this recent means still in the subway (scans come every few seconds to a minute).
const SUBWAY_WIFI_HOLD_NS: i64 = 60_000_000_000;
/// A fix this recent and this good means GNSS is working, so not underground.
const FIX_HOLD_NS: i64 = 10_000_000_000;
/// Off a street and into a station: no good fix for this long, as they come every second.
const STREET_HOLD_NS: i64 = 4_000_000_000;
const GOOD_FIX_ACCURACY_M: f64 = 50.0;
/// The subway's track above ground, from `python/experiments/open_track.py` (MTA GTFS shapes between stations that
/// are elevated, on a viaduct or embankment, at grade, or in an open cut, and OpenStreetMap's subway track not in a
/// tunnel, for bridges, viaducts, portals and open cuts between underground stations, but not untagged track in
/// New Jersey, where PATH runs under streets): little-endian i32 pairs, latitude and longitude in 1e-5 degrees,
/// every 10 m. Underground track is left out: it runs under streets.
const OPEN_TRACK: &[u8] = include_bytes!("../data/open_track.bin");
/// A good fix this close to open track (m), moving at least [`ON_TRACK_MPS`], is a train on it;
/// it counts for [`ON_TRACK_HOLD_NS`]. Elevated lines see street Wi-Fi and keep GNSS, so nothing else catches them.
const ON_TRACK_M: f64 = 25.0;
const ON_TRACK_MPS: f64 = 5.0;
/// A good fix while moving this far (m) from open track isn't a train on it, whose fixes can be this far off.
const OFF_TRACK_M: f64 = 60.0;
/// A place this far (m) from the last one is worth another look at where that is.
const PLACE_MOVED_M: f64 = 500.0;
/// How far over a mapped speed limit a train may go, as limits are rounded and some are missing or old.
const OVER_LIMIT: f64 = 1.1;
const ON_TRACK_HOLD_NS: i64 = 30_000_000_000;
/// Or this long while the good fixes since stay within [`OFF_TRACK_M`] of it: a train standing in a station.
/// It was out of the subway at each station of the 5 from 10:26 to 10:45 pm, so its stops weren't counted
/// (Tue Oct 27, 10:04 pm).
const BY_TRACK_HOLD_NS: i64 = 120_000_000_000;
/// A good fix this fast (m/s), faster than the rider runs, well off the track is a car or bus on the road,
/// and so is what it does next, along or across the track: nobody boards a train at speed.
/// A car driving over the Franklin Av shuttle and by Broadway Junction was in the subway for half a minute
/// and 1:47 (Sat Nov 28, 11:50 pm). Until no fix is that fast for [`ON_ROAD_HOLD_NS`], longer than a red light,
/// or for [`ON_ROAD_TRACK_M`] every one is by the track, farther than a road goes under one.
const ON_ROAD_MPS: f64 = 8.0;
const ON_ROAD_ACCURACY_M: f64 = 15.0;
const ON_ROAD_HOLD_NS: i64 = 150_000_000_000;
const ON_ROAD_TRACK_M: f64 = 2000.0;
/// Open track points (1e-5 degrees) by grid cell (1e-3 degrees), for nearest-point lookups.
type TrackGrid = std::collections::HashMap<(i32, i32), Vec<(i32, i32)>>;

fn open_track() -> &'static TrackGrid {
    static GRID: std::sync::OnceLock<TrackGrid> = std::sync::OnceLock::new();
    GRID.get_or_init(|| {
        let mut grid = TrackGrid::default();
        for p in OPEN_TRACK.as_chunks::<8>().0 {
            let lat = i32::from_le_bytes([p[0], p[1], p[2], p[3]]);
            let lon = i32::from_le_bytes([p[4], p[5], p[6], p[7]]);
            grid.entry((lat.div_euclid(100), lon.div_euclid(100)))
                .or_default()
                .push((lat, lon));
        }
        grid
    })
}

/// Distance (m) from a point to the nearest open track, if within about 100 m.
pub fn open_track_m(lat: f64, lon: f64) -> Option<f64> {
    let (la, lo) = ((lat * 1e5).round() as i32, (lon * 1e5).round() as i32);
    let (ca, co) = (la.div_euclid(100), lo.div_euclid(100));
    let m_lat = 1e-5_f64.to_radians() * 6_371_000.0;
    let m_lon = m_lat * lat.to_radians().cos();
    let mut best: Option<f64> = None;
    for da in -1..=1 {
        for dn in -1..=1 {
            for &(pa, po) in open_track().get(&(ca + da, co + dn)).into_iter().flatten() {
                let d = (f64::from(pa - la) * m_lat).hypot(f64::from(po - lo) * m_lon);
                best = Some(best.map_or(d, |b: f64| b.min(d)));
            }
        }
    }
    best
}

/// A fix while moving at least this fast (m/s) is outdoors on the move, not on a platform.
const MOVING_MPS: f64 = 3.0;
/// The magnetometer: windows its spread is measured over, the spread that means a train's traction current,
/// and how long one keeps counting.
const MAG_WINDOW_NS: i64 = 10_000_000_000;
const MAG_BURST_UT: f64 = 10.0;
const MAG_HOLD_NS: i64 = 90_000_000_000;
/// Fewer networks than this in the latest scan, without a fix, looks like underground rather than indoors.
const FEW_NETWORKS: usize = 20;

/// An SSID as recorded: Android's `WifiSsid.toString()` quotes UTF-8 names (`"BoldynWiFi"`, quotes included).
pub fn is_subway_ssid(ssid: &str) -> bool {
    let ssid = ssid.trim();
    let ssid = ssid
        .strip_prefix('"')
        .and_then(|s| s.strip_suffix('"'))
        .unwrap_or(ssid)
        .trim();
    SUBWAY_SSIDS.contains(&ssid) || SUBWAY_SSID_PREFIXES.iter().any(|p| ssid.starts_with(p))
}

#[derive(Clone, Debug, Default)]
pub struct SubwayDetector {
    last_subway_wifi_ns: Option<i64>,
    last_good_fix_ns: Option<i64>,
    /// How many networks the latest scan saw, once there's been one.
    last_scan_networks: Option<usize>,
    /// The latest good fix while moving, and the latest on open track (see [`ON_TRACK_M`]).
    last_moving_fix_ns: Option<i64>,
    last_on_track_ns: Option<i64>,
    /// Whether every good fix since that one was within [`OFF_TRACK_M`] of open track.
    by_track: bool,
    /// Whether the latest good fix while moving was well off open track: on a street, or a road.
    on_street: bool,
    /// The latest fast fix of a car or bus (see [`ON_ROAD_MPS`]), and how far it's gone by the track since the
    /// last off it, with where that's from.
    on_road_ns: Option<i64>,
    by_track_m: f64,
    last_fix_at: Option<(f64, f64)>,
    /// The current magnetometer window: its start, and the count, sum, and sum of squares of |B| (uT).
    mag_window: Option<(i64, f64, f64, f64)>,
    last_mag_burst_ns: Option<i64>,
    /// The last place known, from GNSS or Android's own location.
    place: Option<(f64, f64)>,
    /// Whether it's outside New York.
    away: bool,
    /// Riding a railroad's train, by the squares' track: since a good fix on it with no subway's or tram's by,
    /// until one while moving well off it.
    on_train: bool,
}

/// Another's track this close (m) leaves it open whose the train is on: Amtrak's and PATH's run side by side at Newark.
const BESIDE_M: f64 = 60.0;

impl SubwayDetector {
    /// A Wi-Fi scan's networks, at the time it was recorded.
    pub fn on_wifi_scan<'a>(&mut self, t_ns: i64, ssids: impl IntoIterator<Item = &'a str>) {
        let mut n = 0;
        for ssid in ssids {
            n += 1;
            if is_subway_ssid(ssid) {
                self.last_subway_wifi_ns = Some(t_ns);
            }
        }
        self.last_scan_networks = Some(n);
    }

    pub fn on_fix(
        &mut self,
        t_ns: i64,
        lat: f64,
        lon: f64,
        accuracy_m: Option<f64>,
        speed_mps: Option<f64>,
    ) {
        if accuracy_m.is_some_and(|a| a < GOOD_FIX_ACCURACY_M) {
            self.last_good_fix_ns = Some(t_ns);
            self.on_place((lat, lon));
            let rail = rail_near((lat, lon));
            // New York's own track where it has some, and elsewhere the map's.
            let track_m = open_track_m(lat, lon).or(rail.other_m.filter(|_| self.away));
            if speed_mps.is_some_and(|v| v >= ON_TRACK_MPS) {
                let by = |d: Option<f64>, m: f64| d.is_some_and(|d| d <= m);
                if by(rail.train_m, ON_TRACK_M)
                    && !by(rail.other_m, BESIDE_M)
                    && !by(track_m, BESIDE_M)
                {
                    self.on_train = true;
                } else if !by(rail.train_m, OFF_TRACK_M) {
                    self.on_train = false;
                }
            }
            let off_track = track_m.is_none_or(|d| d > OFF_TRACK_M);
            if speed_mps.is_some_and(|v| v >= MOVING_MPS) {
                self.last_moving_fix_ns = Some(t_ns);
                self.on_street = off_track;
            }
            let here = self.in_subway(t_ns);
            let moved = self.last_fix_at.replace((lat, lon));
            if off_track {
                self.by_track_m = 0.0;
            } else if let Some(p) = moved {
                self.by_track_m += meters(p, (lat, lon));
            }
            if self
                .on_road_ns
                .is_some_and(|r| t_ns - r > ON_ROAD_HOLD_NS || self.by_track_m > ON_ROAD_TRACK_M)
            {
                self.on_road_ns = None;
            }
            if speed_mps.is_some_and(|v| v >= ON_ROAD_MPS)
                && accuracy_m.is_some_and(|a| a <= ON_ROAD_ACCURACY_M)
                && ((off_track && !here) || self.on_road_ns.is_some())
            {
                self.on_road_ns = Some(t_ns);
            }
            self.by_track &= !off_track;
            if speed_mps.is_some_and(|v| v >= ON_TRACK_MPS)
                && accuracy_m.is_some_and(|a| a <= ON_TRACK_M)
                && self.on_road_ns.is_none()
                && track_m.is_some_and(|d| d <= ON_TRACK_M)
            {
                self.last_on_track_ns = Some(t_ns);
                self.by_track = true;
            }
        }
    }

    /// Where Android places the phone, with no GNSS too.
    pub fn on_place(&mut self, at: (f64, f64)) {
        // Whether it's New York takes a look at every station there, and rarely changes.
        if self.place.is_none_or(|p| meters(p, at) > PLACE_MOVED_M) {
            self.away = !in_new_york(at);
            self.place = Some(at);
        }
    }

    /// Whether it's in a car or bus on the road (see [`ON_ROAD_MPS`]).
    pub fn on_road(&self, t_ns: i64) -> bool {
        self.on_road_ns.is_some_and(|r| t_ns - r <= ON_ROAD_HOLD_NS)
    }

    pub fn on_train(&self) -> bool {
        self.on_train
    }

    /// Whether the last place known is outside New York (so not with none known).
    pub fn away(&self) -> bool {
        self.away
    }

    /// The fastest the train can go (m/s): in New York the subway's limit, and none on a railroad's train there
    /// or with no map; elsewhere the map's, but at least that.
    pub fn limit_mps(&self, in_subway: bool) -> Option<f64> {
        let mapped = |train| {
            self.place
                .filter(|_| self.away || train)
                .and_then(|at| max_speed_near(at, train))
                .map(|v| v * OVER_LIMIT)
        };
        if self.on_train {
            mapped(true).map(|v| v.max(SUBWAY_MAX_SPEED_MPS))
        } else {
            in_subway.then(|| {
                mapped(false).map_or(SUBWAY_MAX_SPEED_MPS, |v| v.max(SUBWAY_MAX_SPEED_MPS))
            })
        }
    }

    /// A magnetometer sample's magnitude (uT).
    pub fn on_magnetometer(&mut self, t_ns: i64, magnitude_ut: f64) {
        let (start, n, sum, sq) = self.mag_window.get_or_insert((t_ns, 0.0, 0.0, 0.0));
        if t_ns - *start >= MAG_WINDOW_NS {
            if *n > 20.0 {
                let mean = *sum / *n;
                let std = (*sq / *n - mean * mean).max(0.0).sqrt();
                // Only without GNSS: steel structures swing it too (13 uT on the ramps out of Port Authority),
                // and they're outdoors.
                let fix_recent = self
                    .last_good_fix_ns
                    .is_some_and(|f| t_ns - f <= FIX_HOLD_NS);
                if std > MAG_BURST_UT && !fix_recent {
                    self.last_mag_burst_ns = Some(t_ns);
                }
            }
            self.mag_window = Some((t_ns, 1.0, magnitude_ut, magnitude_ut * magnitude_ut));
            return;
        }
        *n += 1.0;
        *sum += magnitude_ut;
        *sq += magnitude_ut * magnitude_ut;
    }

    pub fn in_subway(&self, t_ns: i64) -> bool {
        if self.on_train {
            return false;
        }
        let recent = |last: Option<i64>, hold: i64| last.is_some_and(|l| t_ns - l <= hold);
        let wifi = recent(self.last_subway_wifi_ns, SUBWAY_WIFI_HOLD_NS)
            && !self
                .last_moving_fix_ns
                .is_some_and(|m| self.last_subway_wifi_ns.is_some_and(|w| m > w))
            // A station's Wi-Fi reaches the street: the M60 was in the subway at each stop and light on 125 St
            // (Tue Nov 3, 1:47 pm). Going down into the station ends the good fixes.
            && !(self.on_street && recent(self.last_good_fix_ns, STREET_HOLD_NS));
        wifi || recent(self.last_on_track_ns, ON_TRACK_HOLD_NS)
            || (self.by_track && recent(self.last_on_track_ns, BY_TRACK_HOLD_NS))
            || (!recent(self.last_good_fix_ns, FIX_HOLD_NS)
                && self.last_scan_networks.is_some_and(|n| n < FEW_NETWORKS)
                && recent(self.last_mag_burst_ns, MAG_HOLD_NS))
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const S: i64 = 1_000_000_000;

    #[test]
    fn subway_wifi_but_not_the_street_one() {
        assert!(is_subway_ssid("BoldynWiFi"));
        assert!(is_subway_ssid("\"PasspointBoldyn\""));
        assert!(!is_subway_ssid("\"BoldynPasspoint\""));
        assert!(is_subway_ssid(" OFMTA1XTLA1YT "));
        assert!(is_subway_ssid("TW_Survey_58"));
        assert!(!is_subway_ssid("BoldynPasspoint"));
        assert!(!is_subway_ssid("LinkNYC Free Wi-Fi"));
    }

    #[test]
    fn in_while_subway_wifi_is_recent() {
        let mut d = SubwayDetector::default();
        let street: Vec<String> = (0..40).map(|i| format!("Home-{i}")).collect();
        d.on_fix(0, 40.0, -74.5, Some(5.0), None);
        d.on_wifi_scan(0, street.iter().map(String::as_str));
        assert!(!d.in_subway(S));
        d.on_wifi_scan(
            10 * S,
            ["BoldynWiFi"]
                .into_iter()
                .chain(street.iter().map(String::as_str)),
        );
        d.on_fix(10 * S, 40.0, -74.5, Some(5.0), None);
        assert!(d.in_subway(10 * S));
        assert!(d.in_subway(70 * S));
        d.on_fix(80 * S, 40.0, -74.5, Some(5.0), None);
        assert!(!d.in_subway(80 * S));
    }

    #[test]
    fn in_without_a_fix_and_few_networks() {
        let mut d = SubwayDetector::default();
        // A train's traction current swinging |B|.
        for i in 0..=200 {
            d.on_magnetometer(i * S / 20 - 10 * S, if i % 2 == 0 { 30.0 } else { 60.0 });
        }
        // No scans yet: no fix alone isn't enough (Wi-Fi scanning may be off).
        assert!(!d.in_subway(0));
        d.on_wifi_scan(0, ["A", "B"]);
        assert!(d.in_subway(S));
        d.on_fix(2 * S, 40.0, -74.5, Some(8.0), None);
        assert!(!d.in_subway(3 * S));
        // A poor fix doesn't count.
        assert!(d.in_subway(13 * S));
        d.on_fix(14 * S, 40.0, -74.5, Some(500.0), None);
        assert!(d.in_subway(14 * S));
    }

    #[test]
    fn a_road_tunnel_is_not_the_subway() {
        let mut d = SubwayDetector::default();
        for i in 0..=2400 {
            d.on_magnetometer(i * S / 20, 45.0 + if i % 2 == 0 { 2.0 } else { -2.0 });
        }
        d.on_wifi_scan(0, ["A", "B"]);
        assert!(!d.in_subway(100 * S));
    }

    #[test]
    fn a_moving_fix_ends_the_subway_wifi() {
        let mut d = SubwayDetector::default();
        d.on_wifi_scan(0, ["\"OFMTA1XWIFI\""]);
        d.on_fix(5 * S, 40.0, -74.5, Some(30.0), Some(1.0));
        assert!(d.in_subway(10 * S));
        d.on_fix(20 * S, 40.0, -74.5, Some(5.0), Some(8.0));
        assert!(!d.in_subway(20 * S));
    }

    #[test]
    fn a_bus_standing_by_a_station_is_not_in_the_subway() {
        let mut d = SubwayDetector::default();
        // On 125 St by the 2 and 3, moving, then standing, with the station's Wi-Fi heard.
        d.on_fix(0, 40.8078, -73.9455, Some(5.0), Some(8.0));
        d.on_fix(10 * S, 40.8078, -73.9455, Some(5.0), Some(0.0));
        d.on_wifi_scan(10 * S, ["BoldynWiFi"]);
        assert!(!d.in_subway(12 * S));
        // Off the bus and down into the station: no more good fixes.
        d.on_wifi_scan(60 * S, ["BoldynWiFi"]);
        assert!(d.in_subway(62 * S));
    }

    #[test]
    fn a_fix_moving_on_elevated_track() {
        // The 7 over Roosevelt Av at 74 St, and a block south of it.
        assert!(open_track_m(40.74685, -73.89135).is_some_and(|d| d < 25.0));
        assert!(open_track_m(40.7455, -73.8913).is_none_or(|d| d > 50.0));
        // Under Broadway in Manhattan, the 1 is underground.
        assert!(open_track_m(40.7990, -73.9682).is_none());
        // The Manhattan Bridge and the 1's viaduct at 125 St, between underground stations,
        // but not Chrystie St over the B and D at Grand St, where the shuttle bus runs.
        assert!(open_track_m(40.7074, -73.9907).is_some_and(|d| d < 25.0));
        assert!(open_track_m(40.8155, -73.9586).is_some_and(|d| d < 25.0));
        assert!(open_track_m(40.7190, -73.9935).is_none_or(|d| d > 50.0));
        // Broadway at 118 St, over the 1 underground, where the rider rode the M60 (Sat Nov 7, 2:29 pm):
        // its fixes from 116 to 120 St were all 177 m or more from open track.
        assert!(open_track_m(40.8090, -73.9632).is_none_or(|d| d > 100.0));
        let mut d = SubwayDetector::default();
        d.on_fix(0, 40.74685, -73.89135, Some(5.0), Some(12.0));
        assert!(d.in_subway(S));
        // Standing in the station; then walking off down the street.
        d.on_fix(40 * S, 40.74685, -73.89135, Some(5.0), Some(0.0));
        assert!(d.in_subway(60 * S));
        d.on_fix(70 * S, 40.7455, -73.8913, Some(5.0), Some(1.2));
        assert!(!d.in_subway(71 * S));
    }

    #[test]
    fn a_car_over_or_under_the_track_isnt_a_train() {
        // Along Roosevelt Av under the 7, west from 74 St: 1e-4 degrees of longitude is 8.4 m.
        let along = |i: i64| (40.74685 - 4.2e-5 * i as f64, -73.89135 - 5e-4 * i as f64);
        assert!((0..20).all(|i| open_track_m(along(i).0, along(i).1).is_some_and(|d| d < 60.0)));
        let ride = |from: (f64, f64)| {
            let mut d = SubwayDetector::default();
            d.on_fix(0, from.0, from.1, Some(5.0), Some(12.0));
            (0..15).any(|i| {
                let (lat, lon) = along(i);
                d.on_fix((i + 1) * 4 * S, lat, lon, Some(5.0), Some(11.0));
                d.in_subway((i + 1) * 4 * S)
            })
        };
        assert!(ride(along(0)));
        // The same, but from a block south at 27 mph.
        assert!(!ride((40.7455, -73.8913)));
        // Two and a half minutes after getting out of the car, a train.
        let mut d = SubwayDetector::default();
        d.on_fix(0, 40.7455, -73.8913, Some(5.0), Some(12.0));
        assert!(d.on_road(100 * S) && !d.on_road(151 * S));
        d.on_fix(160 * S, 40.74685, -73.89135, Some(5.0), Some(12.0));
        assert!(!d.on_road(160 * S) && d.in_subway(160 * S));
    }
}
