//! Distances and simplification on short spans of the globe.

/// OpenStreetMap's own precision: latitude and longitude in 1e-7 degrees.
pub(crate) type E7 = (i32, i32);

/// How far simplified track may be from the track (m): 2 m, less what rounding to 1e-6 degrees adds.
const SIMPLIFY_M: f64 = 1.9;

/// Distance (m) between two points in degrees, latitude first.
/// The same as `ride_fusion::stations::meters`, except across the 180th meridian.
pub fn meters(a: (f64, f64), b: (f64, f64)) -> f64 {
    let (dn, de) = offset(a, b);
    dn.hypot(de)
}

/// `b` relative to `a`, in meters north and east.
fn offset(a: (f64, f64), b: (f64, f64)) -> (f64, f64) {
    let mut dlon = b.1 - a.1;
    if dlon.abs() > 180.0 {
        dlon -= 360.0_f64.copysign(dlon);
    }
    (
        (b.0 - a.0).to_radians() * 6_371_000.0,
        dlon.to_radians() * 6_371_000.0 * a.0.to_radians().cos(),
    )
}

pub(crate) fn degrees(p: E7) -> (f64, f64) {
    (f64::from(p.0) / 1e7, f64::from(p.1) / 1e7)
}

/// Rounded to the file's precision, 1e-6 degrees (at most 8 cm off).
pub(crate) fn rounded(p: E7) -> (f64, f64) {
    let round = |v: i32| (f64::from(v) / 10.0).round() / 1e6;
    (round(p.0), round(p.1))
}

pub(crate) fn meters_e7(a: E7, b: E7) -> f64 {
    meters(degrees(a), degrees(b))
}

/// The nearest point to `p` on the segment from `a` to `b`: how far along (0 to 1), and its distance (m).
pub(crate) fn project(p: E7, a: E7, b: E7) -> (f64, f64) {
    let (p, a, b) = (degrees(p), degrees(a), degrees(b));
    let (bn, be) = offset(a, b);
    let (pn, pe) = offset(a, p);
    let len2 = bn * bn + be * be;
    let f = if len2 > 0.0 {
        ((pn * bn + pe * be) / len2).clamp(0.0, 1.0)
    } else {
        0.0
    };
    (f, (pn - bn * f).hypot(pe - be * f))
}

pub(crate) fn between(a: E7, b: E7, f: f64) -> E7 {
    let mix = |a: i32, b: i32| (f64::from(a) + (f64::from(b) - f64::from(a)) * f).round() as i32;
    (mix(a.0, b.0), mix(a.1, b.1))
}

/// Whether the track turns back on itself at `b` (by more than 100 degrees), which a train can't do without stopping.
pub(crate) fn reverses(a: E7, b: E7, c: E7) -> bool {
    let (b, a, c) = (degrees(b), degrees(a), degrees(c));
    let (an, ae) = offset(a, b);
    let (cn, ce) = offset(b, c);
    let dot = an * cn + ae * ce;
    dot < -0.17 * an.hypot(ae) * cn.hypot(ce)
}

/// The indices to keep so the line through them stays within [`SIMPLIFY_M`] of every point
/// (Douglas-Peucker, with a stack of its own so a long line can't overflow the thread's).
/// `fixed` points are always kept, as are both ends.
pub(crate) fn simplify(points: &[E7], fixed: impl Fn(usize) -> bool) -> Vec<usize> {
    let n = points.len();
    if n < 3 {
        return (0..n).collect();
    }
    let mut keep: Vec<bool> = (0..n).map(|i| i == 0 || i == n - 1 || fixed(i)).collect();
    let ends: Vec<usize> = (0..n).filter(|&i| keep[i]).collect();
    let mut spans: Vec<(usize, usize)> = ends.windows(2).map(|w| (w[0], w[1])).collect();
    while let Some((a, b)) = spans.pop() {
        let mut worst = (SIMPLIFY_M, None);
        for i in a + 1..b {
            let d = project(points[i], points[a], points[b]).1;
            if d > worst.0 {
                worst = (d, Some(i));
            }
        }
        if let Some(i) = worst.1 {
            keep[i] = true;
            spans.push((a, i));
            spans.push((i, b));
        }
    }
    (0..n).filter(|&i| keep[i]).collect()
}
