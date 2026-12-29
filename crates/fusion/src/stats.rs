//! A ride in numbers: how fast, how far, how long, and its stops, from the smoothed speeds, the stops, and the timeline.
//! Peaks are only from speeds sure enough to be one ([`SURE_MPS`]), and say when a faster, less sure one was left out.

use crate::fusion::{Doing, Segment, SmoothedSpeed, StopRecord};
use crate::live_speed::SUBWAY_MAX_SPEED_MPS;

/// A speed is sure enough for a peak under this sigma (m/s): 97% of those with GNSS, and about 70% without.
const SURE_MPS: f64 = 1.0;
/// The speeds without GNSS are held to the subway's top speed, so one at it is the limit, not a measurement (m/s).
const AT_LIMIT_MPS: f64 = 0.2;
/// A less sure speed this much (m/s) over the top one says the top may have been higher.
const HIGHER_BY_MPS: f64 = 1.0;
/// Slower than this (m/s), the train stands.
const STILL_MPS: f64 = 0.5;
/// The speeds come every second or so. A longer time between two (s) is a gap, and nothing's known of it.
const GAP_S: f64 = 5.0;
/// Speeding up and braking are averages over at least this long (s), so a jolt isn't one.
const SUSTAINED_S: f64 = 4.0;
/// A speed changing faster than this (m/s^2) between two samples is one corrected, not a vehicle's:
/// subway trains do 1.3, and cars rarely over this.
const JUMP_MPS2: f64 = 2.5;
/// Speeding up from a stop starts under this (m/s).
const FROM_STOP_MPS: f64 = 2.0;
/// What trains are timed to from a stop (m/s): 30 mph, and 50 km/h.
const TO_30_MPH: f64 = 30.0 * 0.44704;
const TO_50_KMH: f64 = 50.0 / 3.6;

/// Something at its most, and when.
#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Peak {
    pub value: f64,
    pub at_ns: i64,
}

/// A run from one station's departure to the stop at the next.
#[derive(Clone, Debug, PartialEq)]
pub struct Run {
    pub from: String,
    pub to: String,
    pub from_ns: i64,
    pub to_ns: i64,
    pub distance_m: f64,
    /// `None` if no speed in it is sure enough.
    pub top: Option<Peak>,
}

impl Run {
    pub fn seconds(&self) -> f64 {
        seconds(self.from_ns, self.to_ns)
    }

    pub fn average_mps(&self) -> f64 {
        self.distance_m / self.seconds()
    }
}

#[derive(Clone, Debug, Default, PartialEq)]
pub struct Stats {
    pub seconds: f64,
    pub distance_m: f64,
    /// Riding: not walking, on stairs, or in an elevator.
    pub moving_s: f64,
    pub still_s: f64,
    /// Walking, on stairs, or in an elevator, moving or not.
    pub foot_s: f64,
    /// Off the train, not on foot: standing on a platform (see [`crate::aboard`]).
    pub waiting_s: f64,
    /// In gaps between speeds: with the four above, all of `seconds`.
    pub unknown_s: f64,
    /// The average on a vehicle, its stops included.
    pub average_mps: Option<f64>,
    /// The average while riding and moving.
    pub moving_mps: Option<f64>,
    pub top: Option<Peak>,
    /// Whether a speed too unsure to be the top was faster.
    pub maybe_faster: bool,
    /// The most over [`SUSTAINED_S`], and from a stop.
    pub speeding_up: Option<Peak>,
    pub from_stop: Option<Peak>,
    /// Positive (m/s^2).
    pub braking: Option<Peak>,
    /// The least time (s) from a stop.
    pub to_30_mph: Option<Peak>,
    pub to_50_kmh: Option<Peak>,
    /// Stops the rider rode through, at a station if in the subway, and their dwells and doors (s).
    pub stops: u32,
    pub average_dwell_s: Option<f64>,
    pub longest_dwell: Option<Peak>,
    /// Averages (s) of a stop's parts, over the stops with the doors known.
    pub doors: Option<Doors>,
    pub runs: Vec<Run>,
}

/// From stopping to the doors opening, how long they stood open, and from their closing to moving (s).
#[derive(Clone, Copy, Debug, Default, PartialEq)]
pub struct Doors {
    pub to_open_s: f64,
    pub open_s: f64,
    pub to_move_s: f64,
}

fn seconds(from_ns: i64, to_ns: i64) -> f64 {
    (to_ns - from_ns) as f64 * 1e-9
}

/// Whether the speed was corrected between the two, or not known.
fn broken(a: &SmoothedSpeed, b: &SmoothedSpeed) -> bool {
    let dt = seconds(a.elapsed_realtime_ns, b.elapsed_realtime_ns);
    dt > GAP_S || (b.speed_mps - a.speed_mps).abs() > JUMP_MPS2 * dt.max(1.0)
}

