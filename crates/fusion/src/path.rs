//! A past ride's path where there's no GNSS: along the track between the places known around each stretch
//! (the stations stopped at, the last good fix before, and the first after), instead of the dead reckoning,
//! which runs hundreds of meters off within minutes underground.

use crate::fusion::{SmoothedSpeed, StopRecord};
use crate::position::PositionEstimate;
use crate::stations::{Station, meters, same_complex};
use crate::track::{
    Along, Joined, Leg, Shape, Track, ahead, anchor, legs, nearest_on, shapes, slice,
};
use crate::trips::{line_of_route, stop_ids};

/// A gap between good fixes shorter than this (s) is the filter's to bridge: it's still good to a few meters.
const GAP_S: f64 = 20.0;
/// So is a longer one off the track, while the filter's own uncertainty (m, one sigma) stays under this.
const SURE_M: f64 = 60.0;
/// A stop with a good fix this near (s) is where GNSS has it, not at its station's point:
/// a rider at the front of the train is half its length from there.
const FIX_NEAR_S: f64 = 5.0;
/// Never faster than this (m/s) between two places, or going at most [`WALK_M`], the rider may have walked:
/// not along the track.
const RIDING_MPS: f64 = 5.0;
const WALK_M: f64 = 300.0;
/// A fix is by the track within this (m): on the train at the first, or out on the street by a station at the second.
const ON_TRACK_M: f64 = 60.0;
const BY_TRACK_M: f64 = 300.0;
/// A way along the track over this many times the straight line, and this (m) more, isn't the way the train went.
const DETOUR: (f64, f64) = (2.5, 500.0);
/// Two lines meet where their stops are within this (m).
const TRANSFER_M: f64 = 150.0;

/// Where the rider was from one time to another: at a station, or a good fix.
#[derive(Clone, Copy, Debug)]
struct Place {
    from_ns: i64,
    to_ns: i64,
    at: (f64, f64),
    station: Option<&'static Station>,
}

/// Moves `positions` where there's no good fix (`good_fix_ns`) onto the track, by the share of the distance the
/// smoothed `speeds` cover, or onto a straight line where no track joins the places before and after.
/// Each stretch starts and ends at those places, so the path doesn't jump.
/// `skip` leaves one stop out (for scoring).
pub fn join(
    positions: &mut [PositionEstimate],
    speeds: &[SmoothedSpeed],
    records: &[StopRecord],
    good_fix_ns: &[i64],
    skip: Option<usize>,
) -> Joined {
    let (_, stats) = legs(records, good_fix_ns, skip);
    let places = places(positions, records, good_fix_ns, skip);
    let (Some(first), Some(last)) = (places.first().copied(), places.last().copied()) else {
        return stats;
    };
    for p in places.iter().filter(|p| p.station.is_some()) {
        put(positions, p.from_ns, p.to_ns, |_| p.at);
    }
    for w in places.windows(2) {
        let (a, b) = (&w[0], &w[1]);
        let both_fixes = a.station.is_none() && b.station.is_none();
        if b.from_ns <= a.to_ns || (both_fixes && seconds(a.to_ns, b.from_ns) < GAP_S) {
            continue;
        }
        let rode =
            top_speed(speeds, a.to_ns, b.from_ns) > RIDING_MPS && meters(a.at, b.at) > WALK_M;
        let track = match rode.then(|| track_between(a, b)).flatten() {
            Some(track) => track,
            None if both_fixes && sure(positions, a.to_ns, b.from_ns) => continue,
            None => Track::through(vec![a.at, b.at]),
        };
        let leg = Leg {
            from_ns: a.to_ns,
            to_ns: b.from_ns,
            track,
        };
        let along = Along::new(&leg, speeds);
        put(positions, a.to_ns + 1, b.from_ns - 1, |t| along.at(t));
    }
    // Before the first place and after the last, how far is known, but not to where:
    // on along the line from a station, if it's the only way, and otherwise it stays there.
    let stations = || places.iter().filter_map(|p| p.station);
    let way = |s: &Station, other: Option<&'static Station>| ahead(s, other, &[]);
    let start_ns = positions
        .first()
        .map_or(first.from_ns, |p| p.elapsed_realtime_ns);
    let end_ns = positions
        .last()
        .map_or(last.to_ns, |p| p.elapsed_realtime_ns);
    if let Some(s) = first.station {
        let track = way(s, stations().find(|x| !same_complex(s, x)));
        let total = Covered::new(speeds, start_ns, first.from_ns);
        put(positions, start_ns, first.from_ns - 1, |t| match &track {
            Some(track) if total.top > RIDING_MPS => track.at(total.all() - total.at(t)),
            _ => first.at,
        });
    } else if !sure(positions, start_ns, first.from_ns) {
        put(positions, start_ns, first.from_ns - 1, |_| first.at);
    }
    if let Some(s) = last.station {
        let got_off = records
            .iter()
            .any(|r| r.rider_left() && r.alighted_ns.is_some_and(|a| a >= last.to_ns));
        let track = way(s, stations().rev().find(|x| !same_complex(s, x))).filter(|_| !got_off);
        let total = Covered::new(speeds, last.to_ns, end_ns);
        put(positions, last.to_ns + 1, end_ns, |t| match &track {
            Some(track) if total.top > RIDING_MPS => track.at(total.at(t)),
            _ => last.at,
        });
    } else if !sure(positions, last.to_ns, end_ns) {
        put(positions, last.to_ns + 1, end_ns, |_| last.at);
    }
    stats
}

