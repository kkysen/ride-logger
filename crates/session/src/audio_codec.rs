//! A lossless codec for the phone's microphones, for storing a chunk of audio in about 30% less than FLAC.
//!
//! FLAC doesn't know that the phone multiplied its samples by a gain ([`crate::mic_gain`]), which leaves 3 to 4 bits
//! of each that say nothing, nor that one microphone hears nearly what the other does.
//! Here the gain is undone, each channel is predicted from its own past and another channel's
//! (linear prediction, coefficients sent every [`PREDICTED`] frames), and what's left, which is Gaussian,
//! is coded as such, its scale following from what came before.
//!
//! A chunk decodes on its own. Decoding is integer arithmetic, but for the tables, which take only operations
//! that IEEE 754 gives exactly, so every machine decodes alike.

use crate::mic_gain::{self, BLOCK, Follower, Line};

/// The first byte of a packed chunk: the format, so another can follow it.
const FORMAT: u8 = 1;

/// The frames each set of coefficients is for: a fifth of a second at 48 kHz.
const PREDICTED: usize = 9600;
/// How far back prediction looks, in the channel itself and in the other.
const LAGS: usize = 32;
/// The numbers of coefficients to choose from: first the channel's own, then the other's.
const ORDERS: [usize; 8] = [0, 2, 8, 16, 32, 40, 48, 64];
/// The coefficients' bits after the point.
const COEFFICIENT_BITS: u32 = 14;

/// The block of the gain's lines a chunk's first frame is in starts this far (frames) before the stream's.
/// The same on ten sessions of the Galaxy S25.
const GAIN_PHASE: i64 = 16;

/// Follows a stream from chunk to chunk.
#[derive(Clone, Debug, Default)]
pub struct Encoder {
    follower: Follower,
}

/// A decoded chunk: whole samples, interleaved, of 16 or 24 bits.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Decoded {
    pub samples: Vec<i32>,
    pub channels: usize,
    pub bits: u8,
}

impl Encoder {
    /// Packs a chunk of `samples`, interleaved, of `bits` bits, from stream frame `first_frame`.
    pub fn encode(
        &mut self,
        samples: &[i32],
        channels: usize,
        bits: u8,
        first_frame: i64,
    ) -> Option<Vec<u8>> {
        if channels == 0
            || channels > 8
            || samples.is_empty()
            || !samples.len().is_multiple_of(channels)
        {
            return None;
        }
        let frames = samples.len() / channels;
        let into_block = (first_frame + GAIN_PHASE).rem_euclid(BLOCK as i64) as usize;
        let mut out = BitWriter::default();
        let mut k: Vec<i32> = Vec::with_capacity(samples.len());
        // 16-bit samples have been through more than the gain.
        let gained = bits == 24 && self.gains(samples, channels, into_block, &mut k, &mut out);
        if !gained {
            out = BitWriter::default();
            k = samples.to_vec();
        }
        let waves = Waves::new(&k, channels);
        let mut residuals = vec![0; k.len()];
        for from in (0..frames).step_by(PREDICTED) {
            let to = (from + PREDICTED).min(frames);
            let sums = Sums::new(&waves, from, to);
            for c in 0..channels {
                let predictor = sums.solve(c, to - from);
                predictor.write(&mut out);
                for t in from..to {
                    let r = i64::from(k[t * channels + c]) - predictor.predict(&waves, c, t);
                    residuals[t * channels + c] = r;
                }
            }
        }
        let coded = code(&residuals, channels, &mut out)?;
        let mut packed = vec![
            FORMAT,
            channels as u8,
            bits,
            u8::from(gained),
            into_block as u8,
        ];
        packed.extend_from_slice(&u32::try_from(frames).ok()?.to_le_bytes());
        let raw = out.finish();
        packed.extend_from_slice(&u32::try_from(raw.len()).ok()?.to_le_bytes());
        packed.extend_from_slice(&raw);
        packed.extend_from_slice(&coded);
        Some(packed)
    }

