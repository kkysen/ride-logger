//! Neighboring squares as one region.

use std::cmp::Reverse;
use std::collections::{BTreeMap, HashMap};

use crate::format::{Region, Shape, ShapeStop, Station, along};
use crate::geo::{E7, meters, project};
use crate::stations::{part_of, words};

/// How far apart two squares may put one station: each sees only its own data's stops there.
const SAME_M: f64 = 150.0;
/// The same, if one line stops at both.
const SAME_LINE_M: f64 = 500.0;
/// How far apart two squares' versions of the same track may be: each is within 2 m, or on the next track over.
const SAME_TRACK_M: f64 = 30.0;

/// Joins squares: a station or line in several becomes one, and shapes that go on in the next square become one.
/// Squares that don't touch are fine; their lines just stay apart.
pub fn join(regions: &[Region]) -> Region {
    let mut out = Region::default();
    let mut lines: HashMap<&str, usize> = HashMap::new();
    let mut shapes: Vec<Shape> = Vec::new();
    let mut stations = Stations::default();
    for region in regions {
        out.squares.extend(&region.squares);
        let line_at: Vec<usize> = region
            .lines
            .iter()
            .map(|line| {
                *lines.entry(&line.id).or_insert_with(|| {
                    out.lines.push(line.clone());
                    out.lines.len() - 1
                })
            })
            .collect();
        let station_at: Vec<usize> = region
            .stations
            .iter()
            .map(|station| {
                let station = Station {
                    lines: station.lines.iter().map(|&l| line_at[l]).collect(),
                    ..station.clone()
                };
                let at = station.at;
                let home = region.squares.iter().any(|s| s.contains(at));
                stations.place(station, home)
            })
            .collect();
        for shape in &region.shapes {
            shapes.push(Shape {
                line: line_at[shape.line],
                stops: shape
                    .stops
                    .iter()
                    .map(|s| ShapeStop {
                        station: station_at[s.station],
                        ..*s
                    })
                    .collect(),
                ..shape.clone()
            });
        }
        out.tracks.extend(region.tracks.iter().cloned());
    }
    out.squares.sort_unstable();
    out.squares.dedup();
    out.stations = stations.all;
    out.shapes = continued(shapes);
    out.list_lines();
    out
}

#[derive(Default)]
struct Stations {
    all: Vec<Station>,
    /// Whether each was in its own square, not only the next stop past the edge of another's.
    home: Vec<bool>,
}

impl Stations {
    /// The station's index, adding it if it's new.
    fn place(&mut self, new: Station, home: bool) -> usize {
        let name = words(&new.name);
        let same = self
            .all
            .iter()
            .enumerate()
            .filter_map(|(i, s)| {
                let d = meters(s.at, new.at);
                let shared = s.lines.iter().any(|l| new.lines.contains(l));
                if d >= if shared { SAME_LINE_M } else { SAME_M } {
                    return None;
                }
                let other = words(&s.name);
                // From far away, only the stop's own name is known, which can be shorter or longer than its station's.
                let part = || shared && !(home && self.home[i]) && part_of(&name, &other);
                (name == other || part()).then_some((name != other, d, i))
            })
            .min_by(|a, b| a.0.cmp(&b.0).then(a.1.total_cmp(&b.1)));
        let Some((_, _, i)) = same else {
            self.all.push(new);
            self.home.push(home);
            return self.all.len() - 1;
        };
        let known = &mut self.all[i];
        if home && !self.home[i] {
            known.name = new.name;
            known.at = new.at;
            self.home[i] = true;
        }
        known.lines.extend(new.lines);
        i
    }
}

/// The points from one stop to the next, and those before missing track.
#[derive(Clone)]
struct Leg {
    points: Vec<(f64, f64)>,
    gaps: Vec<usize>,
}

/// A shape as legs, which are easier to splice.
struct Piece {
    line: usize,
    stations: Vec<usize>,
    legs: Vec<Leg>,
    relations: Vec<i64>,
}