/// Whether a stop is one the train made for riders: a hold between stations isn't, nor what the platform heard.
fn counts(r: &StopRecord) -> bool {
    r.in_subway && !r.between_stations && !r.on_platform
}

/// How far the ride had gone by each of some times, in order.
pub struct Traveled<'a> {
    speeds: &'a [SmoothedSpeed],
    at: usize,
    meters: f64,
}

impl<'a> Traveled<'a> {
    pub fn new(speeds: &'a [SmoothedSpeed]) -> Self {
        Traveled {
            speeds,
            at: 1,
            meters: 0.0,
        }
    }

    /// To the last speed at or before `t_ns`, which is never earlier than the time asked for last.
    pub fn until(&mut self, t_ns: i64) -> f64 {
        while let Some(b) = self.speeds.get(self.at) {
            if b.elapsed_realtime_ns > t_ns {
                break;
            }
            let a = &self.speeds[self.at - 1];
            let dt = seconds(a.elapsed_realtime_ns, b.elapsed_realtime_ns);
            let v = (a.speed_mps + b.speed_mps) / 2.0;
            // Standing still, what's left of the speed is noise.
            if dt <= GAP_S && v >= STILL_MPS {
                self.meters += v * dt;
            }
            self.at += 1;
        }
        self.meters
    }
}

/// `departures` are the trains' start surges.
pub fn stats(
    speeds: &[SmoothedSpeed],
    stops: &[StopRecord],
    timeline: &[Segment],
    departures: &[i64],
) -> Stats {
    let (Some(first), Some(last)) = (speeds.first(), speeds.last()) else {
        return Stats::default();
    };
    let mut out = Stats {
        seconds: seconds(first.elapsed_realtime_ns, last.elapsed_realtime_ns),
        ..Stats::default()
    };
    let feet: Vec<(i64, i64)> = timeline
        .iter()
        .filter(|s| !matches!(s.doing, Doing::Subway { .. }))
        .map(|s| (s.start_ns, s.end_ns))
        .collect();
    let within = |spans: &[(i64, i64)], t: i64| {
        let i = spans.partition_point(|f| f.1 < t);
        spans.get(i).is_some_and(|f| f.0 <= t)
    };
    let on_foot = |t: i64| within(&feet, t);
    let off = crate::aboard::off_train(speeds, stops, timeline, departures);
    let sure = |s: &SmoothedSpeed| {
        s.sigma_mps < SURE_MPS && (s.speed_mps - SUBWAY_MAX_SPEED_MPS).abs() > AT_LIMIT_MPS
    };
    let riding: Vec<SmoothedSpeed> = speeds
        .iter()
        .filter(|s| !on_foot(s.elapsed_realtime_ns))
        .copied()
        .collect();
    out.distance_m = Traveled::new(speeds).until(i64::MAX);
    let mut moving_m = 0.0;
    for w in speeds.windows(2) {
        let dt = seconds(w[0].elapsed_realtime_ns, w[1].elapsed_realtime_ns);
        if dt > GAP_S {
            out.unknown_s += dt;
            continue;
        }
        let v = (w[0].speed_mps + w[1].speed_mps) / 2.0;
        if on_foot(w[0].elapsed_realtime_ns) {
            out.foot_s += dt;
            continue;
        }
        if within(&off, w[0].elapsed_realtime_ns) {
            out.waiting_s += dt;
            continue;
        }
        if v >= STILL_MPS {
            out.moving_s += dt;
            moving_m += v * dt;
        } else {
            out.still_s += dt;
        }
    }
    let vehicle_s = out.moving_s + out.still_s;
    out.average_mps = (vehicle_s > 0.0).then_some(moving_m / vehicle_s);
    out.moving_mps = (out.moving_s > 0.0).then_some(moving_m / out.moving_s);
    out.top = top(riding.iter().filter(|s| sure(s)));
    out.maybe_faster = top(riding.iter())
        .is_some_and(|t| t.value > out.top.map_or(0.0, |o| o.value) + HIGHER_BY_MPS);

    // Each window of at least `SUSTAINED_S`, by its ends.
    let mut j = 0;
    for (i, a) in riding.iter().enumerate() {
        while j < riding.len()
            && seconds(a.elapsed_realtime_ns, riding[j].elapsed_realtime_ns) < SUSTAINED_S
        {
            j += 1;
        }
        let Some(b) = riding.get(j) else { break };
        let dt = seconds(a.elapsed_realtime_ns, b.elapsed_realtime_ns);
        if dt > SUSTAINED_S + 2.0
            || !riding[i..=j].iter().all(sure)
            || riding[i..=j].windows(2).any(|w| broken(&w[0], &w[1]))
        {
            continue;
        }
        let at = |value: f64| Peak {
            value,
            at_ns: a.elapsed_realtime_ns,
        };
        let rate = (b.speed_mps - a.speed_mps) / dt;
        most(&mut out.speeding_up, at(rate));
        most(&mut out.braking, at(-rate));
        if a.speed_mps < FROM_STOP_MPS {
            most(&mut out.from_stop, at(rate));
        }
    }
    out.to_30_mph = quickest(&riding, TO_30_MPH, sure);
    out.to_50_kmh = quickest(&riding, TO_50_KMH, sure);

    let made: Vec<&StopRecord> = stops.iter().filter(|r| counts(r)).collect();
    out.stops = made.len() as u32;
    let dwells: Vec<Peak> = made
        .iter()
        .filter_map(|r| {
            Some(Peak {
                value: r.dwell_s()?,
                at_ns: r.stopped_ns,
            })
        })
        .collect();
    out.average_dwell_s = mean(dwells.iter().map(|d| d.value));
    for d in dwells {
        most(&mut out.longest_dwell, d);
    }
    let parts: Vec<Doors> = made
        .iter()
        .filter(|r| r.dwell_s().is_some())
        .filter_map(|r| {
            let (open, closed) = (r.doors_open_ns?, r.doors_closed_ns?);
            Some(Doors {
                to_open_s: seconds(r.stopped_ns, open).max(0.0),
                open_s: seconds(open, closed),
                to_move_s: seconds(closed, r.departed_ns?).max(0.0),
            })
        })
        .collect();
    out.doors = mean(parts.iter().map(|d| d.open_s)).map(|open_s| Doors {
        to_open_s: mean(parts.iter().map(|d| d.to_open_s)).unwrap_or(0.0),
        open_s,
        to_move_s: mean(parts.iter().map(|d| d.to_move_s)).unwrap_or(0.0),
    });
    out.runs = made
        .windows(2)
        .filter_map(|w| run(w[0], w[1], speeds, &sure))
        .collect();
    out
}

