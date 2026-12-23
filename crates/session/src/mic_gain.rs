//! Undoes the gain the phone puts on its microphones, exactly, so audio can be stored as the smaller integers before it.
//!
//! On the Galaxy S25, a recorded 24-bit sample `x` is `trunc(k g) - 1`, where `k` is an integer (what the microphone
//! gave) and `g` a gain all channels share: 26 dB (19.95) in the quiet, lowered by a compressor when it's loud.
//! `g` is fixed-point, with 22 bits after the point, and a straight line over each block of [`BLOCK`] frames:
//! toward where the compressor wants it, by a whole number of units a frame, so it ends a block up to 255 units short,
//! which the next block's start makes up. Mostly it's constant.
//! The integers are 3 to 4 bits smaller, and nothing is lost: `k` and the lines give every sample back,
//! and any they don't are corrected.

/// The frames over which the gain is one line.
pub const BLOCK: usize = 256;

/// The bits after the gain's point.
const UNIT_BITS: i32 = 22;
const UNIT: f64 = 1.0 / (1 << UNIT_BITS) as f64;

/// The gains looked for from nothing: below, the search has too many integers to choose from, and gains little.
const MIN_GAIN: f64 = 2.5;
const MAX_GAIN: f64 = 20.5;
/// The most the gain changes in a frame.
const MAX_SLOPE: f64 = 0.02;

/// The gain over a block, in units of 2^-22: at its frame `i`, `start + slope i`.
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
pub struct Line {
    pub start: i64,
    pub slope: i64,
}

impl Line {
    pub fn at(self, i: usize) -> i64 {
        self.start + self.slope * i as i64
    }
}

/// What `k` gives through `gain`: the sample, but for a correction to its size.
pub fn apply(k: i32, gain: i64) -> i32 {
    // Truncated toward zero, as the phone does it.
    ((i64::from(k).wrapping_mul(gain) / (1 << UNIT_BITS)) as i32).wrapping_sub(1)
}

/// The integer whose product is the nearest at or under the sample's size, with the sample's sign.
/// `inverse` is one over the gain.
fn undo(x: i32, gain: i64, inverse: f64) -> i32 {
    let y = x + 1;
    let m = i64::from(y.abs());
    // The least with `k g >= m`, if that's under `m + 1`, else the one before it.
    let mut k = (m as f64 * inverse) as i64;
    if ((k + 1) * gain) >> UNIT_BITS <= m {
        k += 1;
    }
    if y < 0 { -k as i32 } else { k as i32 }
}

fn inverse(gain: i64) -> f64 {
    1.0 / (gain as f64 * UNIT)
}

/// The size of a sample before the 1 was taken off: `trunc(|k| g)`.
fn size(x: i32) -> f64 {
    f64::from((x + 1).abs())
}

/// Follows the gain from block to block.
#[derive(Clone, Debug, Default)]
pub struct Follower {
    /// The last gain known.
    gain: Option<f64>,
    /// Blocks to let pass before searching from nothing again, and how many the last wait was.
    wait: usize,
    waited: usize,
    ranges: Ranges,
}

/// Which way a block is looked through.
#[derive(Clone, Copy, Debug)]
enum Way {
    On,
    Back,
}

/// A line ends short of where the next starts, by less than a unit a frame, so on average half of one:
/// up if it was going up. Which way the lines went, if this one is flat, isn't known.
fn both_ways(slope: i64) -> impl Iterator<Item = f64> {
    let first = if slope < 0 { -0.5 } else { 0.5 };
    [first, -first].into_iter()
}

/// Intervals of a gain, or of a slope, that explain every sample so far: `now`, and room for the next.
#[derive(Clone, Debug, Default)]
struct Ranges {
    now: Vec<(f64, f64)>,
    next: Vec<(f64, f64)>,
}

/// More ranges than this, and the samples leave the gain too open to go on.
const MAX_RANGES: usize = 20_000;

