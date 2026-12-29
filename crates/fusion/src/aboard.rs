//! When the rider wasn't on a train: from getting off one, or the start, until boarding the next.

use crate::fusion::{Doing, Segment, SmoothedSpeed, StopRecord};

/// Faster than any run (m/s), and surer than this (m/s): the rider is riding, whatever the stops say.
const RIDING_MPS: f64 = 6.0;
const RIDING_SIGMA_MPS: f64 = 1.5;
/// A train boarded with no steps felt was boarded at most this long (ns) before it left: a usual dwell.
const DWELL_NS: i64 = 30_000_000_000;
/// The speed can still be settling this long after getting off (ns).
const CLEAR_NS: i64 = 10_000_000_000;

/// The times (start, end) off the train, in order: nothing's told of a ride with no stop or departure found.
/// `departures` are the trains' start surges, for the first train, which can leave before any stop is found.
pub fn off_train(
    speeds: &[SmoothedSpeed],
    stops: &[StopRecord],
    timeline: &[Segment],
    departures: &[i64],
) -> Vec<(i64, i64)> {
    let (Some(first), Some(last)) = (speeds.first(), speeds.last()) else {
        return Vec::new();
    };
    let (first, last) = (first.elapsed_realtime_ns, last.elapsed_realtime_ns);
    // The end of the last walk between two times: a train boarded unfelt was boarded then.
    let walked_until = |from: i64, to: i64| {
        timeline
            .iter()
            .filter(|s| {
                !matches!(s.doing, Doing::Subway { .. }) && s.start_ns < to && s.end_ns > from
            })
            .map(|s| s.end_ns.min(to))
            .max()
    };
    // Standing on since that walk was waiting, until the train that left before `to` can have come.
    let boarded = |from: i64, to: i64| {
        let left = departures[..departures.partition_point(|&d| d <= to)]
            .last()
            .copied()
            .filter(|&d| d > from);
        let walked = walked_until(from, left.unwrap_or(to))?;
        Some(left.map_or(walked, |d| walked.max(d - DWELL_NS)))
    };
    let mut out: Vec<(i64, i64)> = Vec::new();
    let mut off: Option<i64> = None;
    let until_stop = stops.first().map_or(i64::MAX, |r| r.stopped_ns);
    if let Some(&left) = departures.first().filter(|&&d| d < until_stop) {
        out.extend(boarded(first, left).map(|end| (first, end)));
    } else if stops.first().is_some_and(|r| r.on_platform) {
        off = Some(first);
    }
    for (i, r) in stops.iter().enumerate() {
        if r.on_platform {
            let since = *off.get_or_insert(r.stopped_ns);
            // Another train met on the platform next: this one left without the rider.
            let left_behind = stops.get(i + 1).is_some_and(|n| n.on_platform);
            if let Some(on) = r.boarded_ns.or(r.departed_ns).filter(|_| !left_behind) {
                out.push((since, on));
                off = None;
            }
            continue;
        }
        if let Some(since) = off.take() {
            out.push((since, boarded(since, r.stopped_ns).unwrap_or(since)));
        }
        if r.rider_left() {
            match (r.alighted_ns, r.boarded_ns) {
                (Some(a), Some(b)) => out.push((a, b)),
                (a, _) => off = a,
            }
        }
    }
    out.extend(off.map(|since| (since, last)));
    for (from, to) in &mut out {
        let i = speeds.partition_point(|s| s.elapsed_realtime_ns < *from + CLEAR_NS);
        let rode = speeds[i..]
            .iter()
            .take_while(|s| s.elapsed_realtime_ns < *to)
            .find(|s| s.speed_mps > RIDING_MPS && s.sigma_mps < RIDING_SIGMA_MPS)
            .map(|s| s.elapsed_realtime_ns);
        if let Some(rode) = rode {
            *to = walked_until(*from, rode).unwrap_or(rode);
        }
    }
    out.retain(|(from, to)| to > from);
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    const S: i64 = 1_000_000_000;

    fn speeds(to_s: i64, riding: std::ops::Range<i64>) -> Vec<SmoothedSpeed> {
        (0..=to_s)
            .map(|t| SmoothedSpeed {
                elapsed_realtime_ns: t * S,
                speed_mps: if riding.contains(&t) { 12.0 } else { 0.0 },
                sigma_mps: 0.5,
                forward_mps: 0.0,
                backward_mps: 0.0,
                accel_mps2: 0.0,
            })
            .collect()
    }

    fn walk(from_s: i64, to_s: i64) -> Segment {
        Segment {
            start_ns: from_s * S,
            end_ns: to_s * S,
            doing: Doing::Walking,
        }
    }

    fn stop(at_s: i64) -> StopRecord {
        StopRecord {
            stopped_ns: at_s * S,
            score: 1.0,
            in_subway: true,
            station: None,
            doors_open_ns: None,
            doors_open_heard: false,
            doors_closed_ns: None,
            departed_ns: None,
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

    #[test]
    fn off_the_train_between_two() {
        let speeds = speeds(600, 0..0);
        // Off at 100 s, a train that left without the rider at 200 s, and on the next at 330 s.
        let off = StopRecord {
            alighted_ns: Some(100 * S),
            ..stop(95)
        };
        let passed = StopRecord {
            on_platform: true,
            departed_ns: Some(230 * S),
            ..stop(200)
        };
        let boarded = StopRecord {
            on_platform: true,
            boarded_ns: Some(330 * S),
            departed_ns: Some(340 * S),
            ..stop(320)
        };
        let stops = [off.clone(), passed, boarded];
        assert_eq!(off_train(&speeds, &stops, &[], &[]), [(100 * S, 330 * S)]);
        // The next train boarded unfelt: on it from the last steps before its first stop.
        let stops = [off.clone(), stop(400)];
        let walks = [walk(100, 140), walk(290, 300)];
        assert_eq!(
            off_train(&speeds, &stops, &walks, &[]),
            [(100 * S, 300 * S)]
        );
        // Off for good.
        assert_eq!(off_train(&speeds, &[off], &[], &[]), [(100 * S, 600 * S)]);
    }

    #[test]
    fn before_the_first_train() {
        let speeds = speeds(600, 0..0);
        let walks = [walk(10, 60), walk(170, 180)];
        // Away at 200 s, before any stop was found.
        let off = off_train(&speeds, &[stop(300)], &walks, &[200 * S]);
        assert_eq!(off, [(0, 180 * S)]);
        // Started aboard: no steps before it left.
        assert!(off_train(&speeds, &[stop(300)], &[], &[200 * S]).is_empty());
        assert!(off_train(&speeds, &[], &walks, &[]).is_empty());
    }

    #[test]
    fn riding_isnt_waiting() {
        // Off at 100 s, and riding from 300 s with no stop found.
        let off = StopRecord {
            alighted_ns: Some(100 * S),
            ..stop(95)
        };
        assert_eq!(
            off_train(&speeds(600, 300..500), &[off], &[], &[]),
            [(100 * S, 300 * S)]
        );
    }
}