fn run(
    a: &StopRecord,
    b: &StopRecord,
    speeds: &[SmoothedSpeed],
    sure: &impl Fn(&SmoothedSpeed) -> bool,
) -> Option<Run> {
    let (from, to) = (a.station?, b.station?);
    let (from_ns, to_ns) = (a.departed_ns?, b.stopped_ns);
    if a.rider_left() || b.train_change || from.name == to.name || to_ns <= from_ns {
        return None;
    }
    let lo = speeds.partition_point(|s| s.elapsed_realtime_ns < from_ns);
    let hi = speeds.partition_point(|s| s.elapsed_realtime_ns <= to_ns);
    Some(Run {
        from: from.name.clone(),
        to: to.name.clone(),
        from_ns,
        to_ns,
        distance_m: crate::track::covered_m(speeds, from_ns, to_ns),
        top: top(speeds[lo..hi].iter().filter(|s| sure(s))),
    })
}

fn top<'a>(speeds: impl Iterator<Item = &'a SmoothedSpeed>) -> Option<Peak> {
    speeds
        .max_by(|a, b| a.speed_mps.total_cmp(&b.speed_mps))
        .filter(|s| s.speed_mps >= STILL_MPS)
        .map(|s| Peak {
            value: s.speed_mps,
            at_ns: s.elapsed_realtime_ns,
        })
}

fn most(best: &mut Option<Peak>, new: Peak) {
    if new.value > 0.0 && best.is_none_or(|b| new.value > b.value) {
        *best = Some(new);
    }
}

fn mean(values: impl Iterator<Item = f64>) -> Option<f64> {
    let (n, sum) = values.fold((0, 0.0), |(n, sum), v| (n + 1, sum + v));
    (n > 0).then(|| sum / f64::from(n))
}

/// The least time (s) from standing to `to_mps`, all of it sure, and when it started.
fn quickest(
    speeds: &[SmoothedSpeed],
    to_mps: f64,
    sure: impl Fn(&SmoothedSpeed) -> bool,
) -> Option<Peak> {
    let mut best: Option<Peak> = None;
    let mut stood: Option<i64> = None;
    let mut last: Option<&SmoothedSpeed> = None;
    for s in speeds {
        let t = s.elapsed_realtime_ns;
        if last.is_some_and(|l| broken(l, s)) || !sure(s) {
            stood = None;
        } else if s.speed_mps < STILL_MPS {
            stood = Some(t);
        } else if s.speed_mps >= to_mps
            && let (Some(from), Some(l)) = (stood.take(), last)
        {
            let part = (to_mps - l.speed_mps) / (s.speed_mps - l.speed_mps);
            let value =
                seconds(from, l.elapsed_realtime_ns) + part * seconds(l.elapsed_realtime_ns, t);
            if best.is_none_or(|b| value < b.value) {
                best = Some(Peak { value, at_ns: from });
            }
        }
        last = Some(s);
    }
    best
}