impl Ranges {
    /// Keeps the parts of the ranges where the gain, `base + slope t` within `by` for a slope `t` in a range,
    /// explains a sample of size `m`; whether any are left (else they stay as they were).
    fn explain(&mut self, m: f64, base: f64, i: f64, by: f64) -> bool {
        self.next.clear();
        for &(lo, hi) in &self.now {
            let (g_lo, g_hi) = (base + lo * i - by, base + hi * i + by);
            let first = (m / g_hi).ceil().max(1.0) as i64;
            let last = ((m + 1.0) / g_lo).ceil() as i64 - 1;
            for k in first..=last {
                let k = k as f64;
                let a = lo.max((m / k - by - base) / i);
                let b = hi.min(((m + 1.0) / k + by - base) / i);
                if a < b {
                    self.next.push((a, b));
                }
            }
        }
        if self.next.is_empty() {
            return false;
        }
        std::mem::swap(&mut self.now, &mut self.next);
        true
    }
}

impl Follower {
    /// The line of the gain over each of a run of blocks, of whole frames of `channels` samples each: one that explains
    /// nearly all its samples, if there is one. A burst of sound turns the gain down within a block, which is then
    /// lost until it next holds still; from there it's followed back.
    pub fn follow(&mut self, blocks: &[&[i32]], channels: usize) -> Vec<Option<Line>> {
        let mut lines: Vec<Option<Line>> = Vec::with_capacity(blocks.len());
        let mut back_to = 0;
        for (i, &block) in blocks.iter().enumerate() {
            let last = i
                .checked_sub(1)
                .and_then(|i| Some((lines[i]?, blocks[i].len() / channels)));
            let line = last
                .and_then(|(last, frames)| self.next(block, channels, last, frames))
                .or_else(|| self.search_in_turn(block, channels));
            lines.push(line);
            let Some(line) = line else { continue };
            self.gain = Some(line.at(block.len() / channels) as f64 * UNIT);
            let mut after = line;
            for j in (back_to..i).rev() {
                if lines[j].is_some() {
                    break;
                }
                let Some(line) = self.previous(blocks[j], channels, after) else {
                    break;
                };
                lines[j] = Some(line);
                after = line;
            }
            back_to = i + 1;
        }
        lines
    }

    /// The line after `last`, which was over `frames`.
    fn next(&mut self, block: &[i32], channels: usize, last: Line, frames: usize) -> Option<Line> {
        let end = last.at(frames);
        // Mostly it holds still.
        let held = Line {
            start: end,
            slope: 0,
        };
        if misses(block, channels, held, 0) == 0 {
            return Some(held);
        }
        let short = frames as f64 * UNIT;
        both_ways(last.slope).find_map(|way| {
            let from = end as f64 * UNIT + way * short;
            self.fit(block, channels, Way::On, from, 0.52 * short)
        })
    }

    /// The line before `next`.
    fn previous(&mut self, block: &[i32], channels: usize, next: Line) -> Option<Line> {
        let held = Line {
            start: next.start,
            slope: 0,
        };
        if misses(block, channels, held, 0) == 0 {
            return Some(held);
        }
        let short = (block.len() / channels) as f64 * UNIT;
        both_ways(next.slope).find_map(|way| {
            let from = next.start as f64 * UNIT - way * short;
            self.fit(block, channels, Way::Back, from, 0.52 * short)
        })
    }

    fn search_in_turn(&mut self, block: &[i32], channels: usize) -> Option<Line> {
        if self.wait > 0 {
            self.wait -= 1;
            return None;
        }
        let line = self.search(block, channels);
        if line.is_some() {
            self.waited = 0;
        } else {
            // Not a gain that can be found here, maybe not at all (another phone): look ever less often.
            let most = if self.gain.is_some() { 3 } else { 64 };
            self.waited = (self.waited * 2 + 1).min(most);
            self.wait = self.waited;
        }
        line
    }