    /// Finds the gain's lines, writing them; `k` gets the integers. False if there's no gain worth undoing.
    fn gains(
        &mut self,
        samples: &[i32],
        channels: usize,
        into_block: usize,
        k: &mut Vec<i32>,
        out: &mut BitWriter,
    ) -> bool {
        let blocks: Vec<&[i32]> = blocks(samples.len() / channels, into_block)
            .map(|(from, to)| &samples[from * channels..to * channels])
            .collect();
        let lines = self.follower.follow(&blocks, channels);
        // The gain to divide by where it isn't known.
        let Some(mut guide) = lines.iter().flatten().next().map(|l| l.start) else {
            return false;
        };
        let mut off = Vec::new();
        out.put(guide as u64, GAIN_BITS);
        let mut known = guide;
        for (block, line) in blocks.into_iter().zip(lines) {
            let Some(line) = line.filter(|l| fits(*l, known)) else {
                out.put(0b11, 2);
                mic_gain::divide(block, guide, k, &mut |rest, most| out.below(rest, most));
                continue;
            };
            if (line.start, line.slope) == (known, 0) {
                out.put(0b0, 1);
            } else {
                out.put(0b01, 2);
                out.signed(line.start - known, START_BITS);
                out.signed(line.slope, SLOPE_BITS);
            }
            off.clear();
            let before = k.len();
            mic_gain::integers(block, channels, line, k, &mut off);
            out.put(u64::from(!off.is_empty()), 1);
            if !off.is_empty() {
                out.put(off.len() as u64, 12);
                for &(at, by) in &off {
                    out.put((at - before) as u64, 12);
                    out.signed(i64::from(by), 26);
                }
            }
            known = line.at(block.len() / channels);
            guide = known;
        }
        true
    }
}

/// The bits of a gain, of a line's start against where the last one ended, and of its slope.
const GAIN_BITS: u32 = 32;
const START_BITS: u32 = 28;
const SLOPE_BITS: u32 = 18;

fn fits(line: Line, known: i64) -> bool {
    let within = |v: i64, bits: u32| v.abs() < 1 << (bits - 1);
    within(line.start - known, START_BITS) && within(line.slope, SLOPE_BITS)
}

/// The frames of a chunk by the gain's blocks, its first frame `into_block` into one.
fn blocks(frames: usize, into_block: usize) -> impl Iterator<Item = (usize, usize)> {
    let mut from = 0;
    std::iter::from_fn(move || {
        if from >= frames {
            return None;
        }
        let left = if from == 0 { BLOCK - into_block } else { BLOCK };
        let to = (from + left).min(frames);
        let block = (from, to);
        from = to;
        Some(block)
    })
}

/// The number of frames in a packed chunk, without decoding it.
pub fn frames(packed: &[u8]) -> Option<usize> {
    if packed.first() != Some(&FORMAT) {
        return None;
    }
    let frames = u32::from_le_bytes(packed.get(5..9)?.try_into().ok()?);
    usize::try_from(frames).ok()
}

/// Unpacks a chunk, unless it's damaged in a way that shows.
pub fn decode(packed: &[u8]) -> Option<Decoded> {
    let frames = frames(packed)?;
    let &[_, channels, bits, gained, into_block] = packed.first_chunk()?;
    let channels = usize::from(channels);
    let into_block = usize::from(into_block);
    // More than any chunk, so a damaged length doesn't take all the memory.
    if !(1..=8).contains(&channels) || frames > 1 << 24 {
        return None;
    }
    let raw_len = u32::from_le_bytes(packed.get(9..13)?.try_into().ok()?);
    let (raw, coded) = packed
        .get(13..)?
        .split_at_checked(usize::try_from(raw_len).ok()?)?;
    let mut raw = BitReader::new(raw);

    // The gain's part, applied once the integers are known.
    enum Gain {
        Line {
            line: Line,
            off: std::ops::Range<usize>,
        },
        Divided {
            by: i64,
            rests: usize,
        },
    }
    let mut gains = Vec::new();
    let mut offs: Vec<(usize, i32)> = Vec::new();
    let mut rests: Vec<u8> = Vec::new();
    if gained == 1 {
        let mut known = raw.get(GAIN_BITS)? as i64;
        for (from, to) in blocks(frames, into_block) {
            if raw.get(1)? == 0 {
                let line = Line {
                    start: known,
                    slope: 0,
                };
                gains.push(Gain::Line { line, off: 0..0 });
            } else if raw.get(1)? == 0 {
                let line = Line {
                    start: known + raw.signed(START_BITS)?,
                    slope: raw.signed(SLOPE_BITS)?,
                };
                known = line.at(to - from);
                gains.push(Gain::Line { line, off: 0..0 });
            } else {
                gains.push(Gain::Divided {
                    by: known,
                    rests: rests.len(),
                });
                let most = mic_gain::rests(known)?;
                for _ in from * channels..to * channels {
                    rests.push(raw.below(most)?);
                }
                continue;
            }
            if raw.get(1)? == 1 {
                let start = offs.len();
                for _ in 0..raw.get(12)? {
                    offs.push((raw.get(12)? as usize, raw.signed(26)? as i32));
                }
                if let Some(Gain::Line { off, .. }) = gains.last_mut() {
                    *off = start..offs.len();
                }
            }
        }
    }

    let mut predictors = Vec::with_capacity(frames.div_ceil(PREDICTED) * channels);
    for _ in 0..frames.div_ceil(PREDICTED) * channels {
        predictors.push(Predictor::read(&mut raw)?);
    }
    let mut decoder = GaussDecoder::new(coded)?;
    let mut scales = vec![Scale::default(); channels];
    let mut waves = Waves::silent(frames, channels);
    for (i, predictors) in predictors.chunks_exact(channels).enumerate() {
        for t in i * PREDICTED..((i + 1) * PREDICTED).min(frames) {
            for (c, (predictor, scale)) in predictors.iter().zip(&mut scales).enumerate() {
                let r = decoder.next(scale, &mut raw)?;
                scale.on(r);
                waves.of[c][LAGS + t] = (predictor.predict(&waves, c, t) + r) as i32;
            }
        }
    }
    let mut k = waves.interleaved();

    for ((from, to), gain) in blocks(frames, into_block).zip(gains) {
        let block = &mut k[from * channels..to * channels];
        match gain {
            Gain::Line { line, off } => {
                for (i, frame) in block.chunks_exact_mut(channels).enumerate() {
                    let gain = line.at(i);
                    for x in frame {
                        *x = mic_gain::apply(*x, gain);
                    }
                }
                for &(at, by) in &offs[off] {
                    let x = block.get_mut(at)?;
                    *x = x.wrapping_add(by);
                }
            }
            Gain::Divided { by, rests: at } => mic_gain::multiply(block, by, &rests[at..]),
        }
    }
    Some(Decoded {
        samples: k,
        channels,
        bits,
    })
}

