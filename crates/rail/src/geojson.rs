//! A square as GeoJSON, for drawing on a map.

use std::collections::BTreeSet;

use serde_json::{Value, json};

use crate::format::{Kind, Region};

/// Tracks drawn as one feature: enough to share their properties, and near each other.
const BATCH: usize = 32;

fn position(at: (f64, f64)) -> [f64; 2] {
    [at.1, at.0]
}

fn collection(features: Vec<Value>) -> String {
    json!({"type": "FeatureCollection", "features": features}).to_string()
}

/// All physical track, each with its `kind` (`rail` for a railroad's), and whether it's in a `tunnel` or for `service`:
/// as `scripts/build-railways.py` writes it.
pub fn tracks_geojson(region: &Region) -> String {
    let key = |i: &usize| {
        let t = &region.tracks[*i];
        (t.kind, t.underground, t.service)
    };
    let mut order: Vec<usize> = (0..region.tracks.len()).collect();
    order.sort_by_key(key);
    let features = order
        .chunk_by(|a, b| key(a) == key(b))
        .flat_map(|same| same.chunks(BATCH))
        .map(|batch| {
            let (kind, tunnel, service) = key(&batch[0]);
            let kind = if kind == Kind::Train {
                "rail"
            } else {
                kind.name()
            };
            let lines: Vec<Vec<[f64; 2]>> = batch
                .iter()
                .map(|&i| {
                    region.tracks[i]
                        .points
                        .iter()
                        .copied()
                        .map(position)
                        .collect()
                })
                .collect();
            json!({
                "type": "Feature",
                "properties": {"kind": kind, "tunnel": tunnel, "service": service},
                "geometry": {"type": "MultiLineString", "coordinates": lines},
            })
        })
        .collect();
    collection(features)
}

/// Subways', light rail's, and trams' lines in their `color`s, where they have one, and every station
/// with its `name` and lines (`routes`). A railroad's lines aren't drawn over its tracks.
/// Lines sharing track lie over each other: `slot`, how many widths to the side one is drawn, is 0.
pub fn lines_geojson(region: &Region) -> String {
    let lines = region.shapes.iter().filter_map(|s| {
        let line = &region.lines[s.line];
        let [r, g, b] = line.color.filter(|_| line.kind != Kind::Train)?;
        let points: Vec<[f64; 2]> = s.points.iter().copied().map(position).collect();
        Some(json!({
            "type": "Feature",
            "properties": {"color": format!("#{r:02x}{g:02x}{b:02x}"), "slot": 0},
            "geometry": {"type": "LineString", "coordinates": points},
        }))
    });
    let stations = region.stations.iter().map(|s| {
        let names: BTreeSet<&str> = s
            .lines
            .iter()
            .map(|&l| region.lines[l].name.as_str())
            .collect();
        let routes = names.into_iter().collect::<Vec<_>>().join(" ");
        json!({
            "type": "Feature",
            "properties": {"name": s.name, "routes": routes},
            "geometry": {"type": "Point", "coordinates": position(s.at)},
        })
    });
    collection(lines.chain(stations).collect())
}