    /// The line that explains the block, within `by` of `from` at its first frame, or, going back, just after its last.
    fn fit(
        &mut self,
        block: &[i32],
        channels: usize,
        way: Way,
        from: f64,
        by: f64,
    ) -> Option<Line> {
        self.ranges.now.clear();
        self.ranges.now.push((-MAX_SLOPE, MAX_SLOPE));
        let mut missed = 0;
        let frames = block.len() / channels;
        for i in 1..frames {
            let at = match way {
                Way::On => i,
                Way::Back => frames - i,
            } * channels;
            for &x in &block[at..at + channels] {
                let m = size(x);
                if m > 0.0 && !self.ranges.explain(m, from, i as f64, by) {
                    missed += 1;
                    if missed > 4 + i / 16 {
                        return None;
                    }
                }
            }
            if self.ranges.now.len() > MAX_RANGES {
                return None;
            }
        }
        let widest = self
            .ranges
            .now
            .iter()
            .max_by(|a, b| (a.1 - a.0).total_cmp(&(b.1 - b.0)))?;
        let slope = (widest.0 + widest.1) / 2.0;
        match way {
            Way::On => polish(block, channels, from, slope),
            Way::Back => polish(block, channels, from + slope * frames as f64, -slope),
        }
    }

    /// A gain from nothing: one that nearly holds still over a few frames, somewhere in the block.
    fn search(&mut self, block: &[i32], channels: usize) -> Option<Line> {
        const FRAMES: usize = 20;
        let frames = block.len() / channels;
        if frames < FRAMES {
            return None;
        }
        let mut sizes: Vec<f64> = block[..FRAMES * channels]
            .iter()
            .map(|&x| size(x))
            .collect();
        // The smallest first: they leave the fewest gains, before the larger ones narrow those.
        sizes.sort_by(f64::total_cmp);
        let near = self.gain.map(|g| (g * 0.98, (g * 1.02).min(MAX_GAIN)));
        for (lo, hi) in near.into_iter().chain([(MIN_GAIN, MAX_GAIN)]) {
            self.ranges.now.clear();
            self.ranges.now.push((lo, hi));
            let explained = sizes.iter().filter(|&&m| m > 0.0).all(|&m| {
                self.ranges.explain(m, 0.0, 1.0, 0.0) && self.ranges.now.len() <= MAX_RANGES
            });
            if !explained || self.ranges.now.len() > 32 {
                continue;
            }
            // A gain also explains all that a multiple of it does, so the largest first.
            let mut found = self.ranges.now.clone();
            found.sort_by(|a, b| b.0.total_cmp(&a.0));
            for (a, b) in found {
                let by = ((b - a) / 2.0).max(1e-6);
                if by < 1e-3
                    && let Some(line) = self.fit(block, channels, Way::On, (a + b) / 2.0, by)
                {
                    return Some(line);
                }
            }
        }
        None
    }
}

/// How many samples a line doesn't give back; stops counting past `most`.
fn misses(block: &[i32], channels: usize, line: Line, most: usize) -> usize {
    let mut missed = 0;
    let mut inv = inverse(line.start);
    for (i, frame) in block.chunks_exact(channels).enumerate() {
        let gain = line.at(i);
        if line.slope != 0 {
            inv = inverse(gain);
        }
        for &x in frame {
            missed += usize::from(apply(undo(x, gain, inv), gain) != x);
        }
        if missed > most {
            break;
        }
    }
    missed
}

