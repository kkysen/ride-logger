// Scratch: `<session>...`: each ride's `ride_fusion::summary`, with its taps' stations unknown, for reading.
use ride_fusion::replay::{Options, replay_with};
fn main() -> anyhow::Result<()> {
    for dir in std::env::args().skip(1) {
        let s = ride_session::read::Session::open(&dir)?;
        let r = replay_with(
            &s,
            &Options {
                no_statuses: true,
                heard_dir: std::env::var_os("HEARD").map(Into::into),
                ..Options::default()
            },
        )?;
        let stats = ride_fusion::stats::stats(&r.smoothed, &r.stops, &r.timeline, &r.departures);
        let x = ride_fusion::summary::summary(
            s.info.start_elapsed_realtime_ns,
            &r.stops,
            &r.timeline,
            &stats,
            &r.named,
            &r.departures,
        );
        if std::env::var_os("STOPS").is_some() {
            let t0 = s.info.start_elapsed_realtime_ns;
            let m = |t: i64| {
                let s = (t - t0) / 1_000_000_000;
                format!("{}:{:02}", s / 60, s % 60)
            };
            let o = |t: Option<i64>| t.map_or("-".into(), m);
            for r in &r.stops {
                println!(
                    "  {} {:?} dep {} off {} on {} plat {} between {} sub {} left {} change {}",
                    m(r.stopped_ns),
                    r.station.map(|s| &s.name),
                    o(r.departed_ns),
                    o(r.alighted_ns),
                    o(r.boarded_ns),
                    r.on_platform,
                    r.between_stations,
                    r.in_subway,
                    r.rider_left(),
                    r.train_change,
                );
            }
            for t in &r.timeline {
                println!("  {}..{} {:?}", m(t.start_ns), m(t.end_ns), t.doing);
            }
            println!(
                "  departures {:?}",
                r.departures.iter().map(|d| m(*d)).collect::<Vec<_>>()
            );
            println!(
                "  named {:?}",
                r.named
                    .iter()
                    .map(|(a, b, s)| (m(*a), m(*b), &s.name))
                    .collect::<Vec<_>>()
            );
        }
        let n =
            |s: Option<&ride_fusion::stations::Station>| s.map_or("?".into(), |s| s.name.clone());
        println!(
            "{} {:?} [{}] {} > {} via {:?} stops {} {:.0} min {:.1} mi",
            &dir[dir.len() - 15..],
            x.kind,
            x.lines
                .iter()
                .map(|l| &*l.name)
                .collect::<Vec<_>>()
                .join(" "),
            n(x.from),
            n(x.to),
            x.changes.iter().map(|c| n(*c)).collect::<Vec<_>>(),
            x.stops,
            x.seconds / 60.0,
            stats.distance_m / 1609.0,
        );
    }
    Ok(())
}
