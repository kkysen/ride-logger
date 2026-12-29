//! The train's velocity from the IMU alone between known moments, as inertial navigation does it:
//! the accelerometer is turned by the gyro into a frame that doesn't turn with the phone, gravity is taken out,
//! and what's left is summed into a velocity vector, whose length is the speed.
//!
//! There is no travel axis to learn or lose ([`crate::live_speed`] projects onto one): a curve turns the velocity
//! as it turns the train, and a phone turned in a hand turns neither. What drifts is gravity's direction,
//! by the gyro's leftover bias (about 0.0003 rad/s, so 1.5 degrees or 0.26 m/s^2 over a leg), and that is measured:
//! wherever the train stands, the velocity is zero and the accelerometer reads gravity.
//!
//! An extended Kalman filter over [`STEP_S`] steps, with state velocity, gravity (both in the carried frame),
//! and the gyro's bias (in the phone's frame), measured by:
//! - the train standing: zero velocity;
//! - GNSS speeds, where there are any: the velocity's length;
//! - gravity's strength, and that trains hardly go up or down: the velocity's vertical part.
//!
//! [`Strapdown::smoothed`] also runs it backward (modified Bryson-Frazier), so each leg is held by the stands at both ends.
//! A stand that isn't one (a lurch at speed) is found out by the rest: see `Strapdown::check_stands`.

use std::collections::VecDeque;

const N: usize = 9;
type Vector = [f64; N];
type Matrix = [[f64; N]; N];
type V3 = [f64; 3];

/// How long each step is (s): the IMU is summed over it at its own rate.
pub const STEP_S: f64 = 0.2;
const STEP_NS: i64 = 200_000_000;
/// A longer time between samples (s) is a gap: the velocity after it is unknown again.
const GAP_S: f64 = 0.1;
/// Live: how many steps' force gives the first gravity, how often a state is kept to run on from again and
/// how many of them (a stop is found up to 40 s late, its doors later), and the fewest steps let go of at once.
const START: usize = 20;
const KEEP_EVERY: usize = 25;
const KEEP_STATES: usize = 60;
const LET_GO: usize = 500;
/// The seconds [`still`] looks at, in steps, and the blocks (s) it averages the IMU over.
const STILL_STEPS: usize = 25;
const BLOCK_S: f64 = 0.02;
/// A speed is taken from the shaking once every this many steps.
const PACE_STEPS: usize = 5;
/// The phone stands still while [`still`] is over this, if for so many steps (4 s) it's over the next.
const STILL_ON: f64 = 1.0;
const STILL_SURE: f64 = 4.0;
const STILL_SURE_STEPS: usize = 20;
/// Or likely still, if it's over [`STILL_ON`] for this long (s): the rider getting up kept it from being sure
/// for 21 s at Philadelphia (Amtrak, Thu Dec 24, 1:42 pm, at 3:06 pm).
const STILL_LONG_NS: i64 = 15_000_000_000;
/// GNSS reads up to this (m/s) on a standing train, beyond its sigmas.
const MOVING_MPS: f64 = 2.0;
/// A stand less surprising (as a chi-squared) than this isn't checked against the rest of the ride.
const CHECKED: f64 = 9.0;
/// Slower than this (m/s), the state's velocity says nothing of which way the train goes.
const STILL_MPS: f64 = 1.0;
const STILL_SHARE: f64 = 1.0 / STILL_STEPS as f64;
/// How many steps (a second's) must stray from a stand's force for the train to have left.
const LEAVING: usize = 5;

/// A time the phone stood still, as on a standing train.
#[derive(Clone, Copy, Debug)]
pub struct Stillness {
    pub from_ns: i64,
    /// When it was still for long enough to tell.
    pub to_ns: i64,
    /// Whether it surely was, not only likely (see [`STILL_LONG_NS`]).
    pub sure: bool,
}

/// A stillness still going on.
#[derive(Clone, Copy, Debug)]
struct Stilling {
    from_ns: i64,
    sure_steps: usize,
    /// Whether it was already told of as likely.
    long: bool,
}

/// The filter's noises, in SI units.
#[derive(Clone, Copy, Debug)]
struct Tuning {
    /// Unmodeled acceleration (m/s^2 per sqrt(Hz)): the phone moving against the train.
    accel: f64,
    /// Gravity's wander (m/s^2 per sqrt(s)), and per radian the phone turns (the gyro's scale error).
    gravity: f64,
    turn: f64,
    /// The gyro bias's wander (rad/s per sqrt(s)), and how far from [`Tuning::gyro_bias`] it starts.
    bias_walk: f64,
    bias_sigma: f64,
    gyro_bias: [f64; 3],
    /// How fast a phone moves against a standing train (m/s).
    stand: f64,
    /// The same with the phone unsteady in a hand.
    unsteady: f64,
    /// Vertical speed: at a standstill (m/s), and as a share of the speed (the grade).
    vertical: f64,
    grade: f64,
    /// Gravity's strength, and its error (m/s^2) with the accelerometer's own.
    strength: f64,
    strength_sigma: f64,
    /// How fast trains go (m/s), known afresh every [`Tuning::usual_s`]: holds a run with no stand or GNSS
    /// for minutes to what's possible, and says next to nothing over a leg.
    usual: f64,
    usual_s: f64,
    /// How far off (m/s) the speed the shaking gives is, each time it's taken:
    /// more than it is once, as it's as wrong again for some 15 s.
    pace: f64,
    /// Over the fastest the train goes, how loosely (m/s) each step holds it to that.
    /// Tighter, some seconds at the most it goes made the filter so sure of that speed that it left out the next stop.
    over: f64,
    /// How much better the fit must get (as a chi-squared) for a stand to be dropped:
    /// much, as the filter is some 4 times too sure of its speeds.
    drop: f64,
    /// How far (m/s^2) the mean force over seconds may stray while the train stands.
    steady: f64,
    /// The same over one second, for the live speed to leave a stand.
    leaving: f64,
    /// Live, how surprising (in sigmas) a stand may be, how much more once confirmed,
    /// and for how still the phone was (per log ratio).
    live_surprise: f64,
    known: f64,
    live_still: f64,
    /// Offline, how much more a confirmed stand must cost (as a chi-squared) to be dropped.
    confirmed: f64,
    /// A stand nothing told of: at most this slow (m/s), plus this many sigmas, known at least this well,
    /// and for this many steps.
    find_speed: f64,
    find_sigmas: f64,
    find_sigma: f64,
    find_steps: f64,
    /// How much how still the phone is counts, and how much it must say for a stand to be looked for.
    still: f64,
    still_on: f64,
    /// The same offline, where the speed itself finds most (see `Strapdown::find_stands`).
    still_after: f64,
    still_most: f64,
    /// How much too sure the filter is of its speed live (in sigmas).
    doubt: f64,
}

impl Default for Tuning {
    fn default() -> Self {
        Self {
            accel: 0.03,
            gravity: 4e-3,
            turn: 0.004,
            bias_walk: 8e-6,
            bias_sigma: 2e-4,
            gyro_bias: [-2.4e-4, -2.4e-4, 0.0],
            stand: 0.3,
            unsteady: 2.0,
            vertical: 0.3,
            grade: 0.04,
            strength: 9.80,
            strength_sigma: 0.4,
            usual: 12.0,
            usual_s: 30.0,
            pace: 10.0,
            over: 60.0,
            drop: 160.0,
            steady: 0.22,
            leaving: 0.45,
            live_surprise: 4.4,
            known: 1.1,
            live_still: 1.8,
            confirmed: 30.0,
            find_speed: 1.5,
            find_sigmas: 1.0,
            find_sigma: 2.0,
            find_steps: 30.0,
            still: 1.0,
            still_on: 4.0,
            still_after: 5.0,
            still_most: 10.0,
            doubt: 3.0,
        }
    }
}

/// The IMU over one step: its end, the accelerometer's sum in the carried frame (m/s), the phone's attitude
/// at its start (phone to carried frame), how far the phone turned (rad), and whether samples were missing.
#[derive(Clone, Copy, Debug)]
struct Step {
    t_ns: i64,
    dt: f64,
    dv: V3,
    attitude: [f64; 4],
    turned: f64,
    gap: bool,
    /// How the phone shook in it, for [`still`].
    shake: Shake,
    /// How much likelier the last [`STILL_STEPS`] steps are of a standing train than a moving one (a log ratio).
    still: f64,
    /// How fast a train shaking as in the last [`STILL_STEPS`] steps goes (m/s), every [`PACE_STEPS`] steps.
    pace: Option<f64>,
    /// How much likelier those are of the rider on a train than waiting for one (a log ratio), as often.
    riding: Option<f64>,
}

/// What a step says of whether the train stood, as means over the step and variances of [`BLOCK_S`] means about them.
#[derive(Clone, Copy, Debug, Default)]
struct Shake {
    accel: f64,
    gyro: f64,
    /// The magnetic field (uT) in the carried frame, and the air pressure (hPa).
    mag: Option<V3>,
    hpa: Option<f64>,
}

/// The sums a [`Shake`] is made from.
#[derive(Clone, Copy, Debug, Default)]
struct Shaking {
    /// The block being summed: accelerometer, gyro, and time.
    block: (V3, V3, f64),
    accel: Spread,
    gyro: Spread,
    mag: (V3, f64),
    hpa: (f64, f64),
}

/// A vector's mean and mean square, as sums.
#[derive(Clone, Copy, Debug, Default)]
struct Spread {
    n: f64,
    sum: V3,
    squares: f64,
}