/// Each channel's samples, with [`LAGS`] zeros before the first, so prediction needn't ask where it is.
struct Waves {
    of: Vec<Vec<i32>>,
}

impl Waves {
    fn silent(frames: usize, channels: usize) -> Self {
        Self {
            of: vec![vec![0; LAGS + frames]; channels],
        }
    }

    fn new(interleaved: &[i32], channels: usize) -> Self {
        let mut waves = Self::silent(interleaved.len() / channels, channels);
        for (c, wave) in waves.of.iter_mut().enumerate() {
            for (to, frame) in wave[LAGS..]
                .iter_mut()
                .zip(interleaved.chunks_exact(channels))
            {
                *to = frame[c];
            }
        }
        waves
    }

    fn interleaved(&self) -> Vec<i32> {
        let channels = self.of.len();
        let mut out = vec![0; (self.of[0].len() - LAGS) * channels];
        for (c, wave) in self.of.iter().enumerate() {
            for (frame, &x) in out.chunks_exact_mut(channels).zip(&wave[LAGS..]) {
                frame[c] = x;
            }
        }
        out
    }
}

/// A channel's prediction: coefficients for the last [`LAGS`] samples of its own, then the other channel's,
/// each from the earliest, as the samples are.
#[derive(Clone, Debug)]
struct Predictor {
    own: [i32; LAGS],
    other: [i32; LAGS],
    /// Which of [`ORDERS`] there are coefficients for.
    order: usize,
}

/// The channel `c` is also predicted from, and whether that one's sample of the same frame is known by then:
/// the one before it, or for the first, the next.
fn other(c: usize, channels: usize) -> (usize, usize) {
    if c > 0 { (c - 1, 1) } else { (1 % channels, 0) }
}

impl Predictor {
    /// From the coefficients, from the latest sample back, of the channel and then the other.
    fn new(coefficients: &[i32], order: usize) -> Self {
        let (own, other) = coefficients.split_at(coefficients.len().min(LAGS));
        let turned = |some: &[i32]| {
            let mut all = [0; LAGS];
            for (to, &w) in all.iter_mut().rev().zip(some) {
                *to = w;
            }
            all
        };
        Self {
            own: turned(own),
            other: turned(other),
            order,
        }
    }

    fn write(&self, out: &mut BitWriter) {
        out.put(self.order as u64, 3);
        let all: Vec<i32> = self
            .own
            .iter()
            .rev()
            .chain(self.other.iter().rev())
            .take(ORDERS[self.order])
            .copied()
            .collect();
        // Eight at a time, in as many bits as the largest takes.
        for some in all.chunks(8) {
            let bits = some
                .iter()
                .map(|&v| 33 - (v ^ (v >> 31)).leading_zeros())
                .max()
                .unwrap_or(1);
            out.put(u64::from(bits), 6);
            for &v in some {
                out.signed(i64::from(v), bits);
            }
        }
    }