#[cfg(test)]
mod tests {
    use super::*;

    const S: i64 = 1_000_000_000;

    /// Standing 10 s, up at 1 m/s^2 to 20 m/s, 60 s there, down at 1.25 m/s^2, and standing 14 s.
    fn ride(sigma: f64) -> Vec<SmoothedSpeed> {
        (0..=120)
            .map(|t| {
                let v = match t {
                    0..=10 => 0.0,
                    11..=30 => f64::from(t - 10),
                    31..=90 => 20.0,
                    91..=106 => 20.0 - 1.25 * f64::from(t - 90),
                    _ => 0.0,
                };
                SmoothedSpeed {
                    elapsed_realtime_ns: i64::from(t) * S,
                    speed_mps: v,
                    sigma_mps: sigma,
                    forward_mps: v,
                    backward_mps: v,
                    accel_mps2: 0.0,
                }
            })
            .collect()
    }

    #[test]
    fn a_ride_in_numbers() {
        let s = stats(&ride(0.3), &[], &[], &[]);
        assert!((s.seconds - 120.0).abs() < 1e-9);
        assert!((s.distance_m - 1560.0).abs() < 1.0, "{}", s.distance_m);
        assert!((s.moving_s - 96.0).abs() <= 1.0 && (s.still_s - 24.0).abs() <= 1.0);
        assert_eq!(s.top.unwrap().value, 20.0);
        assert!(!s.maybe_faster);
        assert!((s.from_stop.unwrap().value - 1.0).abs() < 1e-9);
        assert!((s.braking.unwrap().value - 1.25).abs() < 1e-9);
        assert!((s.to_30_mph.unwrap().value - TO_30_MPH).abs() < 1e-9);
        assert_eq!(s.to_50_kmh.unwrap().at_ns, 10 * S);
    }

    #[test]
    fn unsure_speeds_and_walks_set_no_records() {
        let mut speeds = ride(0.3);
        for s in &mut speeds[40..60] {
            (s.speed_mps, s.sigma_mps) = (24.0, 2.0);
        }
        let s = stats(&speeds, &[], &[], &[]);
        assert_eq!(s.top.unwrap().value, 20.0);
        assert!(s.maybe_faster);
        // One at the subway's limit is the limit's.
        speeds[50].speed_mps = SUBWAY_MAX_SPEED_MPS;
        speeds[50].sigma_mps = 0.1;
        assert_eq!(stats(&speeds, &[], &[], &[]).top.unwrap().value, 20.0);

        let s = stats(&ride(3.0), &[], &[], &[]);
        assert_eq!((s.top, s.braking, s.to_30_mph), (None, None, None));
        assert!(s.maybe_faster && s.moving_mps.is_some());

        // Taken for standing a moment, at full speed.
        let mut speeds = ride(0.3);
        speeds[50].speed_mps = 0.5;
        let s = stats(&speeds, &[], &[], &[]);
        assert!((s.braking.unwrap().value - 1.25).abs() < 1e-9);
        assert!((s.speeding_up.unwrap().value - 1.0).abs() < 1e-9);

        let walk = Segment {
            start_ns: 0,
            end_ns: 120 * S,
            doing: Doing::Walking,
        };
        let s = stats(&ride(0.3), &[], &[walk], &[]);
        assert_eq!((s.top, s.moving_s, s.moving_mps), (None, 0.0, None));
        assert!(s.distance_m > 1500.0);
    }

    #[test]
    fn the_times_add_up_to_the_total() {
        // On foot for the last 20 s, with 10 s of speeds missing before.
        let mut speeds = ride(0.3);
        speeds.drain(51..60);
        let walk = Segment {
            start_ns: 100 * S,
            end_ns: 120 * S,
            doing: Doing::Walking,
        };
        let s = stats(&speeds, &[], &[walk], &[]);
        assert!((s.unknown_s - 10.0).abs() < 1e-9, "{}", s.unknown_s);
        assert!((s.foot_s - 20.0).abs() < 1e-9, "{}", s.foot_s);
        assert!(s.moving_s > 0.0 && s.still_s > 0.0);
        let sum = s.moving_s + s.still_s + s.foot_s + s.waiting_s + s.unknown_s;
        assert!((sum - s.seconds).abs() < 1e-9, "{sum} {}", s.seconds);
        let vehicle_m = s.moving_mps.unwrap() * s.moving_s;
        assert_eq!(s.average_mps, Some(vehicle_m / (s.moving_s + s.still_s)));
    }
}
