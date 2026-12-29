//! What the rider rode, in a line or two: the lines in order, the first and last stations, and the changes between.
//! What isn't known is left out, never guessed.

use crate::fusion::{Doing, Line, Segment, StopRecord};
use crate::stations::{Station, same_complex};
use crate::stats::Stats;

#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
pub enum Kind {
    Subway,
    /// Not the subway, with stations stopped at.
    Train,
    /// A car, a bus, or a train with no station found.
    Vehicle,
    Walk,
    /// Hardly any movement at all: nothing to say.
    #[default]
    Unknown,
}

#[derive(Clone, Debug, Default, PartialEq)]
pub struct Summary {
    pub kind: Kind,
    /// Those known, in order; the same one twice only after a change to it.
    pub lines: Vec<Line>,
    pub from: Option<&'static Station>,
    pub to: Option<&'static Station>,
    /// Where the rider changed trains, `None` where the station isn't known.
    pub changes: Vec<Option<&'static Station>>,
    /// The stations stopped at after boarding, the last included.
    pub stops: u32,
    /// From boarding (or the ride's start, if that isn't known) to the last station; all of a ride with no trains.
    pub seconds: f64,
}

/// One train: from boarding to getting off.
#[derive(Clone, Debug, Default)]
struct Leg {
    from: Option<&'static Station>,
    to: Option<&'static Station>,
    from_ns: i64,
    to_ns: i64,
    stops: u32,
    /// Of `stops`, how many were in the subway.
    subway_stops: u32,
}

/// How long (ns) after the radio last named a station a train found leaving can be leaving it.
const NAMED_LATELY_NS: i64 = 60_000_000_000;
/// The speeds of a phone lying still add up to some distance (m); less than this is no ride.
const MIN_DISTANCE_M: f64 = 100.0;