    fn read(raw: &mut BitReader) -> Option<Self> {
        let order = raw.get(3)? as usize;
        let mut coefficients = [0; 2 * LAGS];
        let coefficients = &mut coefficients[..ORDERS[order]];
        for some in coefficients.chunks_mut(8) {
            let bits = raw.get(6)? as u32;
            if !(1..=32).contains(&bits) {
                return None;
            }
            for v in some {
                *v = raw.signed(bits)? as i32;
            }
        }
        Some(Self::new(coefficients, order))
    }

    /// Channel `c`'s sample at frame `t` as far as those before it tell.
    #[inline]
    fn predict(&self, waves: &Waves, c: usize, t: usize) -> i64 {
        let mut sum = products(&self.own, &waves.of[c], t);
        if ORDERS[self.order] > LAGS {
            let (o, now) = other(c, waves.of.len());
            sum = sum.wrapping_add(products(&self.other, &waves.of[o], t + now));
        }
        rounded(sum)
    }
}

/// The sum of the coefficients times the wave's [`LAGS`] samples from `at` on (its zeros come first).
#[inline]
fn products(coefficients: &[i32; LAGS], wave: &[i32], at: usize) -> i64 {
    let wave: &[i32; LAGS] = wave[at..].first_chunk().expect("within the wave");
    // In lanes, for the compiler to do as many at once: left as one sum, it does them one by one.
    let mut sums = [0i64; 8];
    for (w, x) in coefficients
        .as_chunks::<8>()
        .0
        .iter()
        .zip(wave.as_chunks::<8>().0)
    {
        let by: [i64; 8] = std::array::from_fn(|i| i64::from(w[i]) * i64::from(x[i]));
        sums = std::array::from_fn(|i| sums[i].wrapping_add(by[i]));
    }
    sums.iter().fold(0, |sum, &s| sum.wrapping_add(s))
}

fn rounded(sum: i64) -> i64 {
    sum.wrapping_add(1 << (COEFFICIENT_BITS - 1)) >> COEFFICIENT_BITS
}

/// The products of the channels' samples at every pair of lags, for solving least squares.
struct Sums {
    channels: usize,
    /// `products[a * channels + b][i * TIMES + j]` is the sum over the span of channel `a` `i` frames before times channel `b` `j` before.
    products: Vec<Vec<f64>>,
}

const TIMES: usize = LAGS + 1;

impl Sums {
    fn new(waves: &Waves, from: usize, to: usize) -> Self {
        let channels = waves.of.len();
        // Each channel over the span and the lags before it.
        let waves: Vec<Vec<f64>> = waves
            .of
            .iter()
            .map(|wave| {
                wave[from..LAGS + to]
                    .iter()
                    .map(|&x| f64::from(x))
                    .collect()
            })
            .collect();
        let mut products = vec![Vec::new(); channels * channels];
        for a in 0..channels {
            for b in [a, other(a, channels).0] {
                // Both of a pair come from one, by symmetry.
                if products[a * channels + b].is_empty() {
                    let sums = products_of(&waves[a], &waves[b]);
                    let turned = (0..TIMES * TIMES)
                        .map(|at| sums[at % TIMES * TIMES + at / TIMES])
                        .collect();
                    products[b * channels + a] = turned;
                    products[a * channels + b] = sums;
                }
            }
        }
        Self { channels, products }
    }

    /// The predictor of channel `c` over the span of `frames`, with as many coefficients as earn their keep.
    fn solve(&self, c: usize, frames: usize) -> Predictor {
        let (o, now) = other(c, self.channels);
        // The unknowns: own samples 1 to LAGS before, then the other's from this frame (or the one before).
        let n = if self.channels > 1 { 2 * LAGS } else { LAGS };
        let place = |i: usize| {
            if i < LAGS {
                (c, i + 1)
            } else {
                (o, i - LAGS + 1 - now)
            }
        };
        let product = |(a, i): (usize, usize), (b, j): (usize, usize)| {
            self.products[a * self.channels + b][i * TIMES + j]
        };
        let energy = product((c, 0), (c, 0));
        // Cholesky, whose rows for fewer unknowns are the first of those for more:
        // `left` after each is the error with that many.
        let mut l = vec![0.0; n * n];
        let mut z = vec![0.0; n];
        let mut left = energy;
        let mut best = (cost(energy, frames, 0), 0);
        for i in 0..n {
            for j in 0..=i {
                let (a, b) = (&l[i * n..i * n + j], &l[j * n..j * n + j]);
                let done: f64 = a.iter().zip(b).map(|(x, y)| x * y).sum();
                let v = product(place(i), place(j)) - done;
                if i == j {
                    // Rounding each sample adds about this much noise: it keeps silence solvable.
                    l[i * n + i] = (v + frames as f64 / 12.0).max(1e-9).sqrt();
                } else {
                    l[i * n + j] = v / l[j * n + j];
                }
            }
            let done: f64 = l[i * n..i * n + i].iter().zip(&z).map(|(x, y)| x * y).sum();
            z[i] = (product(place(i), (c, 0)) - done) / l[i * n + i];
            left -= z[i] * z[i];
            if let Some(order) = ORDERS.iter().position(|&o| o == i + 1) {
                let cost = cost(left, frames, i + 1);
                if cost < best.0 {
                    best = (cost, order);
                }
            }
        }
        let n_used = ORDERS[best.1];
        let mut w = z[..n_used].to_vec();
        for i in (0..n_used).rev() {
            for j in i + 1..n_used {
                w[i] -= l[j * n + i] * w[j];
            }
            w[i] /= l[i * n + i];
        }
        let scale = f64::from(1 << COEFFICIENT_BITS);
        // Far more than any real one: such a solution isn't worth having.
        let coefficients: Vec<i32> = w
            .iter()
            .map(|w| (w * scale).round().clamp(-3e7, 3e7) as i32)
            .collect();
        Predictor::new(&coefficients, best.1)
    }
}

