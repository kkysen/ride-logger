//! The fixed squares the world is cut into, one file each.

use crate::geo::{E7, degrees};

/// Squares per degree of latitude and of longitude.
/// Measured from Philadelphia to New York, with squares of 1, 1/2, and 1/4 degree:
/// the largest files were 160, 149, and 72 KB, and all together 596, 525, and 558 KB,
/// but the largest Overpass answers 21, 19, and 16 MB, and all together 81, 98, and 174 MB,
/// since most of an answer is the routes' track around the square.
/// So smaller squares hardly make a fetch smaller, and need more of them.
const PER_DEGREE: i32 = 2;

/// The side of a square, in degrees of both latitude and longitude.
pub const SQUARE_DEG: f64 = 1.0 / PER_DEGREE as f64;

/// How far past the square (degrees) routes' track is followed to the next stop.
/// About 55 km: past nearly every next stop but a long-distance train's.
const PAD_DEG: f64 = 0.5;

/// One square: `south` and `west` edges in units of [`SQUARE_DEG`].
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, PartialOrd, Ord)]
pub struct Square {
    pub(crate) south: i16,
    pub(crate) west: i16,
}

/// Degrees; a point on the south or west edge is inside.
#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Bounds {
    pub south: f64,
    pub west: f64,
    pub north: f64,
    pub east: f64,
}

/// The square a location is in; none if it isn't a location on Earth (including NaN).
pub fn square_of(lat: f64, lon: f64) -> Option<Square> {
    if !(-90.0..=90.0).contains(&lat) || !(-180.0..=180.0).contains(&lon) {
        return None;
    }
    let index = |v: f64| (v * f64::from(PER_DEGREE)).floor() as i16;
    let top = (90 * PER_DEGREE - 1) as i16;
    let east = (180 * PER_DEGREE) as i16;
    let west = index(lon);
    Some(Square {
        south: index(lat).min(top),
        west: if west >= east { -east } else { west },
    })
}

impl Square {
    pub fn bounds(self) -> Bounds {
        let deg = |i: i16| f64::from(i) * SQUARE_DEG;
        Bounds {
            south: deg(self.south),
            west: deg(self.west),
            north: deg(self.south + 1),
            east: deg(self.west + 1),
        }
    }

    /// Whether a location in degrees, latitude first, is in it.
    pub fn contains(self, at: (f64, f64)) -> bool {
        square_of(at.0, at.1) == Some(self)
    }

    /// A stable file name from the southwest corner, in hundredths of a degree: `rail-n4050w07400.bin`.
    pub fn file_name(self) -> String {
        let b = self.bounds();
        let part = |v: f64, plus: char, minus: char, width: usize| {
            let sign = if v < 0.0 { minus } else { plus };
            format!("{sign}{:0width$}", (v.abs() * 100.0).round() as i64)
        };
        format!(
            "rail-{}{}.bin",
            part(b.south, 'n', 's', 4),
            part(b.west, 'e', 'w', 5)
        )
    }

    /// Every square touching the bounds, south to north, then west to east.
    pub fn covering(bounds: Bounds) -> Vec<Square> {
        let (Some(a), Some(b)) = (
            square_of(bounds.south, bounds.west),
            square_of(bounds.north, bounds.east),
        ) else {
            return Vec::new();
        };
        (a.south..=b.south)
            .flat_map(|south| (a.west..=b.west).map(move |west| Square { south, west }))
            .collect()
    }
}

impl Bounds {
    /// With the margin that routes' track is kept in, cut at the poles and the 180th meridian.
    pub(crate) fn padded(self) -> Bounds {
        Bounds {
            south: (self.south - PAD_DEG).max(-90.0),
            west: (self.west - PAD_DEG).max(-180.0),
            north: (self.north + PAD_DEG).min(90.0),
            east: (self.east + PAD_DEG).min(180.0),
        }
    }

    pub(crate) fn contains(self, p: E7) -> bool {
        let (lat, lon) = degrees(p);
        lat >= self.south && lat < self.north && lon >= self.west && lon < self.east
    }

    /// Whether any of the segment from `a` to `b` is inside (clipping it to each edge in turn).
    pub(crate) fn crosses(self, a: E7, b: E7) -> bool {
        if self.contains(a) || self.contains(b) {
            return true;
        }
        let (a, b) = (degrees(a), degrees(b));
        let (dlat, dlon) = (b.0 - a.0, b.1 - a.1);
        let (mut from, mut to) = (0.0_f64, 1.0_f64);
        for (d, room) in [
            (-dlat, a.0 - self.south),
            (dlat, self.north - a.0),
            (-dlon, a.1 - self.west),
            (dlon, self.east - a.1),
        ] {
            if d == 0.0 {
                if room < 0.0 {
                    return false;
                }
            } else if d < 0.0 {
                from = from.max(room / d);
            } else {
                to = to.min(room / d);
            }
        }
        from < to
    }
}

impl Bounds {
    /// Whether the box around two points, grown by a quarter of its longer side, touches this one.
    pub(crate) fn near(self, a: E7, b: E7) -> bool {
        let (a, b) = (degrees(a), degrees(b));
        let grow = (a.0 - b.0).abs().max((a.1 - b.1).abs()) / 4.0;
        a.0.min(b.0) - grow < self.north
            && a.0.max(b.0) + grow > self.south
            && a.1.min(b.1) - grow < self.east
            && a.1.max(b.1) + grow > self.west
    }
}
