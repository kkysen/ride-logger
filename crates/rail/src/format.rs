//! A square's file: its types, writing, and reading.
//!
//! `RIDERAIL`, the version (`u8`), the attribution and license (`u16` length, UTF-8), then one zstd frame of:
//! the square's south and west indices, then the lists of stations, lines, shapes, and track, each with its count first.
//! Integers are LEB128 varints, signed ones zigzagged first; text is its length, then UTF-8.
//! Points are 1e-6 degrees, latitude first, each as its difference from the one before, starting over at each list of points.

use anyhow::{Context, Result, bail, ensure};

use crate::geo::meters;
use crate::square::Square;

const MAGIC: &[u8; 8] = b"RIDERAIL";

/// Raised whenever the format changes: older files are rebuilt or downloaded again, not converted.
pub const VERSION: u8 = 1;

/// In every file's header, uncompressed, and to be shown wherever the data is.
pub const ATTRIBUTION: &str = "Contains information from OpenStreetMap, \u{a9} OpenStreetMap contributors, \
    made available here under the Open Database License (ODbL) 1.0: https://opendatacommons.org/licenses/odbl/1-0/. \
    See https://www.openstreetmap.org/copyright.";

/// The most a file may decompress to, many times the largest square's.
const MAX_BODY: usize = 64 << 20;

const LEVEL: i32 = 19;

#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, PartialOrd, Ord)]
pub enum Kind {
    Subway,
    LightRail,
    Tram,
    Train,
    Monorail,
    Funicular,
}

const KINDS: [Kind; 6] = [
    Kind::Subway,
    Kind::LightRail,
    Kind::Tram,
    Kind::Train,
    Kind::Monorail,
    Kind::Funicular,
];

impl Kind {
    pub fn name(self) -> &'static str {
        match self {
            Kind::Subway => "subway",
            Kind::LightRail => "light_rail",
            Kind::Tram => "tram",
            Kind::Train => "train",
            Kind::Monorail => "monorail",
            Kind::Funicular => "funicular",
        }
    }

    /// From a `railway` or `route` value.
    pub(crate) fn from_osm(value: &str) -> Option<Kind> {
        match value {
            "rail" | "narrow_gauge" => Some(Kind::Train),
            _ => KINDS.into_iter().find(|k| k.name() == value),
        }
    }
}

#[derive(Clone, Debug, PartialEq)]
pub struct Station {
    pub name: String,
    /// Degrees, latitude first: the middle of where its trains stop.
    pub at: (f64, f64),
    /// Indices into [`Region::lines`], in order.
    pub lines: Vec<usize>,
}

#[derive(Clone, Debug, PartialEq)]
pub struct Line {
    /// The same in every square: `subway/SEPTA/L`, or `relation/123` with nothing better.
    pub id: String,
    /// As riders know it: `L`, `T1`, `PATCO`, `Northeast Regional`.
    pub name: String,
    pub kind: Kind,
    pub color: Option<[u8; 3]>,
    pub operator: Option<String>,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct ShapeStop {
    /// Index into [`Region::stations`].
    pub station: usize,
    /// Index into [`Shape::points`].
    pub point: usize,
}

/// One line's track, along one order of stops, in one of its directions.
/// Another order of stops is another shape, but not the reverse, nor a part of a longer one.
#[derive(Clone, Debug, PartialEq)]
pub struct Shape {
    /// Index into [`Region::lines`].
    pub line: usize,
    /// Degrees, latitude first.
    pub points: Vec<(f64, f64)>,
    /// Meters along the shape at each point.
    pub along: Vec<f64>,
    /// In order along the shape. None if OpenStreetMap doesn't say where the line stops.
    pub stops: Vec<ShapeStop>,
    /// Points after which the track is missing: a straight line to the next point stands in for it.
    pub gaps: Vec<usize>,
    /// The OpenStreetMap route relations this stands for, to tell which shapes continue in the next square.
    pub relations: Vec<i64>,
}

/// Physical track, whether or not a line uses it.
#[derive(Clone, Debug, PartialEq)]
pub struct Track {
    pub kind: Kind,
    pub underground: bool,
    /// A yard, siding, spur, or crossover.
    pub service: bool,
    /// Speed limit, m/s.
    pub max_speed: Option<f64>,
    /// Degrees, latitude first. Tracks that meet share a point.
    pub points: Vec<(f64, f64)>,
}

/// One square's rail, or several squares' once [`crate::join`]ed.
#[derive(Clone, Debug, Default, PartialEq)]
pub struct Region {
    pub squares: Vec<Square>,
    pub stations: Vec<Station>,
    pub lines: Vec<Line>,
    pub shapes: Vec<Shape>,
    pub tracks: Vec<Track>,
}

/// Meters along the line at each point.
pub(crate) fn along(points: &[(f64, f64)]) -> Vec<f64> {
    let mut total = 0.0;
    let mut last = None;
    points
        .iter()
        .map(|&p| {
            total += last.map_or(0.0, |last| meters(last, p));
            last = Some(p);
            total
        })
        .collect()
}

impl Region {
    /// The file's bytes. Only a single square's region has a file.
    pub fn encode(&self) -> Result<Vec<u8>> {
        let mut out = MAGIC.to_vec();
        out.push(VERSION);
        out.extend((ATTRIBUTION.len() as u16).to_le_bytes());
        out.extend(ATTRIBUTION.as_bytes());
        out.extend(zstd::bulk::compress(&self.body()?, LEVEL)?);
        Ok(out)
    }