/// The good fixes, and the stations stopped at with none near, in time order and apart.
fn places(
    positions: &[PositionEstimate],
    records: &[StopRecord],
    good_fix_ns: &[i64],
    skip: Option<usize>,
) -> Vec<Place> {
    let mut fixes = good_fix_ns.to_vec();
    fixes.sort_unstable();
    let near = (FIX_NEAR_S * 1e9) as i64;
    let mut stands: Vec<Place> = records
        .iter()
        .enumerate()
        .filter(|(k, r)| anchor(r) && skip != Some(*k))
        .map(|(_, r)| {
            let station = r.station.unwrap();
            let end = r.departed_ns.or(r.alighted_ns).unwrap_or(r.stopped_ns);
            Place {
                from_ns: r.stopped_ns,
                to_ns: end.max(r.stopped_ns),
                at: (station.lat, station.lon),
                station: Some(station),
            }
        })
        .filter(|p| {
            let i = fixes.partition_point(|&t| t < p.from_ns - near);
            fixes.get(i).is_none_or(|&t| t > p.to_ns + near)
        })
        .collect();
    stands.sort_by_key(|p| p.from_ns);
    let mut out: Vec<Place> = Vec::with_capacity(fixes.len() + stands.len());
    let mut stands = stands.into_iter().peekable();
    let mut add = |mut p: Place| {
        if let Some(l) = out.last() {
            p.from_ns = p.from_ns.max(l.to_ns);
            p.to_ns = p.to_ns.max(p.from_ns);
        }
        out.push(p);
    };
    for t in fixes {
        while let Some(p) = stands.next_if(|p| p.from_ns < t) {
            add(p);
        }
        let i = positions.partition_point(|p| p.elapsed_realtime_ns < t);
        if let Some(p) = positions.get(i).filter(|p| p.elapsed_realtime_ns == t) {
            add(Place {
                from_ns: t,
                to_ns: t,
                at: (p.lat, p.lon),
                station: None,
            });
        }
    }
    stands.for_each(add);
    out
}

fn range(positions: &[PositionEstimate], from_ns: i64, to_ns: i64) -> std::ops::Range<usize> {
    let lo = positions.partition_point(|p| p.elapsed_realtime_ns < from_ns);
    let hi = positions.partition_point(|p| p.elapsed_realtime_ns <= to_ns);
    lo..hi.max(lo)
}