/// A stretch of the radio naming a station: its first and last time, and which.
type Named = (i64, i64, &'static Station);

/// `start_ns` is the ride's start, `named` each station the radio named, and `departures` the trains' start surges:
/// the ride's first train can leave before any stop is found.
pub fn summary(
    start_ns: i64,
    stops: &[StopRecord],
    timeline: &[Segment],
    stats: &Stats,
    named: &[Named],
    departures: &[i64],
) -> Summary {
    let (boarded_ns, boarded_at) =
        boarded(stops, timeline, named, departures).unwrap_or((start_ns, None));
    let legs = legs(stops, boarded_ns, boarded_at);
    let kind = match train_kind(&legs, timeline) {
        Some(kind) => kind,
        None => {
            return Summary {
                kind: if stats.distance_m < MIN_DISTANCE_M {
                    Kind::Unknown
                } else if stats.moving_mps.is_some() && stats.moving_s >= stats.foot_s {
                    Kind::Vehicle
                } else {
                    Kind::Walk
                },
                seconds: stats.seconds,
                ..Summary::default()
            };
        }
    };
    let (first, last) = (&legs[0], &legs[legs.len() - 1]);
    Summary {
        kind,
        lines: legs
            .iter()
            .filter_map(|leg| line(timeline, leg).cloned())
            .collect(),
        from: first.from,
        to: last.to,
        changes: legs[..legs.len() - 1].iter().map(|leg| leg.to).collect(),
        stops: legs.iter().map(|leg| leg.stops).sum(),
        seconds: (last.to_ns - first.from_ns) as f64 * 1e-9,
    }
}

/// Whether the legs were on trains, and which: a car's or a bus's stops at red lights can look like a train's.
fn train_kind(legs: &[Leg], timeline: &[Segment]) -> Option<Kind> {
    let (first, last) = (legs.first()?, legs.last()?);
    let stations = legs.iter().any(|leg| leg.to.is_some());
    let stops: u32 = legs.iter().map(|leg| leg.stops).sum();
    let subway_stops: u32 = legs.iter().map(|leg| leg.subway_stops).sum();
    let subway_ns: i64 = timeline
        .iter()
        .filter(|s| matches!(s.doing, Doing::Subway { .. }))
        .map(|s| overlap(s, first.from_ns, last.to_ns))
        .sum();
    if 2 * subway_ns >= last.to_ns - first.from_ns || (stations && 2 * subway_stops > stops) {
        Some(Kind::Subway)
    } else {
        stations.then_some(Kind::Train)
    }
}

/// How long (ns) a segment lasted between two times.
fn overlap(s: &Segment, from_ns: i64, to_ns: i64) -> i64 {
    (s.end_ns.min(to_ns) - s.start_ns.max(from_ns)).max(0)
}

/// Whether a stop says anything of a train the rider rode or waited for.
fn counts(r: &StopRecord) -> bool {
    // The rider can't get off between stations, so where they did was one.
    (!r.between_stations || r.rider_left())
        // One without a station out of the subway is a red light, or a wait on the way.
        && (r.on_platform || r.in_subway || r.station.is_some())
}

/// When the rider boarded the ride's first train, and where, if the radio named it.
fn boarded(
    stops: &[StopRecord],
    timeline: &[Segment],
    named: &[Named],
    departures: &[i64],
) -> Option<(i64, Option<&'static Station>)> {
    let at = |t: i64| {
        named
            .iter()
            .rev()
            .find(|(first, last, _)| *first <= t && t - last <= NAMED_LATELY_NS)
            .map(|&(_, _, station)| station)
    };
    let until = stops.first().map_or(i64::MAX, |r| r.stopped_ns);
    if let Some(&left) = departures.first().filter(|&&d| d < until) {
        return Some((left, at(left)));
    }
    let first = stops.iter().find(|r| counts(r))?;
    // The only station named since the start: the ride began there, whether or not this stop is a real one.
    if let Some(station) = first.station
        && !named.is_empty()
        && named
            .iter()
            .take_while(|(from, _, _)| *from <= first.stopped_ns)
            .all(|(_, _, s)| same_complex(s, station))
        && named[0].0 <= first.stopped_ns
    {
        return Some((first.departed_ns.unwrap_or(first.stopped_ns), Some(station)));
    }
    // The first train's departure wasn't felt: the rider was on it from the end of their last walk.
    timeline
        .iter()
        .filter(|s| !matches!(s.doing, Doing::Subway { .. }) && s.end_ns <= first.stopped_ns)
        .map(|s| s.end_ns)
        .max()
        .map(|t| (t, at(t)))
}

fn legs(stops: &[StopRecord], boarded_ns: i64, boarded_at: Option<&'static Station>) -> Vec<Leg> {
    let mut legs: Vec<Leg> = Vec::new();
    let mut leg = Leg {
        from: boarded_at,
        from_ns: boarded_ns,
        ..Leg::default()
    };
    for r in stops.iter().filter(|r| counts(r)) {
        // The same station listed again isn't another stop.
        let again =
            matches!((leg.to.or(leg.from), r.station), (Some(a), Some(b)) if same_complex(a, b));
        if r.on_platform {
            // On a platform with no getting off found: they got off here, before this train came.
            if leg.stops > 0 && r.in_subway && r.station.is_some() {
                leg.stops += u32::from(!again);
                leg.subway_stops += u32::from(!again);
                leg.to = r.station;
                leg.to_ns = r.stopped_ns;
                legs.push(std::mem::take(&mut leg));
            }
            // That's where they board, if this train or a later one is theirs.
            if leg.stops == 0 {
                leg.from = r.station.or(leg.from);
                leg.from_ns = r.boarded_ns.or(r.departed_ns).unwrap_or(r.stopped_ns);
            }
            continue;
        }
        leg.stops += u32::from(!again);
        leg.subway_stops += u32::from(!again && r.in_subway);
        leg.to = r.station;
        leg.to_ns = r.stopped_ns;
        if r.rider_left() || r.train_change {
            let next = Leg {
                from: r.station,
                from_ns: r.alighted_ns.unwrap_or(r.stopped_ns),
                ..Leg::default()
            };
            let done = std::mem::replace(&mut leg, next);
            // Off again where they got on: they never left it.
            if done.stops > 0 {
                legs.push(done);
            }
        }
    }
    if leg.stops > 0 {
        legs.push(leg);
    }
    legs
}

/// The line the timeline has for most of a leg.
fn line<'a>(timeline: &'a [Segment], leg: &Leg) -> Option<&'a Line> {
    timeline
        .iter()
        .filter_map(|s| match &s.doing {
            Doing::Subway { line: Some(line) } => Some((overlap(s, leg.from_ns, leg.to_ns), line)),
            _ => None,
        })
        .filter(|(ns, _)| *ns > 0)
        .max_by_key(|(ns, _)| *ns)
        .map(|(_, line)| line)
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::stations::nearest;

    const S: i64 = 1_000_000_000;

    fn at(name: &str) -> &'static Station {
        // Those of the 1, 2, and 3: other lines have stations of the same names.
        let (lat, lon) = match name {
            "103 St" => (40.7994, -73.9684),
            "96 St" => (40.7939, -73.9723),
            "72 St" => (40.7785, -73.9820),
            "Chambers St" => (40.7155, -74.0093),
            _ => panic!("no {name}"),
        };
        let station = nearest(lat, lon).unwrap().0;
        assert_eq!(station.name, name);
        station
    }

    fn stop(at_s: i64, station: Option<&str>) -> StopRecord {
        StopRecord {
            stopped_ns: at_s * S,
            score: 1.0,
            in_subway: true,
            station: station.map(at),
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

    fn off(at_s: i64, station: Option<&str>) -> StopRecord {
        StopRecord {
            alighted_ns: Some((at_s + 5) * S),
            ..stop(at_s, station)
        }
    }

    fn platform(at_s: i64, station: &str) -> StopRecord {
        StopRecord {
            on_platform: true,
            departed_ns: Some((at_s + 30) * S),
            ..stop(at_s, Some(station))
        }
    }

    fn on(from_s: i64, to_s: i64, name: Option<&str>) -> Segment {
        Segment {
            start_ns: from_s * S,
            end_ns: to_s * S,
            doing: Doing::Subway {
                line: name.map(|n| Line {
                    name: n.into(),
                    color: None,
                }),
            },
        }
    }

    fn walk(from_s: i64, to_s: i64) -> Segment {
        Segment {
            start_ns: from_s * S,
            end_ns: to_s * S,
            doing: Doing::Walking,
        }
    }

    fn named(from_s: i64, to_s: i64, name: &str) -> Named {
        (from_s * S, to_s * S, at(name))
    }

    fn names(lines: &[Line]) -> Vec<&str> {
        lines.iter().map(|l| &*l.name).collect()
    }

    #[test]
    fn a_change_of_trains() {
        let stops = [
            platform(60, "103 St"),
            off(200, Some("96 St")),
            platform(260, "96 St"),
            stop(400, Some("72 St")),
            // The train held before the station, and the same one listed again.
            StopRecord {
                between_stations: true,
                ..stop(700, Some("Chambers St"))
            },
            stop(800, Some("Chambers St")),
            off(900, Some("Chambers St")),
        ];
        let timeline = [on(90, 200, Some("1")), on(290, 900, Some("2"))];
        let s = summary(0, &stops, &timeline, &Stats::default(), &[], &[]);
        assert_eq!(s.kind, Kind::Subway);
        assert_eq!(names(&s.lines), ["1", "2"]);
        assert_eq!(s.from, Some(at("103 St")));
        assert_eq!(s.to, Some(at("Chambers St")));
        assert_eq!(s.changes, [Some(at("96 St"))]);
        assert_eq!(s.stops, 3);
        assert_eq!(s.seconds, 810.0);
    }

    /// Across the platform, with too few steps to see.
    #[test]
    fn a_change_found_from_the_cars() {
        let stops = [
            platform(60, "103 St"),
            StopRecord {
                train_change: true,
                ..stop(200, Some("96 St"))
            },
            off(400, Some("72 St")),
        ];
        let s = summary(0, &stops, &[], &Stats::default(), &[], &[]);
        assert_eq!(s.changes, [Some(at("96 St"))]);
        assert_eq!(s.stops, 2);
        assert!(s.lines.is_empty());
    }

    /// Getting off wasn't found, but the rider was then on the platform.
    #[test]
    fn a_change_found_from_the_platform() {
        let stops = [
            platform(60, "72 St"),
            platform(200, "96 St"),
            off(400, Some("103 St")),
        ];
        let s = summary(0, &stops, &[], &Stats::default(), &[], &[]);
        // Nothing says a train was ridden between the two platforms.
        assert_eq!((s.from, s.stops), (Some(at("96 St")), 1));
        let stops = [
            platform(60, "Chambers St"),
            stop(150, Some("72 St")),
            platform(200, "96 St"),
            off(400, Some("103 St")),
        ];
        let s = summary(0, &stops, &[], &Stats::default(), &[], &[]);
        assert_eq!(s.changes, [Some(at("96 St"))]);
        assert_eq!(s.stops, 3);
    }

    #[test]
    fn a_change_at_an_unknown_station() {
        let stops = [
            platform(60, "103 St"),
            off(200, None),
            off(400, Some("72 St")),
        ];
        let s = summary(0, &stops, &[], &Stats::default(), &[], &[]);
        assert_eq!(s.changes, [None]);
    }

    #[test]
    fn where_the_first_train_was_boarded() {
        let from = |start: &[Named], timeline: &[Segment], departures: &[i64], first: &str| {
            let stops = [stop(300, Some(first)), off(500, Some("72 St"))];
            let s = summary(0, &stops, timeline, &Stats::default(), start, departures);
            (s.from, s.stops, s.seconds.round())
        };
        let radio = [named(0, 170, "103 St"), named(280, 400, "96 St")];
        let home = Some(at("103 St"));
        // Felt leaving.
        assert_eq!(from(&radio, &[], &[200 * S], "96 St"), (home, 2, 300.0));
        // Not felt: from the last steps.
        assert_eq!(
            from(&radio, &[walk(20, 160)], &[], "96 St"),
            (home, 2, 340.0)
        );
        // Recording began aboard: which station it was boarded at isn't known.
        assert_eq!(
            from(&radio, &[on(0, 500, None)], &[], "96 St"),
            (None, 2, 500.0)
        );
        // The first stop is where the ride began, not one ridden to.
        let still = [named(0, 320, "103 St")];
        assert_eq!(from(&still, &[], &[], "103 St"), (home, 1, 200.0));
    }

    /// A rider can't get off between stations.
    #[test]
    fn off_at_what_looked_like_a_hold() {
        let last = StopRecord {
            between_stations: true,
            ..off(400, Some("Chambers St"))
        };
        let stops = [platform(60, "103 St"), stop(200, Some("96 St")), last];
        let s = summary(0, &stops, &[], &Stats::default(), &[], &[]);
        assert_eq!((s.to, s.stops), (Some(at("Chambers St")), 2));
    }

    #[test]
    fn rides_that_arent_trains() {
        let kind = |distance_m, moving_s, foot_s| {
            let stats = Stats {
                distance_m,
                moving_s,
                foot_s,
                moving_mps: Some(8.0),
                seconds: 600.0,
                ..Stats::default()
            };
            // A bus passing the subway: one stop looks like its, but hardly any of the ride does.
            let s = summary(
                0,
                &[stop(590, None)],
                &[on(585, 600, None)],
                &stats,
                &[],
                &[],
            );
            assert_eq!((s.seconds, s.stops), (600.0, 0));
            s.kind
        };
        assert_eq!(kind(5000.0, 500.0, 60.0), Kind::Vehicle);
        assert_eq!(kind(500.0, 60.0, 400.0), Kind::Walk);
        assert_eq!(kind(20.0, 10.0, 0.0), Kind::Unknown);
    }

    #[test]
    fn a_train_that_isnt_the_subway() {
        let out = |station| StopRecord {
            in_subway: false,
            ..stop(300, Some(station))
        };
        let s = summary(0, &[out("72 St")], &[], &Stats::default(), &[], &[]);
        assert_eq!(s.kind, Kind::Train);
        // The subway above ground, by the rest of the ride.
        let subway = [on(0, 250, None)];
        let s = summary(0, &[out("72 St")], &subway, &Stats::default(), &[], &[]);
        assert_eq!(s.kind, Kind::Subway);
    }
}
