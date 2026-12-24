//! Whether a `gps` fix came from satellites, or the phone dead reckoned it without any.
//!
//! In a tunnel, the phone can go on giving `gps` fixes for a while from its motion sensors, marked no differently:
//! for 107 s from Dyckman St past 191 St (`20261223-173357`, 5:44 pm), growing from 12 to 533 m of claimed error.
//! They're a guess worth weighing by that error, but not a sign of the sky, nor of GNSS's own speed.

/// A velocity takes at least this many satellites.
const MIN_SATELLITES: usize = 4;
/// Without that many for this long (s), a fix is dead reckoned.
const COASTING_AFTER_S: f64 = 3.0;
/// With no raw measurements reported at all, whichever way: this many fixes in a row, each less sure than the last
/// by at least [`GROWTH_MPS`] (m/s; the phone's error grew by 5 m a second), are.
const GROWING_FIXES: u32 = 5;
const GROWTH_MPS: f64 = 3.0;
/// Fixes further apart than this (s) aren't compared.
const GROWTH_MAX_DT_S: f64 = 3.0;

#[derive(Clone, Debug, Default)]
pub struct Satellites {
    /// The last measurements reported, however few satellites were in them.
    reported_ns: Option<i64>,
    /// When there were last enough satellites, or the first report if there never were.
    heard_ns: Option<i64>,
    /// The last fix's time and accuracy (m).
    last_fix: Option<(i64, f64)>,
    /// How many fixes in a row grew less sure, and when the first one before them was.
    growing: Option<(u32, i64)>,
}

impl Satellites {
    /// Raw measurements of this many satellites, at `t_ns`.
    pub fn on_measurements(&mut self, t_ns: i64, satellites: usize) {
        self.reported_ns = Some(t_ns);
        if satellites >= MIN_SATELLITES || self.heard_ns.is_none() {
            self.heard_ns = Some(t_ns);
        }
    }

    /// How long (s) a fix at `t_ns` was dead reckoned since the last satellites, if it was.
    pub fn on_fix(&mut self, t_ns: i64, accuracy_m: Option<f64>) -> Option<f64> {
        let since = |at: i64| (t_ns - at) as f64 * 1e-9;
        let before = self.last_fix;
        self.last_fix = accuracy_m.map(|a| (t_ns, a));
        self.growing = match (before, accuracy_m) {
            (Some((at, a0)), Some(a))
                if since(at) <= GROWTH_MAX_DT_S && a - a0 >= GROWTH_MPS * since(at) =>
            {
                let (n, from) = self.growing.unwrap_or((0, at));
                Some((n + 1, from))
            }
            _ => None,
        };
        if self
            .reported_ns
            .is_some_and(|r| since(r) <= COASTING_AFTER_S)
        {
            return self.heard_ns.map(since).filter(|&s| s > COASTING_AFTER_S);
        }
        self.growing
            .filter(|&(n, _)| n >= GROWING_FIXES)
            .map(|(_, from)| since(from))
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const S: i64 = 1_000_000_000;

    #[test]
    fn fixes_with_no_satellites_are_dead_reckoned() {
        let mut s = Satellites::default();
        for t in 0..10 {
            s.on_measurements(t * S, 20);
            assert_eq!(s.on_fix(t * S, Some(10.0)), None);
        }
        let coasted: Vec<_> = (10..15)
            .map(|t| {
                s.on_measurements(t * S, 0);
                s.on_fix(t * S, Some(10.0))
            })
            .collect();
        assert_eq!(coasted, [None, None, None, Some(4.0), Some(5.0)]);
        // Heard again.
        s.on_measurements(15 * S, 6);
        assert_eq!(s.on_fix(15 * S, Some(20.0)), None);
    }

    #[test]
    fn with_no_measurements_reported_the_growing_error_tells() {
        let mut s = Satellites::default();
        let accuracy = |t: i64| {
            if t < 10 {
                10.0
            } else {
                10.0 + 5.0 * (t - 9) as f64
            }
        };
        let coasted: Vec<_> = (0..16)
            .map(|t| s.on_fix(t * S, Some(accuracy(t))))
            .collect();
        assert!(coasted[..14].iter().all(Option::is_none));
        assert_eq!(coasted[14..], [Some(5.0), Some(6.0)]);
        assert_eq!(s.on_fix(16 * S, Some(12.0)), None);
    }

    #[test]
    fn a_poor_fix_with_satellites_is_gnss() {
        let mut s = Satellites::default();
        for t in 0..20 {
            s.on_measurements(t * S, 5);
            assert_eq!(s.on_fix(t * S, Some(10.0 + 5.0 * t as f64)), None);
        }
    }
}