    /// The file's contents before compression.
    pub fn body(&self) -> Result<Vec<u8>> {
        let [square] = self.squares[..] else {
            bail!("{} squares in one file", self.squares.len());
        };
        let mut w = Writer(Vec::new());
        w.int(square.south.into());
        w.int(square.west.into());
        w.len(self.stations.len());
        for s in &self.stations {
            w.text(&s.name);
            w.points(&[s.at]);
            w.indices(&s.lines);
        }
        w.len(self.lines.len());
        for l in &self.lines {
            w.text(&l.id);
            w.text(&l.name);
            w.0.push(l.kind as u8);
            w.0.push(l.color.is_some().into());
            w.0.extend(l.color.iter().flatten());
            w.text(l.operator.as_deref().unwrap_or(""));
        }
        w.len(self.shapes.len());
        for s in &self.shapes {
            w.len(s.line);
            w.len(s.points.len());
            w.points(&s.points);
            w.len(s.stops.len());
            let mut last = 0;
            for stop in &s.stops {
                w.len(stop.station);
                w.int(stop.point as i64 - last);
                last = stop.point as i64;
            }
            w.indices(&s.gaps);
            w.len(s.relations.len());
            let mut last = 0;
            for &id in &s.relations {
                w.int(id.wrapping_sub(last));
                last = id;
            }
        }
        w.len(self.tracks.len());
        for t in &self.tracks {
            w.0.push(t.kind as u8 | u8::from(t.underground) << 3 | u8::from(t.service) << 4);
            // In cm/s, with 0 for none.
            w.len(t.max_speed.map_or(0, |v| (v * 100.0).round() as usize));
            w.len(t.points.len());
            w.points(&t.points);
        }
        Ok(w.0)
    }

    /// Reads a file. Damaged ones are errors, never panics, and take bounded memory.
    pub fn decode(file: &[u8]) -> Result<Region> {
        let rest = file.strip_prefix(MAGIC).context("not a rail file")?;
        let (&version, rest) = rest.split_first().context("cut short")?;
        ensure!(version == VERSION, "version {version}, not {VERSION}");
        let (len, rest) = rest.split_first_chunk::<2>().context("cut short")?;
        let frame = rest
            .get(usize::from(u16::from_le_bytes(*len))..)
            .context("cut short")?;
        Region::decode_body(&decompress(frame)?)
    }