/// About how many bits a channel takes with this much error left.
fn cost(error: f64, frames: usize, coefficients: usize) -> f64 {
    let n = frames as f64;
    0.5 * n * (error.max(0.0) / n + 0.1).log2() + 11.0 * coefficients as f64
}

/// The sums of `a` at `i` frames before times `b` at `j` before, over a span after [`LAGS`] frames of both.
/// One more of both lags moves the span back a frame, so each is the last one but for the frames at its ends.
fn products_of(a: &[f64], b: &[f64]) -> Vec<f64> {
    let n = a.len() - LAGS;
    let mut out = vec![0.0; TIMES * TIMES];
    let dot = |i: usize, j: usize| -> f64 {
        let (a, b) = (&a[LAGS - i..][..n], &b[LAGS - j..][..n]);
        let mut sums = [0.0; 8];
        let ((a, a_rest), (b, b_rest)) = (a.as_chunks::<8>(), b.as_chunks::<8>());
        for (a, b) in a.iter().zip(b) {
            for i in 0..8 {
                sums[i] += a[i] * b[i];
            }
        }
        sums.iter().sum::<f64>() + a_rest.iter().zip(b_rest).map(|(a, b)| a * b).sum::<f64>()
    };
    for i in 0..TIMES {
        out[i * TIMES] = dot(i, 0);
        out[i] = dot(0, i);
    }
    for i in 1..TIMES {
        for j in 1..TIMES {
            let before = out[(i - 1) * TIMES + j - 1];
            // The span's first frame, a frame earlier, and its last.
            let (first, last) = (LAGS, LAGS + n);
            out[i * TIMES + j] = before + a[first - i] * b[first - j] - a[last - i] * b[last - j];
        }
    }
    out
}

/// How large a channel's residuals have been, as their mean size, over the last few and the last hundred.
#[derive(Clone, Debug)]
struct Scale {
    /// In units of 2^-SCALE_BITS.
    fast: u64,
    slow: u64,
}

const SCALE_BITS: u32 = 12;

impl Default for Scale {
    fn default() -> Self {
        Self {
            fast: 200 << SCALE_BITS,
            slow: 200 << SCALE_BITS,
        }
    }
}

impl Scale {
    #[inline]
    fn on(&mut self, r: i64) {
        // Sizes past any sample's say as much as the largest.
        let m = r.unsigned_abs().min(1 << 26) << SCALE_BITS;
        self.fast = self.fast - (self.fast >> 4) + (m >> 4);
        self.slow = self.slow - (self.slow >> 7) + (m >> 7);
    }

    /// Which of the [`Tables`] to code the next with, and how many low bits to leave out of it.
    #[inline]
    fn table(&self) -> (usize, u32) {
        // In quarter octaves of the mean size: [2^e, 2^(e+1)) by its top two bits after the first.
        let mean = ((self.fast + self.slow) / 2).max(1 << (SCALE_BITS - 3));
        let e = 63 - mean.leading_zeros();
        let quarter = (mean >> (e - 2)) & 3;
        let step = (e - (SCALE_BITS - 3)) as usize * 4 + quarter as usize;
        // Past the largest table's scale, a bit is dropped for each octave.
        let low = step.saturating_sub(TABLES - 4) as u32 / 4 + u32::from(step >= TABLES);
        let low = if step < TABLES { 0 } else { low };
        (step - low as usize * 4, low)
    }
}