impl Spread {
    fn add(&mut self, v: V3) {
        self.n += 1.0;
        self.squares += v.iter().map(|x| x * x).sum::<f64>();
        for (a, b) in self.sum.iter_mut().zip(v) {
            *a += b;
        }
    }

    fn variance(&self) -> f64 {
        let n = self.n.max(1.0);
        (self.squares / n - self.sum.iter().map(|x| (x / n).powi(2)).sum::<f64>()).max(0.0)
    }
}

impl Shaking {
    fn on_imu(&mut self, a: V3, w: V3, dt: f64) {
        for i in 0..3 {
            self.block.0[i] += a[i] * dt;
            self.block.1[i] += w[i] * dt;
        }
        self.block.2 += dt;
        if self.block.2 >= BLOCK_S * 0.99 {
            let (a, w, s) = std::mem::take(&mut self.block);
            self.accel.add(a.map(|x| x / s));
            self.gyro.add(w.map(|x| x / s));
        }
    }

    fn end(&mut self) -> Shake {
        let s = std::mem::take(self);
        Shake {
            accel: s.accel.variance(),
            gyro: s.gyro.variance(),
            mag: (s.mag.1 > 0.0).then(|| s.mag.0.map(|x| x / s.mag.1)),
            hpa: (s.hpa.1 > 0.0).then_some(s.hpa.0 / s.hpa.1),
        }
    }
}

/// One IMU sample.
#[derive(Clone, Copy, Debug)]
pub enum Sample {
    Accel(V3),
    Gyro(V3),
}

/// A time the train stood, as found by a stop, its doors, or a quiet phone.
#[derive(Clone, Copy, Debug, PartialEq)]
struct Stand {
    from_ns: i64,
    to_ns: i64,
    /// Whether it was dropped: the rest of the ride says the train was moving.
    dropped: bool,
    /// Whether doors closing, a departure, or walking off said so too.
    confirmed: bool,
    /// Whether the phone was steady in it: else it's hardly gravity that the accelerometer reads.
    steady: bool,
    /// How much of a surprise it was (see [`surprise`]).
    surprise: f64,
    /// How much likelier how still it was is of a standing train (a log ratio).
    evidence: f64,
}

impl Stand {
    fn new(from_ns: i64, to_ns: i64) -> Self {
        Self {
            from_ns,
            to_ns,
            dropped: false,
            confirmed: false,
            steady: true,
            surprise: 0.0,
            evidence: 0.0,
        }
    }

    /// The most surprising (as a chi-squared) it may be: more the stiller the phone was in it, by a logistic fit
    /// to the stands found on the rides, against the smoothed speeds (`data/work/i64/standfit.py`).
    fn allowed(&self, g: &Tuning) -> f64 {
        let known = if self.confirmed { g.known } else { 0.0 };
        (g.live_surprise + known + g.live_still * self.evidence.clamp(-10.0, 10.0))
            .max(1.0)
            .powi(2)
    }
}

/// A speed measured by something else at a time: the speed and its sigma (m/s).
#[derive(Clone, Copy, Debug)]
struct Speed {
    t_ns: i64,
    mps: f64,
    sigma: f64,
    sure: bool,
}

impl Speed {
    /// Whether it's GNSS reading well over what it does on a standing train.
    fn moving(&self) -> bool {
        self.sure && self.mps > MOVING_MPS + 3.0 * self.sigma
    }
}

/// A speed the filter found.
#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Velocity {
    pub t_ns: i64,
    pub speed_mps: f64,
    pub sigma_mps: f64,
}

#[derive(Clone, Debug)]
struct State {
    x: Vector,
    p: Matrix,
}

/// One scalar measurement as it was used, for the backward pass.
#[derive(Clone, Copy)]
struct Used {
    h: Vector,
    gain: Vector,
    innovation: f64,
    variance: f64,
}

/// What a forward run keeps of a step for the backward pass.
struct Kept {
    /// The state after the prediction, before the measurements.
    predicted: State,
    transition: Matrix,
    used: Vec<Used>,
}

#[derive(Clone, Debug, Default)]
pub struct Strapdown {
    tuning: Tuning,
    omega: V3,
    attitude: Option<[f64; 4]>,
    last_ns: i64,
    /// The step being summed.
    partial: Option<Step>,
    partial_from_ns: i64,
    shaking: Shaking,
    steps: VecDeque<Step>,
    /// How many steps have been let go (see [`Self::keep_since`]), and the state before the first kept.
    let_go: usize,
    first: Option<State>,
    speeds: VecDeque<Speed>,
    /// The fastest the train goes (m/s), where that's known.
    max_mps: Option<f64>,
    live: Live,
    /// Times the phone stood still (see [`Self::stillnesses`]), and the one still going on:
    /// since when, and how many steps were surely still.
    stillnesses: VecDeque<Stillness>,
    stilling: Option<Stilling>,
}

/// The filter as of the latest step, for the live speed.
#[derive(Clone, Debug, Default)]
struct Live {
    /// The state after the latest step.
    state: Option<State>,
    /// States before some of the last steps (by their number since the ride's start), to run on from
    /// when something from a while ago comes in.
    kept: VecDeque<(usize, State)>,
    stands: Vec<Stand>,
    /// The mean force over the last stand, while the train still stands in it.
    standing: Option<V3>,
}

impl Strapdown {
    pub fn on_gyro(&mut self, w: V3) {
        self.omega = w;
    }

    pub fn on_accel(&mut self, t_ns: i64, a: V3) {
        let attitude = *self.attitude.get_or_insert([1.0, 0.0, 0.0, 0.0]);
        if self.last_ns == 0 || t_ns <= self.last_ns {
            self.last_ns = self.last_ns.max(t_ns);
            return;
        }
        let dt = (t_ns - self.last_ns) as f64 * 1e-9;
        let turned = norm3(self.omega) * dt.min(GAP_S);
        let next = turn(attitude, self.omega, dt.min(GAP_S));
        let from_ns = self.last_ns;
        self.last_ns = t_ns;
        self.attitude = Some(next);
        if dt > GAP_S {
            // End the step summed so far, and stand the gap in for one of its own.
            self.end_step(from_ns);
            self.push(Step {
                t_ns,
                dt,
                dv: [0.0; 3],
                attitude,
                turned,
                gap: true,
                shake: Shake::default(),
                still: 0.0,
                pace: None,
                riding: None,
            });
            return;
        }
        let step = self.partial.get_or_insert_with(|| {
            self.partial_from_ns = from_ns;
            Step {
                t_ns,
                dt: 0.0,
                dv: [0.0; 3],
                attitude,
                turned: 0.0,
                gap: false,
                shake: Shake::default(),
                still: 0.0,
                pace: None,
                riding: None,
            }
        });
        let carried = rotate(next, a);
        for (s, x) in step.dv.iter_mut().zip(carried) {
            *s += x * dt;
        }
        step.dt += dt;
        step.turned += turned;
        step.t_ns = t_ns;
        self.shaking.on_imu(carried, self.omega, dt);
        if t_ns - self.partial_from_ns >= STEP_NS {
            self.end_step(t_ns);
        }
    }

    /// The magnetic field (uT, in the phone's frame): it changes along the track, as steel and currents pass.
    pub fn on_mag(&mut self, b: V3) {
        if let Some(q) = self.attitude {
            let (sum, n) = &mut self.shaking.mag;
            for (a, b) in sum.iter_mut().zip(rotate(q, b)) {
                *a += b;
            }
            *n += 1.0;
        }
    }

    /// The air pressure (hPa): a train moving in a tunnel pushes the air.
    pub fn on_pressure(&mut self, hpa: f64) {
        self.shaking.hpa.0 += hpa;
        self.shaking.hpa.1 += 1.0;
    }

    /// How much likelier the rider was on a train than waiting for one from `from` to `to` (a log ratio),
    /// if the sensors say for most of it: a hand and steps shake the phone more than a train does,
    /// and the magnetic field changes less.
    pub fn riding(&self, from: i64, to: i64) -> Option<f64> {
        let a = self.steps.partition_point(|s| s.t_ns < from);
        let b = self.steps.partition_point(|s| s.t_ns <= to);
        let (n, sum) = self
            .steps
            .range(a..b.max(a))
            .filter_map(|s| s.riding)
            .fold((0, 0.0), |(n, sum), x| (n + 1, sum + x));
        let all = (b.max(a) - a) / PACE_STEPS;
        (n > 0 && n * 10 >= all * 6).then_some(sum / n as f64)
    }

    /// The rider took steps from `from_ns` on: it's they who shook the phone since, not a train.
    pub fn on_steps(&mut self, from_ns: i64) {
        let from = self.steps.partition_point(|s| s.t_ns <= from_ns);
        for step in self.steps.range_mut(from..) {
            step.pace = None;
        }
    }

    /// The fastest the train goes from now on, if there's a limit.
    pub fn set_max_speed(&mut self, max_mps: Option<f64>) {
        self.max_mps = max_mps;
    }

    fn end_step(&mut self, t_ns: i64) {
        if let Some(mut step) = self.partial.take() {
            step.t_ns = t_ns;
            step.shake = self.shaking.end();
            self.push(step);
        }
    }

    fn push(&mut self, step: Step) {
        self.steps.push_back(step);
        let n = self.steps.len();
        if n >= STILL_STEPS {
            let (still, moving) = still(self.steps.range(n - STILL_STEPS..));
            self.steps[n - 1].still = still;
            if (self.let_go + n).is_multiple_of(PACE_STEPS) {
                self.steps[n - 1].pace = moving.map(|m| m.0);
                self.steps[n - 1].riding = moving.map(|m| m.1);
            }
            self.follow_stillness();
        }
        self.advance();
    }