/// A line close enough to tell each sample's `k`, moved until it explains them all, or nearly.
/// With the integers known, each sample says `m <= k (start + slope i) < m + 1`.
fn polish(block: &[i32], channels: usize, start: f64, slope: f64) -> Option<Line> {
    let frames = block.len() / channels;
    let mut common = 0;
    // (k, i, m)
    let known: Vec<(f64, f64, f64)> = block
        .iter()
        .enumerate()
        .filter_map(|(j, &x)| {
            let (i, m) = ((j / channels) as f64, size(x));
            let k = ((m + 0.5) / (start + slope * i)).round();
            common = gcd(common, k as u32);
            (k > 0.0).then_some((k, i, m))
        })
        .collect();
    if common > 1 {
        // Every integer a multiple of another: that much of it is the gain's.
        let by = f64::from(common);
        if start * by > MAX_GAIN {
            return None;
        }
        return polish(block, channels, start * by, slope * by);
    }
    // The line by its middle, so that and its slope move apart.
    let mid = (frames - 1) as f64 / 2.0;
    let mut center = start + slope * mid;
    let mut slope = slope;
    let spread = (frames * frames) as f64 / 12.0;
    for _ in 0..24 {
        let mut moved = false;
        for &(k, i, m) in &known {
            let d = i - mid;
            let y = k * (center + slope * d);
            let off = if y < m {
                m - y
            } else if y > m + 1.0 {
                m + 1.0 - y
            } else {
                continue;
            };
            // One not this sample's integer after all says nothing.
            if off.abs() > 0.5 {
                continue;
            }
            // The least change of the center and (scaled) slope that satisfies it.
            let by = off / (k * (1.0 + d * d / spread));
            center += by;
            slope += by * d / spread;
            moved = true;
        }
        if !moved {
            break;
        }
    }
    // That's within a few units: the whole numbers near it.
    let near = (slope / UNIT).round() as i64;
    let mut best = (block.len() / 32 + 1, Line::default());
    for slope in [near, near - 1, near + 1] {
        let start = (center / UNIT - slope as f64 * mid).round() as i64;
        for j in 0..=2 * NEAR_UNITS {
            let start = start + if j % 2 == 0 { j / 2 } else { -(j + 1) / 2 };
            let line = Line { start, slope };
            let missed = misses(block, channels, line, best.0 - 1);
            if missed < best.0 {
                best = (missed, line);
                if missed == 0 {
                    return Some(line);
                }
            }
        }
    }
    (best.0 <= block.len() / 32).then_some(best.1)
}

/// How many units about where the samples put a line's start to try.
const NEAR_UNITS: i64 = 12;

fn gcd(a: u32, b: u32) -> u32 {
    let (mut a, mut b) = (a, b);
    while b != 0 {
        (a, b) = (b, a % b);
    }
    a
}

/// The integers of a block through a line, and where they don't give the sample back, by how much it's off.
pub fn integers(
    block: &[i32],
    channels: usize,
    line: Line,
    k: &mut Vec<i32>,
    off: &mut Vec<(usize, i32)>,
) {
    for (i, frame) in block.chunks_exact(channels).enumerate() {
        let gain = line.at(i);
        let inv = inverse(gain);
        for &x in frame {
            let kk = undo(x, gain, inv);
            let back = apply(kk, gain);
            if back != x {
                off.push((k.len(), x.wrapping_sub(back)));
            }
            k.push(kk);
        }
    }
}

/// The most [`divide`] can leave of a sample; none if that gain isn't one.
pub fn rests(gain: i64) -> Option<u8> {
    u8::try_from(gain >> UNIT_BITS)
        .ok()
        .filter(|_| gain >= 1 << UNIT_BITS)
}

/// The integers of a block through a `gain` that isn't its own, and what each leaves, up to [`rests`].
pub fn divide(block: &[i32], gain: i64, k: &mut Vec<i32>, rest: &mut impl FnMut(u8, u8)) {
    let most = rests(gain).expect("a gain found is over 1");
    for &x in block {
        // The largest whose product, rounded down, is at most the sample, whatever its sign.
        let y = i64::from(x) + 1;
        let mut kk = ((y << UNIT_BITS) + (1 << UNIT_BITS) - 1).div_euclid(gain);
        if (kk * gain) >> UNIT_BITS > y {
            kk -= 1;
        }
        k.push(kk as i32);
        rest((y - ((kk * gain) >> UNIT_BITS)) as u8, most);
    }
}

/// Undoes [`divide`], in place.
pub fn multiply(block: &mut [i32], gain: i64, rests: &[u8]) {
    for (x, &rest) in block.iter_mut().zip(rests) {
        let y = i64::from(*x).wrapping_mul(gain) >> UNIT_BITS;
        *x = (y + i64::from(rest) - 1) as i32;
    }
}