/// The Gaussian tables: by quarter octaves of the mean size from 1/8 to 16.
const TABLES: usize = 28;
/// Each divides this many bits among its symbols.
const TABLE_BITS: u32 = 12;
/// The symbols: residuals, their low bits left out, from `-HALF + 1` to `HALF - 1`, and first, any other.
const HALF: i64 = 64;
const SYMBOLS: usize = 2 * HALF as usize;

/// A symbol's share of a table: its start and width out of `1 << TABLE_BITS`.
#[derive(Clone, Copy, Debug, Default)]
struct Share {
    start: u16,
    width: u16,
}

struct Tables {
    shares: Vec<[Share; SYMBOLS]>,
    /// The symbol at each place of each table.
    symbols: Vec<[u8; 1 << TABLE_BITS]>,
}

fn tables() -> &'static Tables {
    static MADE: std::sync::OnceLock<Tables> = std::sync::OnceLock::new();
    MADE.get_or_init(|| {
        // Only sums, products, quotients, and square roots, which are exact to the last bit everywhere;
        // `exp` isn't.
        const E_TO_MINUS_1: f64 = 0.367_879_441_171_442_33;
        let quarter_octave = 2f64.sqrt().sqrt();
        let mut shares = Vec::with_capacity(TABLES);
        let mut symbols = Vec::with_capacity(TABLES);
        // The mean size in the middle of the first quarter octave, and a Gaussian's sigma for it.
        let mut mean = 0.125 * quarter_octave.sqrt();
        for _ in 0..TABLES {
            // Its share of rounding, which a residual of nearly nothing still has.
            let sigma2 = mean * mean * std::f64::consts::FRAC_PI_2 + 0.02;
            // The density every eighth: e^(-x^2 / 2 sigma^2), by powers of its first ratio.
            const FINE: usize = 8;
            let step = root_of(
                E_TO_MINUS_1,
                1.0 / (2.0 * sigma2 * (2 * FINE * 2 * FINE) as f64),
            );
            let points = SYMBOLS * FINE;
            // At odd multiples of a sixteenth from the middle, (2 i + 1)^2 of them.
            let mut density = vec![0.0; points];
            let (mut at, mut ratio) = (step, raised(step, 8));
            let by = ratio;
            for d in &mut density {
                *d = at;
                at *= ratio;
                ratio *= by;
            }
            let half = FINE / 2;
            let mut weights = [0.0f64; SYMBOLS];
            for (s, w) in weights.iter_mut().enumerate().skip(1) {
                let r = (s as i64 - HALF).unsigned_abs() as usize;
                *w = if r == 0 {
                    2.0 * density[..half].iter().sum::<f64>()
                } else {
                    density[r * FINE - half..r * FINE + half].iter().sum()
                };
            }
            let total: f64 = weights.iter().sum();
            // Every symbol has at least one; the middle takes what rounding leaves.
            let room = f64::from((1u32 << TABLE_BITS) - SYMBOLS as u32);
            let mut widths = weights.map(|w| 1 + (w / total * room) as u16);
            let rest = (1u16 << TABLE_BITS) - widths.iter().sum::<u16>();
            widths[HALF as usize] += rest;
            let mut table = [Share::default(); SYMBOLS];
            let mut places = [0; 1 << TABLE_BITS];
            let mut start = 0;
            for (s, (share, width)) in table.iter_mut().zip(widths).enumerate() {
                *share = Share { start, width };
                places[usize::from(start)..usize::from(start + width)].fill(s as u8);
                start += width;
            }
            shares.push(table);
            symbols.push(places);
            mean *= quarter_octave;
        }
        Tables { shares, symbols }
    })
}

fn raised(x: f64, n: u32) -> f64 {
    (0..n).fold(1.0, |p, _| p * x)
}

/// `x` to a power that needn't be whole, by the square roots that its binary digits stand for.
fn root_of(x: f64, power: f64) -> f64 {
    let mut out = raised(x, power as u32);
    let mut left = power - f64::from(power as u32);
    let mut root = x;
    for _ in 0..52 {
        root = root.sqrt();
        left *= 2.0;
        if left >= 1.0 {
            out *= root;
            left -= 1.0;
        }
    }
    out
}

/// The coder is rANS: a state of 32 to 64 bits, the shares' symbols folded in last to first, 32 bits out at a time.
const STATE_LOW: u64 = 1 << 31;