    fn follow_stillness(&mut self) {
        let n = self.steps.len();
        let (step, first) = (self.steps[n - 1], self.steps[n - STILL_STEPS]);
        if step.still > STILL_ON {
            let from = first.t_ns - (first.dt * 1e9) as i64;
            let mut stilling = self.stilling.unwrap_or(Stilling {
                from_ns: from,
                sure_steps: 0,
                long: false,
            });
            let sure = step.still >= STILL_SURE;
            stilling.sure_steps += usize::from(sure);
            let surely = sure && stilling.sure_steps == STILL_SURE_STEPS;
            let long = !stilling.long
                && stilling.sure_steps < STILL_SURE_STEPS
                && step.t_ns - stilling.from_ns >= STILL_LONG_NS;
            stilling.long |= long;
            self.stilling = Some(stilling);
            if surely || long {
                // The first window can hold the end of the braking: it stood from when the force settled.
                let mut stand = Stand::new(stilling.from_ns, step.t_ns);
                self.trim(&mut stand);
                self.stillnesses.push_back(Stillness {
                    from_ns: stand.from_ns,
                    to_ns: step.t_ns,
                    sure: surely,
                });
            }
        } else {
            self.stilling = None;
        }
    }

    /// The times the phone stood still as on a standing train, from the first not yet taken:
    /// since when, and when that was sure, or likely (one likely can come again as sure).
    pub fn stillnesses(&self) -> &VecDeque<Stillness> {
        &self.stillnesses
    }

    /// Takes the first of [`Self::stillnesses`].
    pub fn next_stillness(&mut self) {
        self.stillnesses.pop_front();
    }

    /// The most [`still`] over the windows ending from `from` to `to`, if there are any.
    pub fn stillest(&self, from: i64, to: i64) -> Option<f64> {
        let a = self.steps.partition_point(|s| s.t_ns < from);
        let b = self.steps.partition_point(|s| s.t_ns <= to);
        self.steps
            .range(a..b.max(a))
            .map(|s| s.still)
            .reduce(f64::max)
    }

    /// A speed measured at `t_ns`, by GNSS, say.
    pub fn on_speed(&mut self, t_ns: i64, mps: f64, sigma: f64) {
        self.measured(Speed {
            t_ns,
            mps,
            sigma,
            sure: true,
        });
    }

    /// A speed that's only likely (the rider's own steps, or the phone's guess with no satellites):
    /// left out where the filter knows better.
    pub fn on_likely_speed(&mut self, t_ns: i64, mps: f64, sigma: f64) {
        self.measured(Speed {
            t_ns,
            mps,
            sigma,
            sure: false,
        });
    }

    /// [`Self::on_likely_speed`] at each of some times, in order, running the filter on again only once.
    pub fn on_likely_speeds(&mut self, times: &[i64], mps: f64, sigma: f64) {
        for &t_ns in times {
            let at = self.speeds.partition_point(|s| s.t_ns <= t_ns);
            self.speeds.insert(
                at,
                Speed {
                    t_ns,
                    mps,
                    sigma,
                    sure: false,
                },
            );
        }
        if let Some(&first) = times.first() {
            self.rerun(first);
        }
    }

    fn measured(&mut self, speed: Speed) {
        let at = self.speeds.partition_point(|s| s.t_ns <= speed.t_ns);
        self.speeds.insert(at, speed);
        // GNSS well over what a standing train's reads: it isn't standing.
        if speed.moving()
            && let Some(s) = self.live.stands.last_mut()
            && !s.dropped
            && speed.t_ns >= s.from_ns
            && speed.t_ns <= s.to_ns + STEP_NS * i64::from(self.live.standing.is_some())
        {
            s.dropped = true;
            s.surprise = f64::INFINITY;
            let from = s.from_ns;
            self.rerun(from);
        }
        if self.steps.back().is_some_and(|s| s.t_ns > speed.t_ns) {
            self.rerun(speed.t_ns);
        }
    }

    /// Lets go of what's before `t_ns`, but for the state then.
    pub fn keep_since(&mut self, t_ns: i64) {
        let n = self.steps.partition_point(|s| s.t_ns < t_ns);
        if n < LET_GO {
            return;
        }
        let from = self.first.clone().unwrap_or_else(|| self.start(0));
        let state = self.forward(from, 0..n, &self.live.stands, &mut 0.0, |_, _| {});
        self.first = Some(state);
        self.steps.drain(..n);
        self.let_go += n;
        let from = self.speeds.partition_point(|s| s.t_ns < t_ns);
        self.speeds.drain(..from);
        self.live.stands.retain(|s| s.to_ns >= t_ns);
    }

    /// The filter carried on through the latest step, live.
    fn advance(&mut self) {
        let k = self.steps.len() - 1;
        let state = match self.live.state.take() {
            Some(s) => s,
            // The first seconds only give gravity.
            None if self.steps.len() < START => return,
            None => self.start(0),
        };
        let number = self.let_go + k;
        if number.is_multiple_of(KEEP_EVERY) {
            self.live.kept.push_back((number, state.clone()));
            while self.live.kept.len() > KEEP_STATES {
                self.live.kept.pop_front();
            }
        }
        self.live.state = Some(state.clone());
        self.follow_stand(k);
        // Following it may have run the filter on again, up to this step.
        let state = self.live.state.take().unwrap_or(state);
        let state = self.forward(state, k..k + 1, &self.live.stands, &mut 0.0, |_, _| {});
        self.live.state = Some(state);
        if k.is_multiple_of(5) {
            self.find_still_stand(k);
            if self.live.standing.is_none() {
                self.find_live_stand(k);
            }
        }
    }

    /// Whether the train still stands in the last stand at step `k`: until the force over the last second
    /// strays from the stand's, and then it left as that second began.
    fn follow_stand(&mut self, k: usize) {
        let Some(mean) = self.live.standing.as_mut() else {
            return;
        };
        let step = self.steps[k];
        for (a, b) in mean.iter_mut().zip(step.dv) {
            *a += (b / step.dt.max(1e-3) - *a) * 0.025;
        }
        let mean = *mean;
        let last = self.mean(k.saturating_sub(LEAVING - 1), LEAVING);
        let off = norm3(std::array::from_fn(|i| last[i] - mean[i]));
        let g = self.tuning;
        let Some(stand) = self.live.stands.last_mut() else {
            self.live.standing = None;
            return;
        };
        if off < g.leaving && !step.gap {
            stand.to_ns = step.t_ns;
            if step.t_ns - stand.from_ns >= STILL_STEPS as i64 * STEP_NS {
                stand.evidence += self.steps[k].still * STILL_SHARE;
            }
            // Still for longer than a moving train would be, it stands after all; or not still, it doesn't.
            let dropped = stand.surprise > stand.allowed(&g);
            if stand.dropped != dropped {
                stand.dropped = dropped;
                let from = stand.from_ns;
                self.rerun_to(from, k);
            }
            return;
        }
        let left = self.steps[k.saturating_sub(LEAVING)].t_ns;
        stand.to_ns = left.max(stand.from_ns);
        let dropped = stand.dropped;
        self.live.standing = None;
        if !dropped {
            self.rerun_to(left, k);
        }
    }

    /// A stand nothing told of yet: the phone is stiller than on a moving train.
    fn find_still_stand(&mut self, k: usize) {
        if k + 1 < STILL_STEPS || self.steps[k].still < self.tuning.still_on {
            return;
        }
        let first = self.steps[k + 1 - STILL_STEPS];
        let from = first.t_ns - (first.dt * 1e9) as i64;
        if let Some(last) = self.live.stands.last()
            && last.to_ns > from
        {
            if !last.dropped || last.evidence > 0.0 {
                return;
            }
            self.live.stands.pop();
            self.live.standing = None;
        }
        self.on_stand(from, self.steps[k].t_ns, false);
    }

    /// The log ratio of how still steps `from..to` were (see [`still`]), each window after the first counting
    /// for the share of it that's new.
    fn evidence(&self, from: usize, to: usize) -> f64 {
        let to = to.min(self.steps.len());
        let first = from + STILL_STEPS - 1;
        if first >= to {
            // Shorter than a window: the one it's in the middle of.
            let last = (from + to + STILL_STEPS) / 2;
            return self
                .steps
                .get(last.min(self.steps.len()).saturating_sub(1))
                .map_or(0.0, |s| s.still);
        }
        let more = self.steps.range(first + 1..to).map(|s| s.still);
        self.steps[first].still + more.sum::<f64>() * STILL_SHARE
    }

    fn evidence_of(&self, s: &Stand) -> f64 {
        let a = self.steps.partition_point(|x| x.t_ns <= s.from_ns);
        let b = self.steps.partition_point(|x| x.t_ns <= s.to_ns);
        self.evidence(a, b)
    }

    /// A stand nothing told of yet: slow for its sigma, and steady for the last seconds.
    fn find_live_stand(&mut self, k: usize) {
        let n = self.tuning.find_steps as usize;
        let g = &self.tuning;
        let Some(state) = &self.live.state else {
            return;
        };
        let v = velocity(0, &state.x, &state.p);
        if k < n
            || v.sigma_mps > g.find_sigma
            || v.speed_mps > g.find_speed + g.find_sigmas * v.sigma_mps
        {
            return;
        }
        if let Some((a, b)) = self.steady(k + 1 - n, k + 1)
            && b - a == n
        {
            let from = self.steps[a].t_ns - (self.steps[a].dt * 1e9) as i64;
            self.on_stand(from, self.steps[k].t_ns, false);
        }
    }

