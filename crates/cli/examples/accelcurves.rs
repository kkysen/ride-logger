// Scratch (item 28): the trains' acceleration curves from GNSS on open track, per line, car model, and CBTC.
// For each labeled run (session, minutes from the first fix, line, car model, CBTC, grade), the GNSS speeds
// (accuracy 25 m or better, a speed accuracy of 1.5 m/s or better, 55 mph or less) are split at stops into legs;
// in each leg the acceleration is the change in speed over 6 to 8 s between fixes (shorter is GNSS noise),
// dropped over 2 m/s² (no train does that; it's a bad fix).
// Printed per run: each leg's stations, top speed, the time from a stop to 20 and 30 mph, and the acceleration
// while speeding up and braking by speed (5 mph bins: median and 90th percentile, m/s²).
// Then the same pooled per car model and CBTC, and per CBTC alone, with the departures and the times to 20 and 30 mph.
// `ONLY=<session>` runs one session's runs. `DUMP=1` prints every fix's speed and acceleration;
// `CSV=path` writes every sample (run, model, CBTC, grade, speed, acceleration, and its sigma from the fixes'
// speed accuracies) for `data/work/track/fit_curves.py`.
use ride_fusion::stations::nearest;
use ride_session::read::Session;
use ride_session::track::gps_segments;
use std::collections::BTreeMap;
use std::io::Write;

const MPH: f64 = 0.44704;
const ACCURACY_M: f32 = 25.0;
const SPEED_ACCURACY_MPS: f32 = 1.5;
/// Over this (m/s, 55 mph) is a bad fix: no NYC subway train goes faster.
const MAX_MPS: f64 = 55.0 * MPH;
/// The JFK AirTrain's car model label; its top speed is about 60 mph, so its fixes are capped at `MAX_AIRTRAIN_MPS`.
const AIRTRAIN: &str = "AirTrain (ART 200)";
/// Over this (m/s, 70 mph) is a bad fix on the AirTrain.
const MAX_AIRTRAIN_MPS: f64 = 70.0 * MPH;
/// Over this (m/s²) either way is a bad fix: past every model's emergency rate (3.2 mph/s, 1.43 m/s²) with margin.
const MAX_MPS2: f64 = 2.0;
/// A change in speed faster than this (m/s²) between consecutive fixes is a fault's edge.
const JUMP_MPS2: f64 = 2.5;
/// A time to 20 or 30 mph counts only with no gap between fixes longer than this (s) on the way.
const MAX_GAP_S: f64 = 3.0;
/// Every model ridden is rated 2.5 mph/s motoring (m/s²).
const RATED_MPS2: f64 = 2.5 * MPH;
/// Under this (m/s) is stopped; a leg is from one stop to the next.
const STOPPED_MPS: f64 = 0.5;
/// Speeding up or braking at least this (m/s²); between is cruising.
const MOVING_MPS2: f64 = 0.1;
const BIN_MPH: f64 = 5.0;

/// A labeled run: session, start and end (minutes from the first fix), line, car model,
/// whether all its track is CBTC (`ride_fusion::track::cbtc_stretch`), and whether a steep grade
/// (a bridge, portal, or ramp) is in it.
type Run = (
    &'static str,
    f64,
    f64,
    &'static str,
    &'static str,
    bool,
    bool,
);