    fn decode_body(body: &[u8]) -> Result<Region> {
        let mut r = Reader(body);
        let square = Square {
            south: r.int()?.try_into()?,
            west: r.int()?.try_into()?,
        };
        let mut region = Region {
            squares: vec![square],
            ..Region::default()
        };
        for _ in 0..r.len()? {
            region.stations.push(Station {
                name: r.text()?,
                at: r.points(1)?[0],
                lines: r.indices()?,
            });
        }
        for _ in 0..r.len()? {
            region.lines.push(Line {
                id: r.text()?,
                name: r.text()?,
                kind: kind(r.byte()?)?,
                color: match r.byte()? {
                    0 => None,
                    _ => Some([r.byte()?, r.byte()?, r.byte()?]),
                },
                operator: Some(r.text()?).filter(|o| !o.is_empty()),
            });
        }
        for _ in 0..r.len()? {
            let line = r.index()?;
            let n = r.len()?;
            let points = r.points(n)?;
            let mut last = 0;
            let stops = (0..r.len()?)
                .map(|_| {
                    let station = r.index()?;
                    last += i32::try_from(r.int()?)? as i64;
                    let point = usize::try_from(last)?;
                    Ok(ShapeStop { station, point })
                })
                .collect::<Result<Vec<_>>>()?;
            let gaps = r.indices()?;
            let mut last = 0_i64;
            let relations = (0..r.len()?)
                .map(|_| {
                    last = last.wrapping_add(r.int()?);
                    Ok(last)
                })
                .collect::<Result<Vec<_>>>()?;
            region.shapes.push(Shape {
                line,
                along: along(&points),
                points,
                stops,
                gaps,
                relations,
            });
        }
        for _ in 0..r.len()? {
            let bits = r.byte()?;
            let speed = r.index()?;
            let n = r.len()?;
            region.tracks.push(Track {
                kind: kind(bits & 7)?,
                underground: bits & 8 != 0,
                service: bits & 16 != 0,
                max_speed: (speed > 0).then_some(speed as f64 / 100.0),
                points: r.points(n)?,
            });
        }
        ensure!(r.0.is_empty(), "{} bytes left over", r.0.len());
        region.check()?;
        Ok(region)
    }

    /// Checks every index, so users of a decoded region can't go out of bounds.
    fn check(&self) -> Result<()> {
        let lines = self.lines.len();
        for s in &self.stations {
            ensure!(s.lines.iter().all(|&l| l < lines), "bad line index");
        }
        for s in &self.shapes {
            ensure!(s.line < lines, "bad line index");
            for stop in &s.stops {
                ensure!(stop.station < self.stations.len(), "bad station index");
                ensure!(stop.point < s.points.len(), "bad point index");
            }
            ensure!(
                s.stops.is_sorted_by_key(|stop| stop.point),
                "stops out of order"
            );
            ensure!(
                s.gaps.iter().all(|&g| g + 1 < s.points.len()),
                "bad gap index"
            );
        }
        Ok(())
    }
}

fn kind(byte: u8) -> Result<Kind> {
    KINDS.get(usize::from(byte)).copied().context("bad kind")
}

fn decompress(frame: &[u8]) -> Result<Vec<u8>> {
    use std::io::Read;
    let mut body = Vec::new();
    zstd::Decoder::new(frame)?
        .take(MAX_BODY as u64 + 1)
        .read_to_end(&mut body)?;
    ensure!(body.len() <= MAX_BODY, "too large");
    Ok(body)
}

struct Writer(Vec<u8>);

impl Writer {
    fn uint(&mut self, mut v: u64) {
        while v >= 0x80 {
            self.0.push(v as u8 | 0x80);
            v >>= 7;
        }
        self.0.push(v as u8);
    }

    fn int(&mut self, v: i64) {
        self.uint(((v << 1) ^ (v >> 63)) as u64);
    }

    fn len(&mut self, v: usize) {
        self.uint(v as u64);
    }

    fn text(&mut self, v: &str) {
        self.len(v.len());
        self.0.extend(v.as_bytes());
    }

    fn indices(&mut self, v: &[usize]) {
        self.len(v.len());
        for &i in v {
            self.len(i);
        }
    }

    fn points(&mut self, points: &[(f64, f64)]) {
        let mut last = (0, 0);
        for p in points {
            let p = ((p.0 * 1e6).round() as i64, (p.1 * 1e6).round() as i64);
            self.int(p.0 - last.0);
            self.int(p.1 - last.1);
            last = p;
        }
    }
}

struct Reader<'a>(&'a [u8]);

