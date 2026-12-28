//! The track as a graph, to find each route's way between its stops.
//!
//! Relations list their ways, but often out of order, with some missing, or with both directions' together.
//! So the order is not used: between two stops, a route takes the shortest way along its own track.

use std::cmp::Reverse;
use std::collections::{BinaryHeap, HashMap};

use crate::geo::{E7, between, meters_e7, project, reverses};
use crate::osm::OsmData;
use crate::tracks::is_track;

/// Added (m) to a path for reversing between stops, so it's done only when there's no other way.
const REVERSAL_M: f64 = 2000.0;

/// How much longer track the route doesn't list is taken to be, so the route's own is preferred.
const FOREIGN: f64 = 3.0;

/// Ways that end this near each other (m) are taken to meet.
const SMALL_GAP_M: f64 = 30.0;

/// How far (m) a stop position may be from the track its train is on: the width of a platform and two tracks.
const BESIDE_M: f64 = 30.0;

/// The longest gap (m) in track that's in the data that a straight line stands in for.
/// Past this, the two stops are likely on different branches, and not next to each other.
const BROKEN_M: f64 = 1000.0;

struct Edge {
    from: u32,
    to: u32,
    way: u32,
    meters: f32,
}

pub(crate) struct Graph {
    points: Vec<E7>,
    /// Node index of each OpenStreetMap node.
    index: HashMap<i64, u32>,
    /// By `from`.
    edges: Vec<Edge>,
    /// The first of each node's edges, and one past the last node's.
    first: Vec<u32>,
    /// Each way's nodes, by its index in the data; empty if it isn't track.
    ways: Vec<Vec<u32>>,
}

/// A place on the track: how to get on it, and the point itself.
#[derive(Clone, Debug)]
pub(crate) struct Place {
    pub at: E7,
    /// The node there, or the two on each side, with the distance (m) to each. Empty if it's not on the track.
    access: Vec<(u32, f64)>,
}

/// A path's points, and where any of its track is missing.
#[derive(Clone, Debug)]
pub(crate) struct Path {
    pub points: Vec<E7>,
    /// The points before missing track.
    pub gaps: Vec<usize>,
    pub meters: f64,
}