/// The runs, from `crates/cli/examples/aboveground.rs` over every session, labeled from the rider's notes,
/// car numbers, and the recorded GTFS-RT feeds (models from Wikipedia's fleet listing, 2026-11-08 and 2026-12-10).
/// No run crosses a CBTC boundary: the 7 (Flushing) and the L (Canarsie) are CBTC throughout, the rest have none.
const RUNS: &[Run] = &[
    ("20261020-154951", 0.0, 2.6, "7", "R188", true, false),
    ("20261020-154951", 4.7, 21.0, "7", "R188", true, false),
    ("20261020-184134", 16.4, 26.8, "7", "R188", true, false),
    (
        "20261024-220437",
        5.2,
        8.4,
        "D/N/Q (car 2718)",
        "R68",
        false,
        true,
    ),
    ("20261027-220431", 0.0, 14.9, "5", "R142", false, false),
    (
        "20261027-220431",
        20.7,
        25.9,
        "2 express",
        "R142",
        false,
        false,
    ),
    ("20261027-220431", 51.1, 67.9, "4", "R142", false, false),
    ("20261031-215706", 16.8, 19.3, "1", "R62A", false, false),
    (
        "20261103-180153",
        2.8,
        10.8,
        "W (car 5546, noted wrong)",
        "R46?",
        false,
        false,
    ),
    (
        "20261103-185919",
        6.5,
        8.5,
        "1 (car 2387)",
        "R62A",
        false,
        false,
    ),
    ("20261104-030354", 3.5, 5.0, "1", "R62A", false, false),
    (
        "20261105-220621",
        0.6,
        4.3,
        "M (car 8582)",
        "R160",
        false,
        false,
    ),
    (
        "20261105-220621",
        6.7,
        18.0,
        "M, Williamsburg Bridge",
        "R160",
        false,
        true,
    ),
    (
        "20261107-175954",
        3.5,
        11.7,
        "N (car 5078)",
        "R68A",
        false,
        false,
    ),
    // Pulled 2026-12-10.
    (
        "20261116-135314",
        1.0,
        30.4,
        "J west (car 8607)",
        "R160",
        false,
        false,
    ),
    (
        "20261116-145702",
        12.9,
        16.0,
        "L to Canarsie (car 8152), off and back onto the el",
        "R143",
        true,
        true,
    ),
    (
        "20261116-145702",
        16.0,
        18.0,
        "L to Canarsie (car 8152)",
        "R143",
        true,
        false,
    ),
    (
        "20261116-145702",
        23.5,
        30.0,
        "3 west (car 1558)",
        "R62",
        false,
        false,
    ),
    (
        "20261120-164053",
        0.5,
        3.5,
        "7 (car 7381)",
        "R188",
        true,
        false,
    ),
    (
        "20261120-164053",
        8.0,
        19.0,
        "7 (car 7461)",
        "R188",
        true,
        false,
    ),
    (
        "20261120-203652",
        0.0,
        10.4,
        "7 (car 7216)",
        "R188",
        true,
        false,
    ),
    // No car number noted; the rider (2026-12-10): an R46 or an R68.
    (
        "20261123-144704",
        4.65,
        11.8,
        "N or W south (car not noted)",
        "R46 or R68",
        false,
        false,
    ),
    (
        "20261123-144704",
        16.7,
        23.0,
        "W north (car 2702)",
        "R68",
        false,
        false,
    ),
    (
        "20261123-144704",
        26.4,
        28.6,
        "W north (car 2702)",
        "R68",
        false,
        false,
    ),
    (
        "20261127-182038",
        0.0,
        2.0,
        "G north (cars 4050-4054)",
        "R211T",
        false,
        true,
    ),
    (
        "20261127-182038",
        33.5,
        36.0,
        "7 (car 7859)",
        "R188",
        true,
        true,
    ),
    (
        "20261128-170851",
        0.43,
        4.2,
        "A (car 4419)",
        "R211A",
        false,
        false,
    ),
    (
        "20261116-103557",
        2.9,
        8.0,
        "AirTrain",
        AIRTRAIN,
        true,
        false,
    ),
    (
        "20261116-134144",
        0.0,
        5.2,
        "AirTrain",
        AIRTRAIN,
        true,
        false,
    ),
];

#[derive(Default)]
struct Bins {
    up: BTreeMap<i64, Vec<f64>>,
    down: BTreeMap<i64, Vec<f64>>,
}

impl Bins {
    fn add(&mut self, v: f64, a: f64) {
        let bin = (v / MPH / BIN_MPH) as i64;
        if a >= MOVING_MPS2 {
            self.up.entry(bin).or_default().push(a);
        } else if a <= -MOVING_MPS2 {
            self.down.entry(bin).or_default().push(-a);
        }
    }

    fn print(&self) {
        for (name, m) in [("speeding up", &self.up), ("braking", &self.down)] {
            let cells: Vec<String> = m
                .iter()
                .filter(|(_, v)| v.len() >= 3)
                .map(|(b, v)| {
                    let mut v = v.clone();
                    format!(
                        "{}-{}: {:.2}/{:.2} (n {})",
                        b * BIN_MPH as i64,
                        (b + 1) * BIN_MPH as i64,
                        quantile(&mut v, 0.5),
                        quantile(&mut v, 0.9),
                        v.len()
                    )
                })
                .collect();
            println!("    {name} (mph: median/90th m/s²): {}", cells.join(", "));
        }
    }
}

fn quantile(v: &mut [f64], p: f64) -> f64 {
    v.sort_by(f64::total_cmp);
    v[((v.len() - 1) as f64 * p).round() as usize]
}