fn put(
    positions: &mut [PositionEstimate],
    from_ns: i64,
    to_ns: i64,
    at: impl Fn(i64) -> (f64, f64),
) {
    let r = range(positions, from_ns, to_ns);
    for p in &mut positions[r] {
        (p.lat, p.lon) = at(p.elapsed_realtime_ns);
    }
}

fn sure(positions: &[PositionEstimate], from_ns: i64, to_ns: i64) -> bool {
    positions[range(positions, from_ns, to_ns)]
        .iter()
        .all(|p| p.sigma_m < SURE_M)
}

fn seconds(from_ns: i64, to_ns: i64) -> f64 {
    (to_ns - from_ns) as f64 * 1e-9
}

fn within(speeds: &[SmoothedSpeed], from_ns: i64, to_ns: i64) -> &[SmoothedSpeed] {
    let lo = speeds.partition_point(|s| s.elapsed_realtime_ns < from_ns);
    let hi = speeds.partition_point(|s| s.elapsed_realtime_ns <= to_ns);
    &speeds[lo..hi.max(lo)]
}

fn top_speed(speeds: &[SmoothedSpeed], from_ns: i64, to_ns: i64) -> f64 {
    within(speeds, from_ns, to_ns)
        .iter()
        .map(|s| s.speed_mps)
        .fold(0.0, f64::max)
}

/// How far (m) the smoothed speeds go from a time, by each time after it.
struct Covered {
    by: Vec<(i64, f64)>,
    top: f64,
}

impl Covered {
    fn new(speeds: &[SmoothedSpeed], from_ns: i64, to_ns: i64) -> Self {
        let speeds = within(speeds, from_ns, to_ns);
        let mut m = 0.0;
        let mut last: Option<&SmoothedSpeed> = None;
        let by = speeds
            .iter()
            .map(|s| {
                if let Some(l) = last.replace(s) {
                    m += (l.speed_mps + s.speed_mps) / 2.0
                        * seconds(l.elapsed_realtime_ns, s.elapsed_realtime_ns);
                }
                (s.elapsed_realtime_ns, m)
            })
            .collect();
        Self {
            by,
            top: top_speed(speeds, from_ns, to_ns),
        }
    }

    fn all(&self) -> f64 {
        self.by.last().map_or(0.0, |x| x.1)
    }

    fn at(&self, t_ns: i64) -> f64 {
        let i = self.by.partition_point(|x| x.0 <= t_ns);
        i.checked_sub(1).map_or(0.0, |i| self.by[i].1)
    }
}

/// Where a shape passes a place: how far off (m), the index of the point at it or just before,
/// and the point on the shape.
type On = (f64, usize, (f64, f64));

fn on(shape: &Shape, place: &Place, within_m: f64) -> Option<On> {
    match place.station {
        Some(station) => {
            let ids = stop_ids(station);
            let (_, i) = shape
                .stops
                .iter()
                .find(|(id, _)| ids.contains(&id.as_str()))?;
            Some((0.0, *i, shape.points[*i]))
        }
        None => nearest_on(shape, place.at).filter(|(d, ..)| *d <= within_m),
    }
}

/// The track of one shape between two places on it, from `a` itself to `b` itself.
fn stretch(shape: &Shape, a: (On, (f64, f64)), b: (On, (f64, f64))) -> Track {
    let ((_, i, p), at) = a;
    let ((_, j, q), to) = b;
    let mut points = vec![at, p];
    // Each index is at the place or just before it, so the points strictly between start one on, going up.
    if i < j {
        points.extend(slice(shape, i + 1, j).points);
    } else if j < i {
        points.extend(slice(shape, i, j + 1).points);
    }
    points.extend([q, to]);
    points.dedup();
    Track::through(points)
}