impl Reader<'_> {
    fn byte(&mut self) -> Result<u8> {
        let (&first, rest) = self.0.split_first().context("cut short")?;
        self.0 = rest;
        Ok(first)
    }

    fn uint(&mut self) -> Result<u64> {
        let mut v = 0;
        for shift in (0..64).step_by(7) {
            let byte = self.byte()?;
            v |= u64::from(byte & 0x7f) << shift;
            if byte < 0x80 {
                return Ok(v);
            }
        }
        bail!("bad integer")
    }

    fn int(&mut self) -> Result<i64> {
        let v = self.uint()?;
        Ok((v >> 1) as i64 ^ -((v & 1) as i64))
    }

    /// How many items follow. Each takes at least a byte, so a damaged count can't reserve much.
    fn len(&mut self) -> Result<usize> {
        let n = self.index()?;
        ensure!(n <= self.0.len(), "cut short");
        Ok(n)
    }

    fn index(&mut self) -> Result<usize> {
        Ok(u32::try_from(self.uint()?)? as usize)
    }

    fn indices(&mut self) -> Result<Vec<usize>> {
        (0..self.len()?).map(|_| self.index()).collect()
    }

    fn text(&mut self) -> Result<String> {
        let n = self.len()?;
        let (text, rest) = self.0.split_at(n);
        self.0 = rest;
        Ok(std::str::from_utf8(text)?.to_owned())
    }

    fn points(&mut self, n: usize) -> Result<Vec<(f64, f64)>> {
        let mut last = (0_i64, 0_i64);
        (0..n)
            .map(|_| {
                last = (
                    last.0.wrapping_add(self.int()?),
                    last.1.wrapping_add(self.int()?),
                );
                ensure!(
                    (-90_000_000..=90_000_000).contains(&last.0)
                        && (-180_000_000..=180_000_000).contains(&last.1),
                    "bad point"
                );
                Ok((last.0 as f64 / 1e6, last.1 as f64 / 1e6))
            })
            .collect()
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn region() -> Region {
        let points = vec![(39.95, -75.2), (39.951, -75.19), (39.952, -75.18)];
        Region {
            squares: vec![Square {
                south: 79,
                west: -151,
            }],
            stations: vec![
                Station {
                    name: "30th Street".into(),
                    at: points[0],
                    lines: vec![0],
                },
                Station {
                    name: "\u{6771}\u{4eac}".into(),
                    at: points[2],
                    lines: vec![0],
                },
            ],
            lines: vec![Line {
                id: "subway/SEPTA/L".into(),
                name: "L".into(),
                kind: Kind::Subway,
                color: Some([0, 151, 214]),
                operator: None,
            }],
            shapes: vec![Shape {
                line: 0,
                along: along(&points),
                points: points.clone(),
                stops: vec![
                    ShapeStop {
                        station: 0,
                        point: 0,
                    },
                    ShapeStop {
                        station: 1,
                        point: 2,
                    },
                ],
                gaps: vec![1],
                relations: vec![951_958, 12],
            }],
            tracks: vec![Track {
                kind: Kind::Funicular,
                underground: true,
                service: false,
                max_speed: Some(24.59),
                points,
            }],
        }
    }

    #[test]
    fn round_trip() {
        let file = region().encode().unwrap();
        assert_eq!(Region::decode(&file).unwrap(), region());
        let header = String::from_utf8_lossy(&file[..300]).into_owned();
        assert!(header.contains(ATTRIBUTION));
    }

    #[test]
    fn damage_never_panics() {
        let file = region().encode().unwrap();
        for n in 0..file.len() {
            assert!(Region::decode(&file[..n]).is_err(), "{n}");
        }
        let body = region().body().unwrap();
        for i in 0..body.len() {
            for bit in 0..8 {
                let mut bad = body.clone();
                bad[i] ^= 1 << bit;
                let _ = Region::decode_body(&bad);
            }
            for v in [0x7f, 0x80, 0xff] {
                let mut bad = body.clone();
                bad[i] = v;
                let _ = Region::decode_body(&bad);
            }
        }
    }
}