    /// Runs the live filter again from before `t_ns` through step `k - 1`.
    fn rerun_to(&mut self, t_ns: i64, k: usize) {
        let at = self.let_go + self.steps.partition_point(|s| s.t_ns < t_ns);
        while self.live.kept.len() > 1 && self.live.kept.back().is_some_and(|x| x.0 > at) {
            self.live.kept.pop_back();
        }
        let Some((number, state)) = self.live.kept.back().cloned() else {
            return;
        };
        let Some(from) = number.checked_sub(self.let_go) else {
            return;
        };
        let mut kept = Vec::new();
        let state = self.forward(state, from..k, &self.live.stands, &mut 0.0, |i, s| {
            if (self.let_go + i + 1).is_multiple_of(KEEP_EVERY) && i + 1 < k {
                kept.push((self.let_go + i + 1, s.clone()));
            }
        });
        self.live.kept.extend(kept);
        self.live.state = Some(state);
    }

    fn rerun(&mut self, t_ns: i64) {
        if self.live.state.is_some() {
            self.rerun_to(t_ns, self.steps.len());
        }
    }

    /// The train stood from `from_ns` to `to_ns`, as found now, for the live speed; `confirmed` by more than
    /// how the train moved. Left out while the filter is surer it was moving (see [`Stand::allowed`]).
    pub fn on_stand(&mut self, from_ns: i64, to_ns: i64, confirmed: bool) {
        if self.live.state.is_none() {
            return;
        }
        // Part of one known: the same stand, found again (its doors closing, say).
        let known = self
            .live
            .stands
            .iter()
            .position(|s| s.from_ns <= to_ns && s.to_ns >= from_ns);
        let at = if let Some(i) = known {
            let s = &mut self.live.stands[i];
            if s.confirmed || !confirmed && !s.dropped {
                return;
            }
            s.confirmed |= confirmed;
            i
        } else {
            let mut stand = Stand::new(from_ns, to_ns);
            stand.confirmed = confirmed;
            self.trim(&mut stand);
            if !self.cut_by_gnss(&mut stand, confirmed) {
                return;
            }
            let at = self
                .live
                .stands
                .partition_point(|s| s.from_ns <= stand.from_ns);
            self.live.stands.insert(at, stand);
            if at + 1 == self.live.stands.len() {
                // It's this one the train may stand in now, not the one before.
                self.live.standing = None;
                if stand.steady {
                    self.catch_up();
                }
            }
            at
        };
        self.decide(at);
    }

    /// Whether the train still stands in the stand just found, some seconds late.
    fn catch_up(&mut self) {
        let stand = self.live.stands.last().expect("just found");
        let a = self.steps.partition_point(|s| s.t_ns <= stand.from_ns);
        let mut b = self.steps.partition_point(|s| s.t_ns <= stand.to_ns);
        let mut mean = self.mean(a, b.saturating_sub(a).max(1));
        self.live.standing = None;
        while b < self.steps.len() {
            let last = self.mean(b.saturating_sub(LEAVING - 1), LEAVING);
            if self.steps[b].gap
                || norm3(std::array::from_fn(|i| last[i] - mean[i])) >= self.tuning.leaving
            {
                return;
            }
            for (a, b) in mean.iter_mut().zip(self.mean(b, 1)) {
                *a += (b - *a) * 0.025;
            }
            b += 1;
        }
        if let (Some(stand), Some(last)) = (self.live.stands.last_mut(), self.steps.back()) {
            stand.to_ns = last.t_ns;
            self.live.standing = Some(mean);
        }
    }

    /// Takes or drops the live stand numbered `at`, and runs the filter on again.
    /// A confirmed one that surprises puts those before it in question: one of them may be what wasn't a stand.
    fn decide(&mut self, at: usize) {
        let from_ns = self.live.stands[at].from_ns;
        let k = self.steps.partition_point(|s| s.t_ns <= from_ns);
        let Some((from, state)) = self.kept_before(self.let_go + k) else {
            self.live.stands[at].dropped = true;
            return;
        };
        let state = self.forward(
            state,
            from..k.max(from),
            &self.live.stands,
            &mut 0.0,
            |_, _| {},
        );
        let g = self.tuning;
        let evidence = self.evidence_of(&self.live.stands[at]);
        let stand = &mut self.live.stands[at];
        stand.evidence = evidence;
        stand.surprise = surprise(&state, g.stand) / g.doubt.powi(2);
        stand.dropped = stand.surprise > stand.allowed(&g);
        if stand.confirmed && stand.surprise > 9.0 {
            let Some((from, state)) = self.kept_before(0) else {
                return;
            };
            let mut stands = std::mem::take(&mut self.live.stands);
            self.check_from(&mut stands, from, state);
            self.live.stands = stands;
            let first = self.steps[from].t_ns;
            self.rerun(first);
        } else if !stand.dropped {
            self.rerun(from_ns);
        }
    }

    /// The latest state kept before step `number` (since the ride's start), or the earliest kept,
    /// and which step it's before.
    fn kept_before(&self, number: usize) -> Option<(usize, State)> {
        let i = self.live.kept.partition_point(|x| x.0 <= number);
        let from = self.live.kept.partition_point(|x| x.0 < self.let_go);
        let (n, s) = self.live.kept.get(i.saturating_sub(1).max(from))?;
        Some((n - self.let_go, s.clone()))
    }

    /// When the first step kept ends.
    pub fn first_ns(&self) -> Option<i64> {
        self.steps.front().map(|s| s.t_ns)
    }

    /// The live speed as of the latest step.
    pub fn speed(&self) -> Option<Velocity> {
        let s = self.live.state.as_ref()?;
        Some(velocity(self.steps.back()?.t_ns, &s.x, &s.p))
    }

    /// [`Self::speed`] carried on through `samples` after the latest step, in time order.
    pub fn speed_after(&self, samples: impl Iterator<Item = (i64, Sample)>) -> Option<Velocity> {
        let state = self.live.state.as_ref()?;
        let mut omega = self.omega;
        let mut attitude = self.attitude?;
        let mut last_ns = self.last_ns;
        let mut step = self.partial.unwrap_or(Step {
            t_ns: last_ns,
            dt: 0.0,
            dv: [0.0; 3],
            attitude,
            turned: 0.0,
            gap: false,
            shake: Shake::default(),
            still: 0.0,
            pace: None,
            riding: None,
        });
        for (t_ns, sample) in samples {
            match sample {
                Sample::Gyro(w) => omega = w,
                Sample::Accel(a) => {
                    let dt = ((t_ns - last_ns) as f64 * 1e-9).clamp(0.0, GAP_S);
                    attitude = turn(attitude, omega, dt);
                    for (s, x) in step.dv.iter_mut().zip(rotate(attitude, a)) {
                        *s += x * dt;
                    }
                    step.dt += dt;
                    step.t_ns = t_ns;
                    last_ns = last_ns.max(t_ns);
                }
            }
        }
        let after = if step.dt > 0.0 {
            self.predict(state, &step).0
        } else {
            state.clone()
        };
        Some(velocity(step.t_ns, &after.x, &after.p))
    }

    /// The acceleration along the track over the last second (m/s^2, negative when braking).
    pub fn accel_mps2(&self) -> Option<f64> {
        let s = self.live.state.as_ref()?;
        let speed = norm3([s.x[0], s.x[1], s.x[2]]);
        if self.standing() || speed < 0.1 {
            return Some(0.0);
        }
        let force = self.mean(self.steps.len().saturating_sub(LEAVING), LEAVING);
        Some(
            (0..3)
                .map(|i| (force[i] - s.x[3 + i]) * s.x[i] / speed)
                .sum(),
        )
    }

    /// Whether the train stands now, as far as the live filter knows.
    pub fn standing(&self) -> bool {
        self.live.standing.is_some()
    }

    /// The speeds over the steps kept, from everything before and after each, the train having stood in `stands`
    /// (from, to), as far as the rest agrees.
    pub fn smoothed(&self, stands: &[(i64, i64)]) -> Vec<Velocity> {
        let mut stands: Vec<Stand> = stands
            .iter()
            .map(|&(from_ns, to_ns)| Stand::new(from_ns, to_ns))
            .collect();
        for s in &mut stands {
            self.trim(s);
        }
        stands.retain_mut(|s| self.cut_by_gnss(s, true));
        stands.sort_by_key(|s| s.from_ns);
        self.find_still_stands(&mut stands);
        self.check_stands(&mut stands);
        self.find_stands(&mut stands);
        self.smooth(&stands)
    }

    /// [`Self::smoothed`] over only the last steps, from the earliest state kept for the live speed:
    /// the same few minutes however long the ride, and however much of it is kept.
    pub fn smoothed_lately(&self, stands: &[(i64, i64)]) -> Vec<Velocity> {
        let Some((from, state)) = self.kept_before(0) else {
            return Vec::new();
        };
        let Some(first) = self.steps.get(from) else {
            return Vec::new();
        };
        let since = self.speeds.partition_point(|s| s.t_ns < first.t_ns);
        let stands: Vec<_> = stands
            .iter()
            .copied()
            .filter(|s| s.1 >= first.t_ns)
            .collect();
        Strapdown {
            tuning: self.tuning,
            steps: self.steps.range(from..).copied().collect(),
            let_go: self.let_go + from,
            first: Some(state),
            speeds: self.speeds.range(since..).copied().collect(),
            max_mps: self.max_mps,
            ..Strapdown::default()
        }
        .smoothed(&stands)
    }