/// The track between two places: along one shape past both, else along two that meet.
/// The way with the least track, and nearest the fixes; a line that serves both stations as named goes first.
fn track_between(a: &Place, b: &Place) -> Option<Track> {
    let limit = meters(a.at, b.at) * DETOUR.0 + DETOUR.1;
    let both_fixes = a.station.is_none() && b.station.is_none();
    let within_m = if both_fixes { ON_TRACK_M } else { BY_TRACK_M };
    let serves = |shape: &Shape| {
        let line = line_of_route(&shape.route);
        [a, b]
            .iter()
            .filter_map(|p| p.station)
            .all(|s| s.lines.contains(&line))
    };
    let from: Vec<(&Shape, On)> = shapes()
        .iter()
        .filter_map(|s| Some((s, on(s, a, within_m)?)))
        .collect();
    let to: Vec<(&Shape, On)> = shapes()
        .iter()
        .filter_map(|s| Some((s, on(s, b, within_m)?)))
        .collect();
    let along = |shape: &Shape, p: &On, q: &On| {
        let m = |o: &On| shape.along[o.1] + meters(shape.points[o.1], o.2);
        (m(p) - m(q)).abs()
    };
    let mut best: Option<(bool, f64, &Shape, On, On)> = None;
    for &(shape, p) in &from {
        for &(_, q) in to.iter().filter(|(s, _)| std::ptr::eq(*s, shape)) {
            let length = along(shape, &p, &q);
            // Off the track counts for more than along it, so the fixes choose among parallel ones.
            let cost = length + 3.0 * (p.0 + q.0);
            let other = !serves(shape);
            if length <= limit && best.is_none_or(|(o, c, ..)| (other, cost) < (o, c)) {
                best = Some((other, cost, shape, p, q));
            }
        }
    }
    if let Some((_, _, shape, p, q)) = best {
        return Some(stretch(shape, (p, a.at), (q, b.at)));
    }
    if both_fixes {
        return None;
    }
    // With a change of trains between, where no stop was found (or not its station).
    let mut best: Option<(f64, &Shape, On, On, &Shape, On, On)> = None;
    for &(s1, p) in &from {
        for &(s2, q) in &to {
            for &(_, i) in &s1.stops {
                let x = (0.0, i, s1.points[i]);
                let first = along(s1, &p, &x);
                if first > limit || best.is_some_and(|b| first >= b.0) {
                    continue;
                }
                for &(_, j) in &s2.stops {
                    let y = (0.0, j, s2.points[j]);
                    let walk = meters(x.2, y.2);
                    let cost = first + walk + along(s2, &y, &q) + 3.0 * (p.0 + q.0);
                    if walk <= TRANSFER_M && cost <= limit && best.is_none_or(|b| cost < b.0) {
                        best = Some((cost, s1, p, x, s2, y, q));
                    }
                }
            }
        }
    }
    let (_, s1, p, x, s2, y, q) = best?;
    let mut points = stretch(s1, (p, a.at), (x, x.2)).points;
    points.extend(stretch(s2, (y, y.2), (q, b.at)).points);
    points.dedup();
    Some(Track::through(points))
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::stations::all;

    const S: i64 = 1_000_000_000;

    fn station(name: &str, line: &str) -> &'static Station {
        all()
            .iter()
            .find(|s| s.name == name && s.lines.iter().any(|l| l == line))
            .unwrap()
    }

    fn stop(s: &'static Station, stopped_s: i64, departed_s: i64) -> StopRecord {
        StopRecord {
            stopped_ns: stopped_s * S,
            score: 1.0,
            in_subway: true,
            station: Some(s),
            doors_open_ns: None,
            doors_open_heard: false,
            doors_closed_ns: None,
            departed_ns: Some(departed_s * S),
            on_platform: false,
            alighted_ns: None,
            boarded_ns: None,
            car_before: None,
            car_after: None,
            train_change: false,
            between_stations: false,
            from_last_station: None,
        }
    }

    /// Dead reckoning gone far off, at 12 m/s but for the stops, each second.
    fn joined(
        seconds: i64,
        records: &[StopRecord],
        fixes: &[(i64, (f64, f64))],
    ) -> Vec<(f64, f64)> {
        let mut positions: Vec<_> = (0..=seconds)
            .map(|t| {
                let fix = fixes.iter().find(|f| f.0 == t).map(|f| f.1);
                let (lat, lon) = fix.unwrap_or((41.0 + t as f64 * 1e-3, -73.0));
                PositionEstimate {
                    elapsed_realtime_ns: t * S,
                    lat,
                    lon,
                    sigma_m: 500.0,
                    velocity: [0.0; 2],
                }
            })
            .collect();
        let speeds: Vec<_> = (0..=seconds)
            .map(|t| {
                let still = records
                    .iter()
                    .any(|r| (r.stopped_ns..=r.departed_ns.unwrap()).contains(&(t * S)));
                let v = if still { 0.0 } else { 12.0 };
                SmoothedSpeed {
                    elapsed_realtime_ns: t * S,
                    speed_mps: v,
                    sigma_mps: 1.0,
                    forward_mps: v,
                    backward_mps: v,
                    accel_mps2: 0.0,
                }
            })
            .collect();
        let fix_ns: Vec<i64> = fixes.iter().map(|f| f.0 * S).collect();
        join(&mut positions, &speeds, records, &fix_ns, None);
        positions.iter().map(|p| (p.lat, p.lon)).collect()
    }

    fn assert_follows(path: &[(f64, f64)], lines: &[String]) {
        for (t, w) in path.windows(2).enumerate() {
            assert!(meters(w[0], w[1]) < 40.0, "a jump at {t} s: {w:?}");
        }
        for (t, p) in path.iter().enumerate() {
            let off = crate::track::track_m(p.0, p.1, Some(lines));
            assert!(
                off.is_some_and(|m| m < 40.0),
                "off the track at {t} s: {off:?}"
            );
        }
    }

    #[test]
    fn the_whole_ride_follows_the_track() {
        // Before the first stop, between them, with one listed twice, and on after the last.
        let (a, b, c) = (
            station("Bedford Av", "L"),
            station("1 Av", "L"),
            station("14 St-Union Sq", "L"),
        );
        let records = [
            stop(a, 60, 90),
            stop(b, 290, 310),
            stop(b, 320, 330),
            stop(c, 430, 450),
        ];
        let path = joined(480, &records, &[]);
        assert_follows(&path, &["L".into()]);
        assert_eq!(path[315], (b.lat, b.lon));
        assert!(meters(path[0], (a.lat, a.lon)) > 400.0);
        assert!(meters(path[480], (c.lat, c.lon)) > 200.0);
        assert!(meters(path[480], (b.lat, b.lon)) > meters((c.lat, c.lon), (b.lat, b.lon)));
    }

    #[test]
    fn a_tunnel_between_fixes_and_a_station_follows_the_track() {
        // GNSS until the L is under Bedford Av's street, and next on the street by Union Sq.
        let (a, b, c) = (
            station("Bedford Av", "L"),
            station("1 Av", "L"),
            station("14 St-Union Sq", "L"),
        );
        let fixes = [(0, (a.lat, a.lon)), (300, (c.lat + 5e-4, c.lon))];
        let path = joined(300, &[stop(b, 180, 200)], &fixes);
        assert_follows(&path[..290], &["L".into()]);
        assert_eq!(path[190], (b.lat, b.lon));
        assert_eq!(path[300], fixes[1].1);
    }

    #[test]
    fn a_change_of_trains_with_no_stop_found_goes_by_both_lines() {
        // Bedford Av on the L to 23 St on the 6, the change at Union Sq missed.
        let (a, b) = (
            station("Bedford Av", "L"),
            station("23 St-Baruch College", "6"),
        );
        let path = joined(500, &[stop(a, 0, 10), stop(b, 490, 500)], &[]);
        assert_follows(&path, &["L".into(), "4".into(), "5".into(), "6".into()]);
    }

    #[test]
    fn a_stop_with_gnss_stays_where_gnss_has_it() {
        let a = station("Bedford Av", "L");
        let front = (a.lat + 5e-4, a.lon);
        let fixes: Vec<_> = (0..=60).map(|t| (t, front)).collect();
        let path = joined(60, &[stop(a, 20, 40)], &fixes);
        assert!(path.iter().all(|&p| p == front));
    }
}