/// Codes the residuals, their low bits and any far from the rest going to `out`.
fn code(residuals: &[i64], channels: usize, out: &mut BitWriter) -> Option<Vec<u8>> {
    let tables = tables();
    let mut scales = vec![Scale::default(); channels];
    let mut shares = Vec::with_capacity(residuals.len());
    for frame in residuals.chunks_exact(channels) {
        for (&r, scale) in frame.iter().zip(&mut scales) {
            let (table, low) = scale.table();
            let s = (r >> low) + HALF;
            if (1..SYMBOLS as i64).contains(&s) {
                shares.push(tables.shares[table][s as usize]);
                out.put(r as u64 & ((1 << low) - 1), low);
            } else {
                shares.push(tables.shares[table][0]);
                out.signed(i64::from(i32::try_from(r).ok()?), 32);
            }
            scale.on(r);
        }
    }
    let mut words = Vec::with_capacity(residuals.len() / 4);
    let mut state = STATE_LOW;
    for share in shares.iter().rev() {
        let width = u64::from(share.width);
        if state >= width << (63 - TABLE_BITS) {
            words.push(state as u32);
            state >>= 32;
        }
        state = ((state / width) << TABLE_BITS) + state % width + u64::from(share.start);
    }
    words.push(state as u32);
    words.push((state >> 32) as u32);
    Some(words.iter().rev().flat_map(|w| w.to_le_bytes()).collect())
}

struct GaussDecoder<'a> {
    state: u64,
    words: std::slice::Iter<'a, [u8; 4]>,
    tables: &'static Tables,
}

impl<'a> GaussDecoder<'a> {
    fn new(coded: &'a [u8]) -> Option<Self> {
        let mut words = coded.as_chunks::<4>().0.iter();
        let mut word = || words.next().map(|w| u64::from(u32::from_le_bytes(*w)));
        let state = word()? << 32 | word()?;
        Some(Self {
            state,
            words,
            tables: tables(),
        })
    }

    #[inline]
    fn next(&mut self, scale: &Scale, raw: &mut BitReader) -> Option<i64> {
        let (table, low) = scale.table();
        let place = self.state as usize & ((1 << TABLE_BITS) - 1);
        let symbol = usize::from(self.tables.symbols[table][place]);
        let share = self.tables.shares[table][symbol];
        self.state = u64::from(share.width) * (self.state >> TABLE_BITS) + place as u64
            - u64::from(share.start);
        if self.state < STATE_LOW {
            let word = u32::from_le_bytes(*self.words.next()?);
            self.state = self.state << 32 | u64::from(word);
        }
        if symbol == 0 {
            return raw.signed(32);
        }
        Some((symbol as i64 - HALF) << low | raw.get(low)? as i64)
    }
}

/// Bits, the first the lowest of the first byte.
#[derive(Default)]
struct BitWriter {
    bytes: Vec<u8>,
    held: u64,
    n: u32,
}

impl BitWriter {
    /// The low `bits` (at most 32) of `v`, which has no others.
    #[inline]
    fn put(&mut self, v: u64, bits: u32) {
        self.held |= v << self.n;
        self.n += bits;
        if self.n >= 32 {
            self.bytes
                .extend_from_slice(&(self.held as u32).to_le_bytes());
            self.n -= 32;
            self.held >>= 32;
        }
    }

    fn signed(&mut self, v: i64, bits: u32) {
        self.put(v as u64 & ((1 << bits) - 1), bits);
    }

    /// One of `0..=most`.
    fn below(&mut self, v: u8, most: u8) {
        self.put(u64::from(v), 8 - most.leading_zeros());
    }

    fn finish(mut self) -> Vec<u8> {
        self.bytes
            .extend_from_slice(&self.held.to_le_bytes()[..self.n.div_ceil(8) as usize]);
        self.bytes
    }
}

struct BitReader<'a> {
    bytes: &'a [u8],
    held: u64,
    n: u32,
}

impl<'a> BitReader<'a> {
    fn new(bytes: &'a [u8]) -> Self {
        Self {
            bytes,
            held: 0,
            n: 0,
        }
    }

    /// The next `bits` (at most 32); none past the end.
    #[inline]
    fn get(&mut self, bits: u32) -> Option<u64> {
        if self.n < bits {
            self.fill(bits)?;
        }
        let v = self.held & ((1 << bits) - 1);
        self.held >>= bits;
        self.n -= bits;
        Some(v)
    }

    fn fill(&mut self, bits: u32) -> Option<()> {
        if let Some((word, rest)) = self.bytes.split_first_chunk::<4>()
            && self.n <= 32
        {
            self.held |= u64::from(u32::from_le_bytes(*word)) << self.n;
            self.n += 32;
            self.bytes = rest;
        }
        while self.n < bits {
            let (&byte, rest) = self.bytes.split_first()?;
            self.held |= u64::from(byte) << self.n;
            self.n += 8;
            self.bytes = rest;
        }
        Some(())
    }

    fn signed(&mut self, bits: u32) -> Option<i64> {
        let v = self.get(bits)?;
        Some((v << (64 - bits)) as i64 >> (64 - bits))
    }