    fn start(&self, at: usize) -> State {
        if at == 0
            && let Some(s) = &self.first
        {
            return s.clone();
        }
        let g = &self.tuning;
        let mut x = [0.0; N];
        // The first seconds' mean: the phone may be moving, so only a start.
        let (mut sum, mut s) = ([0.0; 3], 0.0);
        for step in self.steps.iter().skip(at).take(20).filter(|x| !x.gap) {
            for (a, b) in sum.iter_mut().zip(step.dv) {
                *a += b;
            }
            s += step.dt;
        }
        for (a, b) in x[3..6].iter_mut().zip(sum) {
            *a = b / s.max(1e-3);
        }
        x[6..].copy_from_slice(&g.gyro_bias);
        let mut p = [[0.0; N]; N];
        for i in 0..3 {
            p[i][i] = 4.0;
            p[i + 3][i + 3] = 0.25;
            p[i + 6][i + 6] = g.bias_sigma * g.bias_sigma;
        }
        State { x, p }
    }

    /// The state carried over a step, and the transition's Jacobian.
    fn predict(&self, s: &State, step: &Step) -> (State, Matrix) {
        let g = &self.tuning;
        let dt = step.dt;
        let r = matrix(step.attitude);
        let bias: V3 = std::array::from_fn(|i| (0..3).map(|j| r[i][j] * s.x[6 + j]).sum());
        let v: V3 = [s.x[0], s.x[1], s.x[2]];
        let up: V3 = [s.x[3], s.x[4], s.x[5]];
        let (cv, cg) = (cross(bias, v), cross(bias, up));
        let mut x = s.x;
        for i in 0..3 {
            x[i] += cv[i] * dt
                + if step.gap {
                    0.0
                } else {
                    step.dv[i] - up[i] * dt
                };
            x[3 + i] += cg[i] * dt;
        }
        let mut f = [[0.0; N]; N];
        for (i, row) in f.iter_mut().enumerate() {
            row[i] = 1.0;
        }
        let w = skew(bias);
        let (sv, sg) = (skew(v), skew(up));
        for i in 0..3 {
            if !step.gap {
                f[i][3 + i] = -dt;
            }
            for j in 0..3 {
                f[i][j] += w[i][j] * dt;
                f[3 + i][3 + j] += w[i][j] * dt;
                f[i][6 + j] = -(0..3).map(|k| sv[i][k] * r[k][j]).sum::<f64>() * dt;
                f[3 + i][6 + j] = -(0..3).map(|k| sg[i][k] * r[k][j]).sum::<f64>() * dt;
            }
        }
        let mut p = sandwich(&f, &s.p);
        let shake = if step.gap { 3.0 * dt } else { g.accel };
        let tilt = g.turn * g.strength * step.turned;
        for i in 0..3 {
            p[i][i] += shake * shake * dt.max(if step.gap { 1.0 } else { 0.0 });
            p[3 + i][3 + i] += g.gravity * g.gravity * dt + tilt * tilt;
            p[6 + i][6 + i] += g.bias_walk * g.bias_walk * dt;
        }
        (State { x, p }, f)
    }

    /// Measures the state by what's known at a step, adding each measurement's misfit to `cost`.
    fn measure(
        &self,
        s: &mut State,
        standing: Option<f64>,
        pace: Option<f64>,
        speeds: std::ops::Range<usize>,
        cost: &mut f64,
        mut used: Option<&mut Vec<Used>>,
    ) {
        let g = &self.tuning;
        let mut one = |s: &mut State, h: Vector, innovation: f64, r: f64| {
            let ph: Vector = std::array::from_fn(|i| dot(&s.p[i], &h));
            let variance = dot(&h, &ph) + r;
            let gain = ph.map(|x| x / variance);
            for (x, k) in s.x.iter_mut().zip(gain) {
                *x += k * innovation;
            }
            for i in 0..N {
                for j in 0..N {
                    s.p[i][j] -= gain[i] * ph[j];
                }
            }
            // What it surprised by, and what it cost to say: nothing for a measurement that couldn't miss.
            *cost += innovation * innovation / variance + (variance / r).ln();
            if let Some(u) = used.as_deref_mut() {
                u.push(Used {
                    h,
                    gain,
                    innovation,
                    variance,
                });
            }
        };
        if let Some(stand) = standing {
            for i in 0..3 {
                let mut h = [0.0; N];
                h[i] = 1.0;
                let y = -s.x[i];
                one(s, h, y, stand * stand);
            }
        }
        let up = [s.x[3], s.x[4], s.x[5]];
        let strength = norm3(up).max(1e-3);
        let mut h = [0.0; N];
        for i in 0..3 {
            h[3 + i] = up[i] / strength;
        }
        one(
            s,
            h,
            g.strength - strength,
            g.strength_sigma * g.strength_sigma,
        );
        if standing.is_none() {
            let v = [s.x[0], s.x[1], s.x[2]];
            let mut h = [0.0; N];
            for i in 0..3 {
                h[i] = up[i] / strength;
            }
            let vertical = dot(&h, &s.x);
            let slope = g.grade * norm3(v);
            // Steps are far from independent in this (a grade lasts), so each counts for a tenth.
            one(
                s,
                h,
                -vertical,
                (g.vertical * g.vertical + slope * slope) * 10.0,
            );
            for i in 0..3 {
                let mut h = [0.0; N];
                h[i] = 1.0;
                let y = -s.x[i];
                one(s, h, y, g.usual * g.usual * g.usual_s / STEP_S);
            }
        }
        let v = norm3([s.x[0], s.x[1], s.x[2]]);
        if let Some(pace) =
            pace.filter(|_| standing.is_none() && v >= STILL_MPS && self.max_mps.is_some())
        {
            let mut h = [0.0; N];
            for i in 0..3 {
                h[i] = s.x[i] / v;
            }
            one(s, h, pace - v, g.pace * g.pace);
        }
        let v = norm3([s.x[0], s.x[1], s.x[2]]);
        if let Some(max) = self.max_mps.filter(|&m| v > m) {
            let mut h = [0.0; N];
            for i in 0..3 {
                h[i] = s.x[i] / v;
            }
            one(s, h, max - v, g.over * g.over);
        }
        for m in self.speeds.range(speeds) {
            let v = norm3([s.x[0], s.x[1], s.x[2]]);
            // The filter is too sure of itself: drifted to 30 mph, it kept turning down the rider's own steps.
            if !m.sure && differs(s, m.mps, m.sigma) > CHECKED * g.doubt * g.doubt {
                continue;
            }
            if v >= STILL_MPS || m.moving() {
                // Which way it moves may not be known yet (see [`Self::unsure`]): then any level way will do.
                let way = if v >= STILL_MPS {
                    [s.x[0] / v, s.x[1] / v, s.x[2] / v]
                } else {
                    level([s.x[3], s.x[4], s.x[5]])
                };
                let mut h = [0.0; N];
                h[..3].copy_from_slice(&way);
                let v = dot(&h, &s.x);
                one(s, h, m.mps - v, m.sigma * m.sigma);
            } else if m.mps < 1.0 {
                for i in 0..3 {
                    let mut h = [0.0; N];
                    h[i] = 1.0;
                    let y = -s.x[i];
                    one(s, h, y, m.sigma * m.sigma + 1.0);
                }
            }
        }
    }

    /// How still the phone was (m/s) if the train stood through step `k`, and the speeds measured in it.
    fn known(&self, k: usize, stands: &[Stand]) -> (Option<f64>, std::ops::Range<usize>) {
        let step = &self.steps[k];
        let from = step.t_ns - (step.dt * 1e9) as i64;
        // Sorted by start; dwells hardly overlap, so the last few that started by now are enough.
        let i = stands.partition_point(|s| s.from_ns <= from);
        let standing = stands[i.saturating_sub(4)..i]
            .iter()
            .filter(|s| !s.dropped && s.to_ns >= step.t_ns)
            .map(|s| {
                if s.steady {
                    self.tuning.stand
                } else {
                    self.tuning.unsteady
                }
            })
            .reduce(f64::min);
        let a = self.speeds.partition_point(|s| s.t_ns <= from);
        let b = self.speeds.partition_point(|s| s.t_ns <= step.t_ns);
        (standing, a..b.max(a))
    }

    /// Makes the state unsure of its velocity where GNSS has a train moving that it has standing:
    /// which way isn't known.
    /// Returns how wrong the state was then (as a chi-squared).
    fn unsure(&self, speeds: &std::ops::Range<usize>, state: &mut State) -> f64 {
        let still = norm3([state.x[0], state.x[1], state.x[2]]) < STILL_MPS;
        let Some(m) = self
            .speeds
            .range(speeds.clone())
            .find(|m| still && m.moving())
        else {
            return 0.0;
        };
        let wrong = differs(state, m.mps, m.sigma);
        for i in 0..3 {
            state.p[i][i] += m.mps * m.mps;
        }
        wrong
    }