/// Joins each route's shapes where one's last stops are another's first,
/// then leaves out those that are only part of another, as within a square.
fn continued(shapes: Vec<Shape>) -> Vec<Shape> {
    let mut out: Vec<Shape> = Vec::new();
    let mut routes: BTreeMap<(usize, i64), Vec<usize>> = BTreeMap::new();
    for (i, shape) in shapes.iter().enumerate() {
        if shape.stops.len() < 2 {
            out.push(shape.clone());
            continue;
        }
        for &r in &shape.relations {
            routes.entry((shape.line, r)).or_default().push(i);
        }
    }
    let mut pieces: Vec<Piece> = Vec::new();
    for ((_, relation), parts) in routes {
        let mut open: Vec<Piece> = parts
            .into_iter()
            .map(|i| Piece::new(&shapes[i], relation))
            .collect();
        while let Some(mut piece) = open.pop() {
            while let Some((i, longer)) = open
                .iter()
                .enumerate()
                .find_map(|(i, other)| Some((i, piece.with(other)?)))
            {
                open.swap_remove(i);
                piece = longer;
            }
            pieces.push(piece);
        }
    }
    pieces.sort_by_key(|p| (Reverse(p.stations.len()), p.gaps(), p.relations[0]));
    let mut kept: Vec<Piece> = Vec::new();
    for piece in pieces {
        let covered = kept
            .iter_mut()
            .find(|k| k.line == piece.line && k.covers(&piece.stations));
        match covered {
            Some(k) => k.relations.extend(piece.relations),
            None => kept.push(piece),
        }
    }
    out.extend(kept.into_iter().map(Piece::shape));
    out.sort_by(|a, b| (a.line, &a.relations).cmp(&(b.line, &b.relations)));
    out
}

impl Leg {
    fn reversed(&self) -> Leg {
        let mut points = self.points.clone();
        points.reverse();
        let last = points.len() - 1;
        Leg {
            points,
            gaps: self.gaps.iter().rev().map(|g| last - 1 - g).collect(),
        }
    }

    /// Two squares' versions of a leg as one: each can be missing what's past its own data.
    fn or(&self, other: &Leg) -> Leg {
        let (best, other) = if self.gaps.len() <= other.gaps.len() {
            (self, other)
        } else {
            (other, self)
        };
        let mut out = Leg {
            points: Vec::new(),
            gaps: Vec::new(),
        };
        for (i, &p) in best.points.iter().enumerate() {
            out.points.push(p);
            if best.gaps.contains(&i) {
                out.fill(best.points[i + 1], other);
            }
        }
        out
    }

    /// Goes on from the last point toward `next` along what `other` has of the track between, with gaps for the rest.
    fn fill(&mut self, next: (f64, f64), other: &Leg) {
        let mut last = self.points[self.points.len() - 1];
        let mut joined = false;
        let mut start = 0;
        let ends = other.gaps.iter().map(|g| g + 1);
        for end in ends.chain([other.points.len()]) {
            let run = &other.points[start..end];
            start = end;
            // Where the run passes the two ends, if it does.
            let from = passes(run, last);
            let to = passes(run, next);
            if let (Some(from), Some(to)) = (from, to)
                && from == to
            {
                // One straight piece of track goes through both.
                joined = true;
                break;
            }
            let part = run
                .get(from.map_or(0, |k| k + 1)..to.map_or(run.len(), |k| k + 1))
                .unwrap_or(&[]);
            // Runs before the last point or after the next are what's there already.
            let (Some(&first), Some(&end)) = (part.first(), part.last()) else {
                continue;
            };
            let whole = meters(last, next);
            if run.len() < 2 || meters(first, next) > whole || meters(last, end) > whole {
                continue;
            }
            if from.is_none() {
                self.gaps.push(self.points.len() - 1);
            }
            self.points.extend(part);
            last = end;
            joined = to.is_some();
        }
        if !joined {
            self.gaps.push(self.points.len() - 1);
        }
    }
}