/// A pooled group: its bins, the runs and legs in it, the departures from a stop, and the times to 20 and 30 mph.
#[derive(Default)]
struct Group {
    bins: Bins,
    runs: usize,
    legs: usize,
    departures: usize,
    to20: Vec<f64>,
    to30: Vec<f64>,
    /// Each departure's peak acceleration from 5 to 25 mph (m/s²).
    peaks: Vec<f64>,
    /// Each leg's time from 20 to 30 mph, for legs topping out at 35 mph or more (s).
    t20to30: Vec<f64>,
}

impl Group {
    fn print(&self) {
        let times = |v: &[f64]| {
            if v.is_empty() {
                return "none".to_string();
            }
            let mut v = v.to_vec();
            format!(
                "median {:.1} s, fastest {:.1} s (n {})",
                quantile(&mut v, 0.5),
                quantile(&mut v, 0.0),
                v.len()
            )
        };
        println!(
            "    {} runs, {} legs, {} departures from a stop; 0 to 20 mph {}; 0 to 30 mph {}",
            self.runs,
            self.legs,
            self.departures,
            times(&self.to20),
            times(&self.to30)
        );
        let over = self.peaks.iter().filter(|&&a| a > RATED_MPS2).count();
        let mut peaks = self.peaks.clone();
        peaks.sort_by(f64::total_cmp);
        let peaks: Vec<String> = peaks.iter().map(|a| format!("{a:.2}")).collect();
        println!(
            "    peak 5-25 mph: {over} of {} departures over the rated {RATED_MPS2} m/s² ({}); 20 to 30 mph (legs to 35+ mph): {}",
            self.peaks.len(),
            peaks.join(" "),
            times(&self.t20to30)
        );
        self.bins.print();
    }
}

fn mmss(s: f64) -> String {
    let s = s.round() as i64;
    format!("{}:{:02}", s / 60, s % 60)
}

fn station(p: (f64, f64)) -> String {
    nearest(p.0, p.1).map_or("?".into(), |(s, d)| format!("{} ({d:.0} m)", s.name))
}