    /// The forward run over steps `from..to` from `state`: the state after, handing each to `each`.
    fn forward(
        &self,
        mut state: State,
        range: std::ops::Range<usize>,
        stands: &[Stand],
        cost: &mut f64,
        mut each: impl FnMut(usize, &State),
    ) -> State {
        for k in range {
            state = self.predict(&state, &self.steps[k]).0;
            let (standing, speeds) = self.known(k, stands);
            *cost += self.unsure(&speeds, &mut state);
            self.measure(&mut state, standing, self.steps[k].pace, speeds, cost, None);
            each(k, &state);
        }
        state
    }

    /// The mean specific force over steps `from..from + n`.
    fn mean(&self, from: usize, n: usize) -> V3 {
        let (mut sum, mut s) = ([0.0; 3], 0.0);
        let to = (from + n).min(self.steps.len());
        for step in self.steps.range(from.min(to)..to) {
            for (a, b) in sum.iter_mut().zip(step.dv) {
                *a += b;
            }
            s += step.dt;
        }
        sum.map(|x| x / s.max(1e-3))
    }

    /// The steps around the steadiest [`SEED`] in `from..to` through which the train can't have pulled away:
    /// each [`LOOK`] steps' mean force within [`Tuning::steady`] of the last seconds'.
    /// A stop's record can run past its departure, when that was missed.
    fn steady(&self, from: usize, to: usize) -> Option<(usize, usize)> {
        const SEED: usize = 15;
        const LOOK: usize = 10;
        let n = self.steps.len();
        let (from, to) = (from.min(n), to.min(n));
        let off = |a: V3, b: V3| norm3(std::array::from_fn(|i| a[i] - b[i]));
        let seed = (from..to.checked_sub(SEED)?.max(from) + 1)
            .map(|k| {
                let m = self.mean(k, SEED);
                let spread = (0..3)
                    .map(|j| off(self.mean(k + j * 5, 5), m))
                    .fold(0.0, f64::max);
                (k, spread)
            })
            .min_by(|a, b| a.1.total_cmp(&b.1))?;
        if seed.1 > self.tuning.steady {
            return None;
        }
        let start = self.mean(seed.0, SEED);
        let follow = |m: &mut V3, x: V3| {
            for (a, b) in m.iter_mut().zip(x) {
                *a += (b - *a) * 0.025;
            }
        };
        let (mut a, mut b) = (seed.0, seed.0 + SEED);
        let mut m = start;
        while b < to && b + LOOK <= n && off(self.mean(b, LOOK), m) < self.tuning.steady {
            follow(&mut m, self.mean(b, 1));
            b += 1;
        }
        let mut m = start;
        while a > from && a >= LOOK && off(self.mean(a - LOOK, LOOK), m) < self.tuning.steady {
            follow(&mut m, self.mean(a - 1, 1));
            a -= 1;
        }
        Some((a, b.min(n)))
    }

    /// Keeps of a stand only the steady part (see [`Self::steady`]), or its first seconds if it has none.
    fn trim(&self, s: &mut Stand) {
        let a = self.steps.partition_point(|x| x.t_ns <= s.from_ns);
        let b = self.steps.partition_point(|x| x.t_ns <= s.to_ns);
        if let Some((a, b)) = self.steady(a, b) {
            s.from_ns = self.steps[a].t_ns - (self.steps[a].dt * 1e9) as i64;
            s.to_ns = self.steps[b - 1].t_ns;
        } else {
            s.to_ns = s.to_ns.min(s.from_ns + 3_000_000_000);
            s.steady = false;
        }
    }

    /// Ends a stand where GNSS first has the train moving; false if that leaves none.
    /// None is left of one that only the phone's stillness told of.
    fn cut_by_gnss(&self, s: &mut Stand, told: bool) -> bool {
        let i = self.speeds.partition_point(|x| x.t_ns < s.from_ns);
        let moving = self
            .speeds
            .range(i..)
            .take_while(|x| x.t_ns <= s.to_ns)
            .find(|x| x.moving());
        if let Some(x) = moving {
            if !told {
                return false;
            }
            // Its speed was of up to a second before, and the train had left by then.
            s.to_ns = x.t_ns - 3_000_000_000;
        }
        s.to_ns > s.from_ns
    }

    /// Finds stands nothing told of: where the phone was stiller than on a moving train.
    fn find_still_stands(&self, stands: &mut Vec<Stand>) {
        let on = self.tuning.still_after;
        let n = self.steps.len();
        let mut found = Vec::new();
        let mut k = STILL_STEPS - 1;
        while k < n {
            if self.steps[k].still < on {
                k += 1;
                continue;
            }
            let end = (k..n).find(|&j| self.steps[j].still < 1.0).unwrap_or(n);
            let mut stand = Stand::new(
                self.steps[k + 1 - STILL_STEPS].t_ns,
                self.steps[end - 1].t_ns,
            );
            if !stands
                .iter()
                .any(|s| s.from_ns < stand.to_ns && s.to_ns > stand.from_ns)
            {
                self.trim(&mut stand);
                if self.cut_by_gnss(&mut stand, false) {
                    found.push(stand);
                }
            }
            k = end;
        }
        stands.extend(found);
        stands.sort_by_key(|s| s.from_ns);
    }

    /// Finds stands nothing told of: where the whole ride's speed is slow for its sigma and the phone is steady.
    fn find_stands(&self, stands: &mut Vec<Stand>) {
        let speeds = self.smooth(stands);
        let slow = |v: &Velocity| {
            v.sigma_mps < self.tuning.find_sigma
                && v.speed_mps < self.tuning.find_speed + self.tuning.find_sigmas * v.sigma_mps
        };
        let mut found = Vec::new();
        let mut k = 0;
        while k < speeds.len() {
            if !slow(&speeds[k]) {
                k += 1;
                continue;
            }
            let end = (k..speeds.len())
                .find(|&j| !slow(&speeds[j]))
                .unwrap_or(speeds.len());
            let (from_ns, to_ns) = (speeds[k].t_ns, speeds[end - 1].t_ns);
            let known = stands
                .iter()
                .any(|s| s.from_ns < to_ns && s.to_ns > from_ns);
            if !known
                && let Some((a, b)) = self.steady(k, end)
                && b - a >= self.tuning.find_steps as usize
            {
                found.push((
                    self.steps[a].t_ns - (self.steps[a].dt * 1e9) as i64,
                    self.steps[b - 1].t_ns,
                ));
            }
            k = end;
        }
        stands.extend(found.into_iter().map(|(from, to)| Stand::new(from, to)));
        stands.sort_by_key(|s| s.from_ns);
    }

    /// Drops the stands the rest of the ride says weren't: at each whose zero is a surprise when it comes,
    /// the fit is run on with it and without it, and it's dropped if it fits clearly better without.
    fn check_stands(&self, stands: &mut [Stand]) {
        self.check_from(stands, 0, self.start(0));
    }

    /// The same from step `k` on, with the state before it.
    fn check_from(&self, stands: &mut [Stand], mut k: usize, mut state: State) {
        let start_ns = self.steps.get(k).map_or(i64::MIN, |s| s.t_ns);
        for i in 0..stands.len() {
            if stands[i].from_ns < start_ns {
                continue;
            }
            stands[i].dropped = false;
            stands[i].surprise = 0.0;
            stands[i].evidence = self.evidence_of(&stands[i]);
            let first = self
                .steps
                .partition_point(|s| s.t_ns - ((s.dt * 1e9) as i64) < stands[i].from_ns);
            let first = first.max(k);
            let mut cost = 0.0;
            state = self.forward(state, k..first, stands, &mut cost, |_, _| {});
            k = first;
            stands[i].surprise = surprise(&state, self.tuning.stand);
            if k >= self.steps.len() || stands[i].surprise < CHECKED {
                continue;
            }
            // On past the next two stands: a wrong zero leaves an error they show, as a missed one does.
            let to_ns = stands
                .get(i + 2)
                .map_or(i64::MAX, |s| s.to_ns)
                .min(stands[i].to_ns + 300_000_000_000);
            let end = self.steps.partition_point(|s| s.t_ns <= to_ns).max(k);
            let mut costs = [0.0; 2];
            for (dropped, cost) in [false, true].into_iter().zip(&mut costs) {
                stands[i].dropped = dropped;
                self.forward(state.clone(), k..end, stands, cost, |_, _| {});
            }
            stands[i].dropped = costs[0]
                > costs[1]
                    + if stands[i].confirmed {
                        self.tuning.confirmed
                    } else {
                        self.tuning.drop
                    }
                    + 2.0 * self.tuning.still * stands[i].evidence.min(self.tuning.still_most);
        }
    }