/// Which track a search may use.
#[derive(Clone, Copy)]
enum Allowed<'a> {
    Own(&'a [bool]),
    Any(&'a [bool]),
}

struct Search {
    /// Each edge's cost (mm), and the edge before.
    done: HashMap<u32, (u64, Option<u32>)>,
    end: Option<(u32, f64)>,
}

impl Graph {
    pub(crate) fn new(data: &OsmData) -> Graph {
        let mut points = Vec::new();
        let mut index = HashMap::new();
        let mut edges = Vec::new();
        let mut ways = Vec::with_capacity(data.ways.len());
        for (w, way) in data.ways.iter().enumerate() {
            let mut nodes: Vec<u32> = Vec::new();
            if is_track(&way.tags) {
                let mut last: Option<u32> = None;
                for &id in &way.nodes {
                    let next = data.node(id).map(|n| {
                        *index.entry(id).or_insert_with(|| {
                            points.push(n.at);
                            points.len() as u32 - 1
                        })
                    });
                    if let (Some(a), Some(b)) = (last, next)
                        && a != b
                    {
                        let meters = meters_e7(points[a as usize], points[b as usize]) as f32;
                        for (from, to) in [(a, b), (b, a)] {
                            edges.push(Edge {
                                from,
                                to,
                                way: w as u32,
                                meters,
                            });
                        }
                    }
                    nodes.extend(next);
                    last = next;
                }
            }
            ways.push(nodes);
        }
        edges.sort_by_key(|e| (e.from, e.to, e.way));
        let mut first = vec![0; points.len() + 1];
        for e in &edges {
            first[e.from as usize + 1] += 1;
        }
        for i in 1..first.len() {
            first[i] += first[i - 1];
        }
        Graph {
            points,
            index,
            edges,
            first,
            ways,
        }
    }

    pub(crate) fn is_track(&self, way: usize) -> bool {
        self.ways[way].len() > 1
    }

    fn out(&self, node: u32) -> std::ops::Range<u32> {
        self.first[node as usize]..self.first[node as usize + 1]
    }

    /// Where a stop is on the track: its own node, or the nearest point within `within` meters,
    /// of the route's track if there's any so near, else of any track. Off the track, if there's none.
    pub(crate) fn place(
        &self,
        node: Option<i64>,
        at: E7,
        own: &[bool],
        route: &[usize],
        within: f64,
    ) -> Place {
        let node = node.and_then(|id| self.index.get(&id)).copied();
        let on = |n: u32| Place {
            at,
            access: vec![(n, 0.0)],
        };
        let is_own = |e: u32| own[self.edges[e as usize].way as usize];
        if let Some(n) = node.filter(|&n| self.out(n).any(is_own)) {
            return on(n);
        }
        self.nearest(at, &mut route.iter().copied(), within)
            .or_else(|| node.map(on))
            .or_else(|| self.nearest(at, &mut (0..self.ways.len()), within))
            .unwrap_or(Place {
                at,
                access: Vec::new(),
            })
    }

    fn nearest(&self, at: E7, ways: &mut dyn Iterator<Item = usize>, within: f64) -> Option<Place> {
        let mut best: Option<(f64, u32, u32, f64)> = None;
        // A quick test first, in 1e-7 degrees of latitude (about 1.1 cm).
        let far = (within * 100.0) as i64;
        for w in ways {
            for pair in self.ways[w].windows(2) {
                let (a, b) = (self.points[pair[0] as usize], self.points[pair[1] as usize]);
                let (low, high) = (a.0.min(b.0), a.0.max(b.0));
                if i64::from(low) - far > at.0.into() || i64::from(high) + far < at.0.into() {
                    continue;
                }
                let (f, d) = project(at, a, b);
                if d <= within && best.is_none_or(|(best, ..)| d < best) {
                    best = Some((d, pair[0], pair[1], f));
                }
            }
        }
        let (_, a, b, f) = best?;
        let (pa, pb) = (self.points[a as usize], self.points[b as usize]);
        let at = between(pa, pb, f);
        Some(Place {
            at,
            access: vec![(a, meters_e7(at, pa)), (b, meters_e7(at, pb))],
        })
    }

    /// The place, with access to every track within [`BESIDE_M`] of it.
    fn beside(&self, place: &Place) -> Place {
        let mut access = place.access.clone();
        let far = (BESIDE_M * 100.0) as i64;
        let near = |v: i32, w: i32| (i64::from(v) - i64::from(w)).abs();
        for pair in self.ways.iter().flat_map(|nodes| nodes.windows(2)) {
            let (a, b) = (self.points[pair[0] as usize], self.points[pair[1] as usize]);
            // Neither end is so near in latitude, nor is the place between them.
            let at = place.at.0;
            if near(a.0, at) > far && near(b.0, at) > far && (a.0 > at) == (b.0 > at) {
                continue;
            }
            let (f, d) = project(place.at, a, b);
            if d <= BESIDE_M {
                let on = between(a, b, f);
                access.push((pair[0], d + meters_e7(on, a)));
                access.push((pair[1], d + meters_e7(on, b)));
            }
        }
        // The shortest way onto each node.
        access.sort_by(|a, b| a.0.cmp(&b.0).then(a.1.total_cmp(&b.1)));
        access.dedup_by_key(|x| x.0);
        Place {
            at: place.at,
            access,
        }
    }

    /// The way from `a` to `b`: along the route's own track; with other track where some of the route's is missing;
    /// or as far as the track goes, with a straight line between.
    /// None if the track between is in the data, but doesn't connect them.
    pub(crate) fn path(&self, a: &Place, b: &Place, own: &[bool], route: &[usize]) -> Option<Path> {
        // A stop past the data still leads to where the track comes in.
        let first = a.access.is_empty().then(|| self.enter(a, b.at, own, route));
        let last = b.access.is_empty().then(|| self.enter(b, a.at, own, route));
        let (first, last) = (first.flatten(), last.flatten());
        let path = self.within(first.as_ref().unwrap_or(a), last.as_ref().unwrap_or(b), own);
        if first.is_none() && last.is_none() {
            let broken = !a.access.is_empty()
                && !b.access.is_empty()
                && path
                    .gaps
                    .iter()
                    .any(|&g| meters_e7(path.points[g], path.points[g + 1]) > BROKEN_M);
            return (!broken).then_some(path);
        }
        let Path {
            mut points,
            mut gaps,
            ..
        } = path;
        if first.is_some() {
            points.insert(0, a.at);
            gaps.iter_mut().for_each(|g| *g += 1);
            gaps.insert(0, 0);
        }
        if last.is_some() {
            gaps.push(points.len() - 1);
            points.push(b.at);
        }
        Some(self.finish(points, gaps))
    }

    fn within(&self, a: &Place, b: &Place, own: &[bool]) -> Path {
        let straight = meters_e7(a.at, b.at);
        // Both between the same two nodes, or at the same place.
        let same: Vec<u32> = a.access.iter().map(|x| x.0).collect();
        if straight == 0.0
            || a.access.len() == 2 && same == b.access.iter().map(|x| x.0).collect::<Vec<_>>()
        {
            return self.finish(vec![a.at, b.at], Vec::new());
        }
        let limit = straight * 4.0 + 5000.0;
        let found = self.route(a, b, Allowed::Own(own), limit);
        let direct = straight * 1.3 + 300.0;
        if let Some(path) = &found
            && path.meters <= direct
        {
            return path.clone();
        }
        // The two stops can be on parallel tracks that only meet far away, so start and end on any track beside them.
        let (wide_a, wide_b) = (self.beside(a), self.beside(b));
        let wide = self.route(&wide_a, &wide_b, Allowed::Own(own), limit);
        let found = match (found, wide) {
            // Track that curves is no detour, and then the stops' own tracks are right.
            (Some(own), Some(wide)) if wide.meters > own.meters * 0.8 => Some(own),
            (own, wide) => wide.or(own),
        };
        let good = straight * 1.6 + 1000.0;
        if let Some(path) = &found
            && path.meters <= good
        {
            return path.clone();
        }
        let healed = self.route(&wide_a, &wide_b, Allowed::Any(own), good * FOREIGN);
        match (found, healed) {
            (Some(own), Some(any)) if any.meters < own.meters * 0.6 => any,
            (Some(own), _) => own,
            (None, Some(any)) if any.meters <= good => any,
            _ => self.around_gap(a, b, own, limit),
        }
    }

    fn route(&self, a: &Place, b: &Place, allowed: Allowed, limit: f64) -> Option<Path> {
        if a.access.is_empty() || b.access.is_empty() {
            return None;
        }
        // One of `a`'s own nodes may be `b`'s: a path of no edges.
        let direct = a.access.iter().find_map(|&(n, _)| {
            b.access
                .iter()
                .any(|&(m, _)| m == n)
                .then(|| self.finish(vec![a.at, self.points[n as usize], b.at], Vec::new()))
        });
        let search = self.search(a, Some(b), allowed, limit);
        let found = search.end.map(|(edge, _)| {
            let mut points = self.trace(a, &search, edge);
            points.push(b.at);
            self.finish(points, Vec::new())
        });
        [direct, found]
            .into_iter()
            .flatten()
            .min_by(|a, b| a.meters.total_cmp(&b.meters))
    }

    fn finish(&self, mut points: Vec<E7>, gaps: Vec<usize>) -> Path {
        // Only a path without gaps may lose repeats, since they'd shift the gaps' indices.
        if gaps.is_empty() {
            points.dedup();
        }
        let meters = points.windows(2).map(|w| meters_e7(w[0], w[1])).sum();
        Path {
            points,
            gaps,
            meters,
        }
    }

    /// From `a` to the end of the search at `edge`.
    fn trace(&self, a: &Place, search: &Search, edge: u32) -> Vec<E7> {
        let mut points = Vec::new();
        let mut at = Some(edge);
        while let Some(e) = at {
            let edge = &self.edges[e as usize];
            points.push(self.points[edge.to as usize]);
            at = search.done[&e].1;
            if at.is_none() {
                points.push(self.points[edge.from as usize]);
            }
        }
        points.push(a.at);
        points.reverse();
        points
    }

    /// Where the route's track in the data comes nearest a stop that's past the data, if that's nearer than `to` is.
    fn enter(&self, stop: &Place, to: E7, own: &[bool], route: &[usize]) -> Option<Place> {
        let (d, node) = route
            .iter()
            .flat_map(|&w| &self.ways[w])
            .filter(|&&n| {
                self.out(n)
                    .any(|e| own[self.edges[e as usize].way as usize])
            })
            .map(|&n| (meters_e7(stop.at, self.points[n as usize]), n))
            .min_by(|a, b| a.0.total_cmp(&b.0))?;
        (d < meters_e7(stop.at, to)).then(|| Place {
            at: self.points[node as usize],
            access: vec![(node, 0.0)],
        })
    }

    /// As far as the track goes from each end, with a straight line between.
    fn around_gap(&self, a: &Place, b: &Place, own: &[bool], limit: f64) -> Path {
        let toward = |from: &Place, to: E7| -> Vec<E7> {
            let search = self.search(from, None, Allowed::Own(own), limit);
            let nearest = search
                .done
                .keys()
                .map(|&e| {
                    let end = self.points[self.edges[e as usize].to as usize];
                    (meters_e7(end, to), e)
                })
                .min_by(|x, y| x.0.total_cmp(&y.0).then(x.1.cmp(&y.1)));
            match nearest {
                Some((d, e)) if d < meters_e7(from.at, to) => {
                    let mut points = self.trace(from, &search, e);
                    points.dedup();
                    points
                }
                _ => vec![from.at],
            }
        };
        let mut points = toward(a, b.at);
        let gap = points.len() - 1;
        let mut back = toward(b, points[gap]);
        back.reverse();
        points.extend(back);
        let small = meters_e7(points[gap], points[gap + 1]) < SMALL_GAP_M;
        self.finish(points, if small { Vec::new() } else { vec![gap] })
    }

    /// Dijkstra's over directed edges rather than nodes, so a path can't reverse at a switch for free.
    fn search(&self, a: &Place, b: Option<&Place>, allowed: Allowed, limit: f64) -> Search {
        let mm = |meters: f64| (meters * 1000.0) as u64;
        let weight = |e: &Edge| match allowed {
            Allowed::Own(own) => own[e.way as usize].then_some(f64::from(e.meters)),
            Allowed::Any(own) if own[e.way as usize] => Some(f64::from(e.meters)),
            Allowed::Any(_) => Some(f64::from(e.meters) * FOREIGN),
        };
        let mut search = Search {
            done: HashMap::new(),
            end: None,
        };
        // (cost, edge, the edge before)
        let mut heap: BinaryHeap<Reverse<(u64, u32, Option<u32>)>> = BinaryHeap::new();
        for &(node, meters) in &a.access {
            for e in self.out(node) {
                if let Some(w) = weight(&self.edges[e as usize]) {
                    heap.push(Reverse((mm(meters + w), e, None)));
                }
            }
        }
        let limit = mm(limit);
        let mut best = u64::MAX;
        while let Some(Reverse((cost, e, before))) = heap.pop() {
            if cost > limit || cost >= best {
                break;
            }
            if search.done.contains_key(&e) {
                continue;
            }
            search.done.insert(e, (cost, before));
            let edge = &self.edges[e as usize];
            if let Some(&(_, more)) =
                b.and_then(|b| b.access.iter().find(|&&(node, _)| node == edge.to))
                && cost + mm(more) < best
            {
                best = cost + mm(more);
                search.end = Some((e, more));
            }
            for next in self.out(edge.to) {
                let to = &self.edges[next as usize];
                let Some(w) = weight(to) else { continue };
                if to.to == edge.from || search.done.contains_key(&next) {
                    continue;
                }
                let at = |n: u32| self.points[n as usize];
                let turn = if reverses(at(edge.from), at(edge.to), at(to.to)) {
                    REVERSAL_M
                } else {
                    0.0
                };
                heap.push(Reverse((cost + mm(w + turn), next, Some(e))));
            }
        }
        search
    }

    /// The route's track from end to end when its stops aren't known: in each connected part, the longest shortest path.
    /// Branches and the far side of loops are left out.
    pub(crate) fn ends(&self, own: &[bool], route: &[usize]) -> Vec<Vec<E7>> {
        let mut seen: Vec<bool> = vec![false; self.points.len()];
        let mut paths = Vec::new();
        for &w in route {
            let Some(&start) = self.ways[w].first() else {
                continue;
            };
            if seen[start as usize] {
                continue;
            }
            let farthest = |node: u32| {
                let place = Place {
                    at: self.points[node as usize],
                    access: vec![(node, 0.0)],
                };
                let search = self.search(&place, None, Allowed::Own(own), f64::from(u32::MAX));
                let end = search
                    .done
                    .iter()
                    .map(|(&e, &(cost, _))| (cost, e))
                    .max_by_key(|&(cost, e)| (cost, Reverse(e)));
                (place, search, end)
            };
            seen[start as usize] = true;
            let (_, search, end) = farthest(start);
            for &e in search.done.keys() {
                seen[self.edges[e as usize].to as usize] = true;
            }
            let Some((_, e)) = end else { continue };
            let (place, search, end) = farthest(self.edges[e as usize].to);
            if let Some((_, e)) = end {
                let mut points = self.trace(&place, &search, e);
                points.dedup();
                paths.push(points);
            }
        }
        paths
    }
}