fn main() -> anyhow::Result<()> {
    let dump = std::env::var("DUMP").is_ok();
    let only = std::env::var("ONLY").ok();
    let mut csv = match std::env::var("CSV") {
        Ok(p) => {
            let mut f = std::fs::File::create(p)?;
            writeln!(f, "run,t,model,cbtc,grade,v_mps,a_mps2,sigma_mps2")?;
            Some(f)
        }
        Err(_) => None,
    };
    let mut by_model: BTreeMap<(&str, bool, bool), Group> = BTreeMap::new();
    let mut by_cbtc: BTreeMap<(bool, bool), Group> = BTreeMap::new();
    for &(session, from_min, to_min, line, model, cbtc, grade) in RUNS {
        if only.as_deref().is_some_and(|o| o != session) {
            continue;
        }
        let s = Session::open(format!("data/sessions/{session}"))?;
        let fixes: Vec<_> = gps_segments(&s.read_records("location")?.chunks)
            .into_iter()
            .flatten()
            .collect();
        let t0 = fixes.first().map_or(0, |f| f.elapsed_realtime_ns);
        let secs = |t: i64| (t - t0) as f64 / 1e9;
        // Time, speed, its sigma, and where.
        let pts: Vec<(f64, f64, f64, (f64, f64))> = fixes
            .iter()
            .filter(|f| {
                let t = secs(f.elapsed_realtime_ns);
                t >= from_min * 60.0
                    && t <= to_min * 60.0
                    && f.horizontal_accuracy_meters
                        .is_some_and(|a| a <= ACCURACY_M)
                    && f.speed_accuracy_meters_per_second
                        .is_none_or(|a| a <= SPEED_ACCURACY_MPS)
            })
            .filter_map(|f| {
                let sigma = f
                    .speed_accuracy_meters_per_second
                    .unwrap_or(SPEED_ACCURACY_MPS) as f64;
                let v = f.speed_meters_per_second? as f64;
                (v <= if model == AIRTRAIN {
                    MAX_AIRTRAIN_MPS
                } else {
                    MAX_MPS
                })
                .then_some((
                    secs(f.elapsed_realtime_ns),
                    v,
                    sigma,
                    (f.latitude_degrees, f.longitude_degrees),
                ))
            })
            .collect();
        // A GNSS fault after a stop ramps the speed up with an impossible jump at each end (Mon Nov 23,
        // 2:47 pm, at 19:48: 11 to 23 mph in 1 s, up to 53 mph, then back to 24 mph in 1 s): drop the fixes
        // between two jumps over JUMP_MPS2 that are 15 s apart at most.
        let jumps: Vec<usize> = (1..pts.len())
            .filter(|&i| (pts[i].1 - pts[i - 1].1).abs() / (pts[i].0 - pts[i - 1].0) > JUMP_MPS2)
            .collect();
        let mut bad = vec![false; pts.len()];
        for w in jumps.windows(2) {
            if pts[w[1]].0 - pts[w[0]].0 <= 15.0 {
                bad[w[0]..w[1]].iter_mut().for_each(|b| *b = true);
            }
        }
        let faulty = bad.iter().filter(|&&b| b).count();
        let pts: Vec<_> = pts
            .into_iter()
            .zip(bad)
            .filter_map(|(p, b)| (!b).then_some(p))
            .collect();
        println!(
            "== {session} {}-{}: {line}, {model}{}{}, {} fixes ({faulty} dropped as a ramp fault)",
            mmss(from_min * 60.0),
            mmss(to_min * 60.0),
            if cbtc { ", CBTC" } else { "" },
            if grade { ", grade" } else { "" },
            pts.len()
        );
        let mut bins = Bins::default();
        let model_group = by_model.entry((model, cbtc, grade)).or_default();
        model_group.runs += 1;
        by_cbtc.entry((cbtc, grade)).or_default().runs += 1;
        // The acceleration at each fix: over the nearest fixes at least 3 s either side, 8 s apart at most.
        let mut accel = Vec::new();
        let mut dropped = 0;
        for (i, &(t, v, _, _)) in pts.iter().enumerate() {
            let before = pts[..i].iter().rev().find(|p| t - p.0 >= 3.0);
            let after = pts[i + 1..].iter().find(|p| p.0 - t >= 3.0);
            let a = match (before, after) {
                (Some(b), Some(c)) if c.0 - b.0 <= 8.0 => {
                    Some(((c.1 - b.1) / (c.0 - b.0), b.2.hypot(c.2) / (c.0 - b.0)))
                }
                _ => None,
            };
            let a = a.filter(|a| {
                let ok = a.0.abs() <= MAX_MPS2;
                dropped += usize::from(!ok);
                ok
            });
            if let (Some(f), Some((a, sigma))) = (csv.as_mut(), a) {
                writeln!(
                    f,
                    "{session} {from_min},{},{model},{cbtc},{grade},{v:.3},{a:.4},{sigma:.4}",
                    mmss(t)
                )?;
            }
            let a = a.map(|a| a.0);
            if dump {
                println!("    {} {:.1} mph {a:.2?}", mmss(t), v / MPH);
            }
            if let Some(a) = a {
                bins.add(v, a);
                by_model
                    .get_mut(&(model, cbtc, grade))
                    .unwrap()
                    .bins
                    .add(v, a);
                by_cbtc.get_mut(&(cbtc, grade)).unwrap().bins.add(v, a);
            }
            accel.push(a);
        }
        if dropped > 0 {
            println!("  {dropped} accelerations over {MAX_MPS2} m/s² dropped");
        }
        // Legs: from one stop (or the run's start) to the next.
        let mut start = 0;
        for i in 1..=pts.len() {
            let end = i == pts.len() || (pts[i].1 < STOPPED_MPS && pts[i - 1].1 >= STOPPED_MPS);
            if !end {
                continue;
            }
            let leg = &pts[start..i];
            start = i;
            let Some(top) = leg.iter().map(|p| p.1).reduce(f64::max) else {
                continue;
            };
            if top < 5.0 * MPH || leg.len() < 10 {
                continue;
            }
            // From the last stopped fix before the first at 2 m/s (not the dwell) to the first at 20 and 30 mph.
            let moving = leg.iter().position(|p| p.1 >= 2.0);
            let from_stop = moving.and_then(|m| leg[..m].iter().rposition(|p| p.1 < STOPPED_MPS));
            // None when the fixes have a gap over MAX_GAP_S on the way (Mon Nov 16, 2:57 pm, at 16:05 on the L:
            // 34 s without a fix after Sutter Av read as 40 s to 20 mph).
            let reach = |mph: f64| {
                let s = from_stop?;
                let r = s + leg[s..].iter().position(|p| p.1 >= mph * MPH)?;
                leg[s..=r]
                    .windows(2)
                    .all(|w| w[1].0 - w[0].0 <= MAX_GAP_S)
                    .then(|| leg[r].0 - leg[s].0)
            };
            let cruise: Vec<f64> = leg
                .iter()
                .zip(&accel[start - leg.len()..start])
                .filter(|(p, a)| p.1 >= 15.0 * MPH && a.is_some_and(|a| a.abs() < MOVING_MPS2))
                .map(|(p, _)| p.1 / MPH)
                .collect();
            // The peak from 5 to 25 mph, only for a departure seen from 5 mph (no gap over MAX_GAP_S
            // in the fixes from the stop to the first at 10 mph), so a missed start isn't read as a low peak.
            let accels = &accel[start - leg.len()..start];
            let peak = from_stop
                .filter(|&s| {
                    leg[s..]
                        .iter()
                        .position(|p| p.1 >= 10.0 * MPH)
                        .is_some_and(|r| {
                            leg[s..=s + r]
                                .windows(2)
                                .all(|w| w[1].0 - w[0].0 <= MAX_GAP_S)
                        })
                })
                .and_then(|_| {
                    leg.iter()
                        .zip(accels)
                        .filter(|(p, _)| (5.0 * MPH..=25.0 * MPH).contains(&p.1))
                        .filter_map(|(_, a)| *a)
                        .reduce(f64::max)
                });
            // From crossing 20 mph to crossing 30 (each interpolated between the fixes either side),
            // with no gap over MAX_GAP_S from the fix before 20 mph to the first at 30.
            let t20to30 = (top >= 35.0 * MPH)
                .then(|| {
                    let a = leg.iter().position(|p| p.1 >= 20.0 * MPH)?.checked_sub(1)?;
                    let b = a + leg[a..].iter().position(|p| p.1 >= 30.0 * MPH)?;
                    let cross = |i: usize, mph: f64| {
                        let (p, q) = (leg[i - 1], leg[i]);
                        p.0 + (mph * MPH - p.1) / (q.1 - p.1) * (q.0 - p.0)
                    };
                    leg[a..=b]
                        .windows(2)
                        .all(|w| w[1].0 - w[0].0 <= MAX_GAP_S)
                        .then(|| cross(b, 30.0) - cross(a + 1, 20.0))
                })
                .flatten();
            for g in [
                by_model.get_mut(&(model, cbtc, grade)).unwrap(),
                by_cbtc.get_mut(&(cbtc, grade)).unwrap(),
            ] {
                g.legs += 1;
                g.departures += usize::from(from_stop.is_some());
                g.to20.extend(reach(20.0));
                g.to30.extend(reach(30.0));
                g.peaks.extend(peak);
                g.t20to30.extend(t20to30);
            }
            println!(
                "  leg {} to {} ({}), {} to {}: top {:.0} mph, cruise {}, 0 to 20 mph {}, to 30 mph {}, 20 to 30 mph {}, peak 5-25 mph {}",
                mmss(leg[0].0),
                mmss(leg.last().unwrap().0),
                mmss(leg.last().unwrap().0 - leg[0].0),
                station(leg[0].3),
                station(leg.last().unwrap().3),
                top / MPH,
                if cruise.is_empty() {
                    "none".into()
                } else {
                    format!(
                        "{:.0} to {:.0} mph ({} s)",
                        cruise.iter().copied().reduce(f64::min).unwrap(),
                        cruise.iter().copied().reduce(f64::max).unwrap(),
                        cruise.len()
                    )
                },
                reach(20.0).map_or("-".into(), |s| format!("{s:.0} s")),
                reach(30.0).map_or("-".into(), |s| format!("{s:.0} s")),
                t20to30.map_or("-".into(), |s| format!("{s:.1} s")),
                peak.map_or("-".into(), |a| format!("{a:.2} m/s²")),
            );
        }
        bins.print();
    }
    println!("== by car model and CBTC");
    for ((model, cbtc, grade), g) in &by_model {
        println!(
            "  {model}{}{}",
            if *cbtc { ", CBTC" } else { "" },
            if *grade { ", grade" } else { "" }
        );
        g.print();
    }
    println!("== by CBTC");
    for ((cbtc, grade), g) in &by_cbtc {
        println!(
            "  {}{}",
            if *cbtc { "CBTC" } else { "not CBTC" },
            if *grade { ", grade" } else { "" }
        );
        g.print();
    }
    Ok(())
}