    /// The speed at each step from the whole ride, before and after it.
    /// Only a block of steps is kept at a time: the forward run is repeated a block at a time, going back.
    fn smooth(&self, stands: &[Stand]) -> Vec<Velocity> {
        const BLOCK: usize = 1024;
        let n = self.steps.len();
        let mut starts = Vec::new();
        let mut state = self.start(0);
        let mut cost = 0.0;
        for from in (0..n).step_by(BLOCK) {
            starts.push(state.clone());
            state = self.forward(
                state,
                from..(from + BLOCK).min(n),
                stands,
                &mut cost,
                |_, _| {},
            );
        }
        let mut out = vec![
            Velocity {
                t_ns: 0,
                speed_mps: 0.0,
                sigma_mps: 0.0
            };
            n
        ];
        let mut lambda = [0.0; N];
        let mut big = [[0.0; N]; N];
        for (b, mut state) in starts.into_iter().enumerate().rev() {
            let from = b * BLOCK;
            let to = (from + BLOCK).min(n);
            let mut kept = Vec::with_capacity(to - from);
            for k in from..to {
                let (mut predicted, transition) = self.predict(&state, &self.steps[k]);
                let (standing, speeds) = self.known(k, stands);
                self.unsure(&speeds, &mut predicted);
                state = predicted.clone();
                let mut used = Vec::with_capacity(5);
                self.measure(
                    &mut state,
                    standing,
                    self.steps[k].pace,
                    speeds,
                    &mut cost,
                    Some(&mut used),
                );
                kept.push(Kept {
                    predicted,
                    transition,
                    used,
                });
            }
            for (k, kept) in (from..to).zip(kept).rev() {
                for u in kept.used.iter().rev() {
                    // lambda = -h y / s + (I - K h)' lambda; Lambda = h h' / s + (I - K h)' Lambda (I - K h).
                    let kl = dot(&u.gain, &lambda);
                    for i in 0..N {
                        lambda[i] -= u.h[i] * (kl + u.innovation / u.variance);
                    }
                    let lk: Vector = std::array::from_fn(|i| dot(&big[i], &u.gain));
                    let klk = dot(&u.gain, &lk);
                    for i in 0..N {
                        for j in 0..N {
                            big[i][j] += -u.h[i] * lk[j] - lk[i] * u.h[j]
                                + u.h[i] * u.h[j] * (klk + 1.0 / u.variance);
                        }
                    }
                }
                let p = &kept.predicted.p;
                let pl: Vector = std::array::from_fn(|i| dot(&p[i], &lambda));
                let x: Vector = std::array::from_fn(|i| kept.predicted.x[i] - pl[i]);
                let plp = sandwich(p, &big);
                let p: Matrix =
                    std::array::from_fn(|i| std::array::from_fn(|j| p[i][j] - plp[i][j]));
                out[k] = velocity(self.steps[k].t_ns, &x, &p);
                let f = &kept.transition;
                lambda = std::array::from_fn(|i| (0..N).map(|j| f[j][i] * lambda[j]).sum());
                let ft: Matrix = std::array::from_fn(|i| std::array::from_fn(|j| f[j][i]));
                big = sandwich(&ft, &big);
            }
        }
        out
    }
}

/// How much likelier the steps are of a phone on a standing train than on a moving one (a log ratio),
/// by a logistic fit to the rides' taps and satellite speeds (`data/work/i64/stillfit3.py`):
/// how far a second's mean force strays, how little the stillest and the middle steps shake, how much the phone turns,
/// how much the magnetic field changes a step, and the air pressure over the window.
/// On rides left out of the fit, it's over 4 for 54% of the standing seconds, 0.3% of those at 5 to 15 mph,
/// and none faster.
///
/// Then the speed (m/s) of a train that shakes so, by a linear fit of the same to the smoothed speeds underground
/// (`data/work/i64/vib3.py`), off by 5 m/s: little to say of a moment, but it doesn't drift as the IMU does.
/// Scaled so that it's right on average at each speed, not pulled to the usual one.
/// With it, how much likelier the rider is on a train than waiting for one (`data/work/i64/waitlean.py`).
fn still<'a>(steps: impl Iterator<Item = &'a Step> + Clone) -> (f64, Option<(f64, f64)>) {
    if steps.clone().any(|s| s.gap) {
        return (0.0, None);
    }
    let log = |x: f64| (x + 1e-7).ln();
    let mut shakes: [f64; STILL_STEPS] = [0.0; STILL_STEPS];
    let mut seconds = [([0.0; 3], 0.0, 0.0, 0.0); STILL_STEPS / 5];
    let (mut all, mut all_s, mut gyro) = ([0.0; 3], 0.0, 0.0);
    let mut changes = [f64::MAX; STILL_STEPS];
    let (mut n, mut last) = (0, None::<V3>);
    for (i, s) in steps.enumerate() {
        shakes[i] = s.shake.accel;
        gyro += s.shake.gyro / STILL_STEPS as f64;
        let second = &mut seconds[i / 5];
        for j in 0..3 {
            second.0[j] += s.dv[j];
            all[j] += s.dv[j];
        }
        second.1 += s.dt;
        all_s += s.dt;
        if let Some(hpa) = s.shake.hpa {
            second.2 += hpa;
            second.3 += 1.0;
        }
        if let Some(b) = s.shake.mag {
            if let Some(a) = last {
                changes[n] = norm3(std::array::from_fn(|i| b[i] - a[i]));
                n += 1;
            }
            last = Some(b);
        }
    }
    shakes.sort_by(f64::total_cmp);
    let strays = seconds
        .iter()
        .map(|(v, s, ..)| {
            norm3(std::array::from_fn(|i| {
                v[i] / s.max(1e-3) - all[i] / all_s.max(1e-3)
            }))
        })
        .fold(0.0, f64::max);
    let imu = [
        log(strays),
        log(shakes[2]),
        log(shakes[STILL_STEPS / 2]),
        log(gyro),
    ];
    let weigh = |w: [f64; 4]| (0..4).map(|i| w[i] * imu[i]).sum::<f64>();
    let mut moving = None;
    let ratio = if n > 12 && seconds.iter().all(|s| s.3 > 0.0) {
        changes[..n].sort_by(f64::total_cmp);
        let hpa = seconds.map(|s| s.2 / s.3);
        let range =
            hpa.into_iter().fold(f64::MIN, f64::max) - hpa.into_iter().fold(f64::MAX, f64::min);
        let (mag, air) = ((changes[n / 2] + 0.02).ln(), (range + 1e-3).ln());
        moving = Some((
            weigh([-2.331, 4.491, -0.742, -1.097]) + 3.835 * mag + 3.109 * air + 12.925,
            weigh([0.997, 2.03, -3.037, -0.86]) + 3.764 * mag + 1.686 * air - 0.458,
        ));
        weigh([-1.592, -1.904, 0.722, 0.699]) - 1.578 * mag - 0.506 * air - 5.599
    } else {
        weigh([-1.819, -2.24, 0.682, 0.692]) - 7.86
    };
    (ratio.clamp(-3.0, 6.0), moving)
}

/// How surprising a standstill is in a state (chi-squared with three degrees of freedom).
fn surprise(s: &State, sigma: f64) -> f64 {
    // The speed over its own sigma, along the velocity: what matters is whether it's moving.
    let v = norm3([s.x[0], s.x[1], s.x[2]]);
    if v < 1e-6 {
        return 0.0;
    }
    let mut h = [0.0; N];
    for i in 0..3 {
        h[i] = s.x[i] / v;
    }
    let ph: Vector = std::array::from_fn(|i| dot(&s.p[i], &h));
    v * v / (dot(&h, &ph) + sigma * sigma)
}

/// How much a speed measured differs from a state's (chi-squared).
fn differs(s: &State, mps: f64, sigma: f64) -> f64 {
    let v = velocity(0, &s.x, &s.p);
    (v.speed_mps - mps).powi(2) / (v.sigma_mps.powi(2) + sigma * sigma)
}

/// The horizontal speed and its sigma.
fn velocity(t_ns: i64, x: &Vector, p: &Matrix) -> Velocity {
    let g = norm3([x[3], x[4], x[5]]).max(1e-3);
    let up = [x[3] / g, x[4] / g, x[5] / g];
    let vertical = up[0] * x[0] + up[1] * x[1] + up[2] * x[2];
    let h: V3 = std::array::from_fn(|i| x[i] - vertical * up[i]);
    let speed = norm3(h);
    let mut var = 0.0;
    for i in 0..3 {
        for j in 0..3 {
            var += if speed > 0.1 {
                h[i] * h[j] / (speed * speed) * p[i][j]
            } else if i == j {
                p[i][j] / 3.0
            } else {
                0.0
            };
        }
    }
    Velocity {
        t_ns,
        speed_mps: speed,
        sigma_mps: var.max(0.0).sqrt(),
    }
}

fn dot(a: &Vector, b: &Vector) -> f64 {
    let mut s = 0.0;
    for i in 0..N {
        s += a[i] * b[i];
    }
    s
}

/// `f p f'`.
fn sandwich(f: &Matrix, p: &Matrix) -> Matrix {
    let mut fp = [[0.0; N]; N];
    for i in 0..N {
        for k in 0..N {
            let a = f[i][k];
            if a != 0.0 {
                for j in 0..N {
                    fp[i][j] += a * p[k][j];
                }
            }
        }
    }
    let mut out = [[0.0; N]; N];
    for i in 0..N {
        for j in i..N {
            let s = dot(&fp[i], &f[j]);
            out[i][j] = s;
            out[j][i] = s;
        }
    }
    out
}

fn norm3(v: V3) -> f64 {
    (v[0] * v[0] + v[1] * v[1] + v[2] * v[2]).sqrt()
}

fn cross(a: V3, b: V3) -> V3 {
    [
        a[1] * b[2] - a[2] * b[1],
        a[2] * b[0] - a[0] * b[2],
        a[0] * b[1] - a[1] * b[0],
    ]
}

/// A level direction: the carried frame's axis furthest from vertical, leveled.
fn level(up: V3) -> V3 {
    let up = up.map(|x| x / norm3(up).max(1e-3));
    let axis = (0..3)
        .min_by(|&i, &j| up[i].abs().total_cmp(&up[j].abs()))
        .expect("three axes");
    let e: V3 = std::array::from_fn(|i| f64::from(u8::from(i == axis)) - up[axis] * up[i]);
    e.map(|x| x / norm3(e))
}

fn skew(a: V3) -> [V3; 3] {
    [[0.0, -a[2], a[1]], [a[2], 0.0, -a[0]], [-a[1], a[0], 0.0]]
}