/// The segment of the track that goes through a point, by its first point's index.
fn passes(run: &[(f64, f64)], at: (f64, f64)) -> Option<usize> {
    let at = e7(at);
    run.windows(2)
        .enumerate()
        .map(|(k, w)| (project(at, e7(w[0]), e7(w[1])).1, k))
        .min_by(|a, b| a.0.total_cmp(&b.0))
        .filter(|&(d, _)| d < SAME_TRACK_M)
        .map(|(_, k)| k)
}

fn e7(p: (f64, f64)) -> E7 {
    ((p.0 * 1e7).round() as i32, (p.1 * 1e7).round() as i32)
}

impl Piece {
    fn new(shape: &Shape, relation: i64) -> Piece {
        Piece {
            line: shape.line,
            stations: shape.stops.iter().map(|s| s.station).collect(),
            legs: shape
                .stops
                .windows(2)
                .map(|w| Leg {
                    points: shape.points[w[0].point..=w[1].point].to_vec(),
                    gaps: shape
                        .gaps
                        .iter()
                        .filter(|&&g| (w[0].point..w[1].point).contains(&g))
                        .map(|g| g - w[0].point)
                        .collect(),
                })
                .collect(),
            relations: vec![relation],
        }
    }

    fn gaps(&self) -> usize {
        self.legs.iter().map(|l| l.gaps.len()).sum()
    }

    fn covers(&self, stations: &[usize]) -> bool {
        let mut windows = self.stations.windows(stations.len());
        windows.any(|w| w == stations || w.iter().rev().eq(stations))
    }

    fn reversed(&self) -> Piece {
        Piece {
            line: self.line,
            stations: self.stations.iter().rev().copied().collect(),
            legs: self.legs.iter().rev().map(Leg::reversed).collect(),
            relations: self.relations.clone(),
        }
    }

    /// The two as one, if they share at least the two stops on each side of the squares' edge.
    fn with(&self, other: &Piece) -> Option<Piece> {
        let back = other.reversed();
        [(self, other), (other, self), (self, &back), (&back, self)]
            .into_iter()
            .find_map(|(a, b)| a.then(b))
    }

    fn then(&self, next: &Piece) -> Option<Piece> {
        let most = self.stations.len().min(next.stations.len());
        let shared = (2..=most)
            .rev()
            .find(|&k| self.stations[self.stations.len() - k..] == next.stations[..k])?;
        let own = self.legs.len() + 1 - shared;
        let mut legs = self.legs[..own].to_vec();
        for (a, b) in self.legs[own..].iter().zip(&next.legs) {
            legs.push(a.or(b));
        }
        legs.extend_from_slice(&next.legs[shared - 1..]);
        let mut stations = self.stations.clone();
        stations.extend(&next.stations[shared..]);
        Some(Piece {
            line: self.line,
            stations,
            legs,
            relations: self.relations.clone(),
        })
    }

    fn shape(mut self) -> Shape {
        self.relations.sort_unstable();
        self.relations.dedup();
        let mut points = vec![self.legs[0].points[0]];
        let mut stops = vec![ShapeStop {
            station: self.stations[0],
            point: 0,
        }];
        let mut gaps = Vec::new();
        for (leg, &station) in self.legs.iter().zip(&self.stations[1..]) {
            // Both squares' legs end at the same stop position, so they meet there.
            let start = points.len() - 1;
            gaps.extend(leg.gaps.iter().map(|g| start + g));
            points.extend(&leg.points[1..]);
            stops.push(ShapeStop {
                station,
                point: points.len() - 1,
            });
        }
        Shape {
            line: self.line,
            along: along(&points),
            points,
            stops,
            gaps,
            relations: self.relations,
        }
    }
}