    fn below(&mut self, most: u8) -> Option<u8> {
        Some(self.get(8 - most.leading_zeros())? as u8)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    /// Noise of about `size`, the same in both channels but for a tenth, through a gain as the phone does it.
    fn recorded(frames: usize, size: f64, gain: impl Fn(usize) -> i64) -> Vec<i32> {
        let mut x: u32 = 1;
        let mut noise = || {
            (0..6)
                .map(|_| {
                    x = x.wrapping_mul(1_664_525).wrapping_add(1_013_904_223);
                    f64::from(x >> 8) / f64::from(1 << 23) - 1.0
                })
                .sum::<f64>()
        };
        let mut low = 0.0;
        (0..frames)
            .flat_map(|t| {
                low = 0.9 * low + noise() * size;
                let g = gain(t);
                [low, low + 0.1 * size * noise()].map(|k| mic_gain::apply(k as i32, g))
            })
            .collect()
    }

    fn packed(samples: &[i32], channels: usize, bits: u8, first_frame: i64) -> usize {
        let packed = Encoder::default()
            .encode(samples, channels, bits, first_frame)
            .unwrap();
        assert_eq!(frames(&packed), Some(samples.len() / channels));
        let back = decode(&packed).unwrap();
        assert_eq!((back.channels, back.bits), (channels, bits));
        assert!(back.samples == samples, "differs");
        packed.len()
    }

    #[test]
    fn a_gain_is_undone() {
        let unit = f64::from(1 << 22);
        let held = (19.952_62 * unit) as i64;
        // Turned down over the blocks from frame 5,104 on (block starts are 16 frames before multiples of 256).
        let turned = |t: usize| held - 300 * (t.clamp(5104, 7664) - 5104) as i64;
        let samples = recorded(20_000, 300.0, turned);
        let with = packed(&samples, 2, 24, 0);
        // The same with the gain a third of a block off the phone's blocks isn't followed where it moves.
        let without = packed(&samples, 2, 24, 80);
        assert!(with < without, "{with} {without}");
        // About 9.5 bits a sample are the noise's own.
        assert!(with * 8 < samples.len() * 11, "{with}");
        // Any start.
        for first in [1, 255, 240, 241, 1_000_000_007] {
            packed(&samples[..4000], 2, 24, first);
        }
    }

    #[test]
    fn whatever_the_samples_they_come_back() {
        let full = 1 << 23;
        let mut x: u32 = 7;
        let mut wild: Vec<i32> = (0..6000)
            .map(|_| {
                x = x.wrapping_mul(1_664_525).wrapping_add(1_013_904_223);
                (x >> 8) as i32 - full
            })
            .collect();
        wild[500] = -full;
        wild[501] = full - 1;
        // Quiet with a click, silence, and a square wave at full scale.
        let mut click = vec![0; 6000];
        click[3001] = full - 1;
        click[3004] = -full;
        let square: Vec<i32> = (0..6000)
            .map(|i| if i / 50 % 2 == 0 { full - 1 } else { -full })
            .collect();
        for samples in [wild, click, vec![0; 6000], vec![-1; 6000], square] {
            for channels in [1, 2, 3, 6] {
                packed(&samples, channels, 24, 12_345);
            }
            packed(&samples[..12], 2, 24, 0);
            packed(&samples[..2], 2, 24, 0);
            packed(&samples[..1], 1, 24, 0);
        }
        let quiet: Vec<i32> = (0..8000).map(|i| (i * i) % 7 - 3).collect();
        packed(&quiet, 1, 16, 0);
    }

    #[test]
    fn damage_is_an_error_not_a_panic() {
        let samples = recorded(600, 300.0, |_| 19 << 22);
        let good = Encoder::default().encode(&samples, 2, 24, 0).unwrap();
        for at in 0..good.len() {
            let mut bad = good.clone();
            bad[at] ^= 0x55;
            let _ = decode(&bad);
        }
        for len in 0..good.len().min(400) {
            let _ = decode(&good[..len]);
        }
        assert_eq!(decode(&good[..good.len() / 2]), None);
    }

    #[test]
    fn the_tables_are_whole() {
        for shares in &tables().shares {
            let total: u32 = shares.iter().map(|s| u32::from(s.width)).sum();
            assert_eq!(total, 1 << TABLE_BITS);
            assert!(shares.iter().all(|s| s.width > 0));
        }
        // The same on every machine: a sum over them all.
        let sum = tables().shares.iter().flatten().fold(0u64, |h, s| {
            h.wrapping_mul(1_000_003).wrapping_add(u64::from(s.width))
        });
        assert_eq!(sum, 6_605_841_312_333_353_308);
    }
}