/// The attitude `q` turned on by the phone's rate `w` (rad/s, its own frame) for `dt`.
fn turn(q: [f64; 4], w: V3, dt: f64) -> [f64; 4] {
    let angle = norm3(w) * dt;
    let k = if angle > 1e-9 {
        (angle / 2.0).sin() / angle * dt
    } else {
        dt / 2.0
    };
    let (rw, rx, ry, rz) = ((angle / 2.0).cos(), w[0] * k, w[1] * k, w[2] * k);
    let [qw, qx, qy, qz] = q;
    let out = [
        qw * rw - qx * rx - qy * ry - qz * rz,
        qw * rx + qx * rw + qy * rz - qz * ry,
        qw * ry - qx * rz + qy * rw + qz * rx,
        qw * rz + qx * ry - qy * rx + qz * rw,
    ];
    let n = out.iter().map(|x| x * x).sum::<f64>().sqrt();
    out.map(|x| x / n)
}

fn rotate(q: [f64; 4], v: V3) -> V3 {
    let u = [q[1], q[2], q[3]];
    let t = cross(u, v).map(|x| 2.0 * x);
    let c = cross(u, t);
    std::array::from_fn(|i| v[i] + q[0] * t[i] + c[i])
}

fn matrix(q: [f64; 4]) -> [V3; 3] {
    let columns = [
        rotate(q, [1.0, 0.0, 0.0]),
        rotate(q, [0.0, 1.0, 0.0]),
        rotate(q, [0.0, 0.0, 1.0]),
    ];
    std::array::from_fn(|i| std::array::from_fn(|j| columns[j][i]))
}

#[cfg(test)]
mod tests {
    use super::*;

    const HZ: i64 = 100;
    const UP: V3 = [0.0, 3.0, 9.33];

    /// A phone tilted in a train: its forward acceleration (m/s^2) at each second, read with a gyro bias.
    struct Train {
        f: Strapdown,
        i: i64,
        v: f64,
    }

    impl Train {
        fn new() -> Self {
            Self {
                f: Strapdown::default(),
                i: 0,
                v: 0.0,
            }
        }

        fn t_ns(&self) -> i64 {
            1_000_000_000 + self.i * 1_000_000_000 / HZ
        }

        /// Runs `s` seconds at `accel`, shaking by `shake` (m/s^2) as it moves.
        fn run(&mut self, s: i64, accel: f64, shake: f64) {
            for _ in 0..s * HZ {
                self.i += 1;
                let x = self.i as f64;
                let noise = |k: f64| shake * (x * k).sin();
                self.f
                    .on_gyro([-2e-4 + noise(1.3) * 0.01, -2e-4, noise(0.9) * 0.01]);
                self.f.on_accel(
                    self.t_ns(),
                    [accel + noise(1.7), UP[1] + noise(2.1), UP[2] + noise(1.1)],
                );
                self.v += accel / HZ as f64;
            }
        }

        fn mph(&self) -> f64 {
            self.f.speed().expect("a speed").speed_mps / 0.44704
        }
    }

    #[test]
    fn a_leg_between_two_stands() {
        let mut train = Train::new();
        let from = train.t_ns();
        train.run(20, 0.0, 0.003);
        let left = train.t_ns();
        train.f.on_stand(from, left, true);
        train.run(15, 1.0, 0.3);
        train.run(30, 0.0, 0.3);
        assert!(
            (train.f.speed().unwrap().speed_mps - 15.0).abs() < 1.0,
            "{}",
            train.mph()
        );
        train.run(15, -1.0, 0.3);
        let stopped = train.t_ns();
        train.run(20, 0.0, 0.003);
        let smooth = train.f.smoothed(&[(from, left), (stopped, train.t_ns())]);
        let at = |t: i64| smooth[smooth.partition_point(|v| v.t_ns < t)].speed_mps;
        assert!((at(left + 25_000_000_000) - 15.0).abs() < 0.3);
        assert!(at(stopped + 5_000_000_000) < 0.1);
        assert!(at(left - 5_000_000_000) < 0.1);
    }

    #[test]
    fn steps_correct_a_speed_drifted_for_minutes() {
        let mut t = Train::new();
        t.run(20, 0.0, 0.0);
        t.run(15, 1.0, 0.1);
        t.run(5, 0.0, 0.1);
        for _ in 0..3 {
            t.run(1, 0.0, 0.1);
            let now = t.t_ns();
            t.f.on_likely_speed(now, 1.4, 0.8);
        }
        assert!(t.mph() > 30.0, "{}: the filter still knows", t.mph());
        t.run(180, 0.0, 0.1);
        for _ in 0..3 {
            t.run(1, 0.0, 0.1);
            let now = t.t_ns();
            t.f.on_likely_speed(now, 1.4, 0.8);
        }
        assert!(t.mph() < 6.0, "{}: it no longer does", t.mph());
    }

    #[test]
    fn a_still_phone_is_a_stand_nothing_told_of() {
        let mut train = Train::new();
        train.run(20, 0.0, 0.003);
        assert!(train.f.standing());
        train.run(10, 1.0, 0.3);
        assert!(!train.f.standing());
        assert!((train.f.speed().unwrap().speed_mps - 10.0).abs() < 1.0);
    }

    #[test]
    fn a_stand_told_of_at_speed_is_not_one() {
        let mut train = Train::new();
        let from = train.t_ns();
        train.run(20, 0.0, 0.003);
        train.f.on_stand(from, train.t_ns(), true);
        train.run(15, 1.0, 0.3);
        train.run(10, 0.0, 0.3);
        let t = train.t_ns();
        train.f.on_stand(t - 4_000_000_000, t, false);
        train.run(2, 0.0, 0.3);
        assert!(
            (train.f.speed().unwrap().speed_mps - 15.0).abs() < 1.5,
            "{}",
            train.mph()
        );
    }

    #[test]
    fn a_wait_on_foot_ends_the_drift() {
        // Two minutes on a platform with the phone in hand, the IMU a little off, then a train for 12 s.
        let run = |told: bool| {
            let mut train = Train::new();
            train.run(20, 0.0, 0.003);
            // A step onto the platform: the stand is over.
            train.run(1, 1.0, 1.0);
            train.run(1, -1.0, 1.0);
            let mut times = Vec::new();
            for _ in 0..30 {
                train.run(4, 0.15, 1.0);
                times.push(train.t_ns());
            }
            if told {
                train.f.on_likely_speeds(&times, 0.0, 1.5);
            }
            let waited = train.mph();
            train.run(12, 1.0, 0.3);
            (waited, train.mph() - waited)
        };
        let ((drifted, untold), (waited, gained)) = (run(false), run(true));
        assert!(drifted > 10.0, "{drifted}");
        assert!(waited < 0.7 * drifted, "{waited} of {drifted}");
        // The train's own leaving isn't held back by it.
        assert!(gained > 0.9 * untold, "{gained} of {untold}");
    }

    #[test]
    fn gnss_sets_the_speed() {
        let mut train = Train::new();
        // Already moving, and no stand to start from.
        train.run(10, 0.0, 0.3);
        for _ in 0..20 {
            train.run(1, 0.5, 0.3);
            let t = train.t_ns();
            train.f.on_speed(t, 5.0 + train.v, 0.3);
        }
        assert!(
            (train.f.speed().unwrap().speed_mps - 15.0).abs() < 1.0,
            "{}",
            train.mph()
        );
    }

    #[test]
    fn gnss_ends_a_false_stand() {
        // Cruising as still as a standing train: taken for standing, until GNSS says it's moving.
        let mut train = Train::new();
        train.run(20, 0.0, 0.003);
        assert!(train.f.standing());
        for _ in 0..10 {
            train.run(1, 0.0, 0.003);
            let t = train.t_ns();
            train.f.on_speed(t, 13.0, 0.3);
        }
        assert!(
            (train.f.speed().unwrap().speed_mps - 13.0).abs() < 1.0,
            "{}",
            train.mph()
        );
    }

    #[test]
    fn an_unsteady_stand_ends_the_one_before() {
        let mut train = Train::new();
        train.run(20, 0.0, 0.003);
        assert!(train.f.standing());
        // Told of while the phone is shaken, and long enough ago to be let go of.
        train.run(1, 0.0, 0.003);
        let t = train.t_ns();
        train.f.live.stands[0].to_ns = t - 10_000_000_000;
        for i in 0..6 {
            train.run(1, if i % 2 == 0 { 2.0 } else { -2.0 }, 0.3);
        }
        let now = train.t_ns();
        train.f.on_stand(t, now, false);
        train.run(150, 0.0, 0.3);
        train.f.keep_since(train.t_ns() - 10_000_000_000);
        train.run(5, 0.0, 0.3);
    }

    #[test]
    fn letting_go_of_the_past_keeps_the_speed() {
        let mut train = Train::new();
        let from = train.t_ns();
        train.run(20, 0.0, 0.003);
        train.f.on_stand(from, train.t_ns(), true);
        train.run(10, 1.0, 0.3);
        train.run(120, 0.0, 0.3);
        let before = train.f.speed().unwrap();
        train.f.keep_since(train.t_ns() - 20_000_000_000);
        assert!(train.f.first_ns().unwrap() > from + 100_000_000_000);
        assert_eq!(train.f.speed().unwrap(), before);
        train.run(1, 0.0, 0.3);
        assert!((train.f.speed().unwrap().speed_mps - before.speed_mps).abs() < 0.5);
    }
}
