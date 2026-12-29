14. Done (`4b14848`, `e300d7a`; 42 s to 5.3 s per replay on the laptop with `ae5a245` and `9a0d57c`): Past rides' "Ride" button replays the ride (`replay_session`), smoothed over
    all of it, on the live map and graph; cached per app build in the app's files. Not while recording, since
    a replay takes 483 MB at its peak on `20261024-003357` (1.4 GB before `9d2f900` boxed the large inputs)
    and 40 s on the laptop; unmeasured on the phone. Since `18d424b` the replay streams its inputs:
    on the 3:14:27 `20261022-002914`, 0.85 GB at its peak instead of 1.6 GB, most of the rest fusion's own.
    While recording (`8a3fe94`, `4de4cb1`): a cached replay shows as usual (`cached_replay`, no replay);
    an uncached ride up to 1:00:00 gets a "Replay now" button (about 300 MB by the laptop's peaks), a longer one still says to stop first.
    Unchecked on the phone.
    Faster scoring (2026-10-25, `f3032eb`, `e25983d`, `9e68286`, `ad48d6c`, `710b438`, `31296ca`):
    - Why the laptop was slow: `Replay::statuses` (on unless `no_statuses`, which the app sets) re-smoothed the
      whole ride at every status, through `vertical_moves`: 87% of the time. Now it smooths only while a recent
      elevator or escalator move needs it (`9e68286`): `20261021-215922` 6.1 s instead of 37 s, all sessions 2:22
      instead of 11:39 with statuses; without them, the 3 h ride took 19.5 s and the 51 min ride 4.7 s.
      Live, the status no longer slows as a recording grows.
    - Memory (`ad48d6c`): `Input` is 16 bytes (`f32` IMU samples, exact; rare inputs boxed), the buffer is
      reserved up front, and smoothing makes no sorted copy: the 3 h ride 0.53 GB at its peak instead of 0.81 GB.
      `position_inputs`, `forward`, and `dead_reckoned` are each under 4 MB even on it: not worth shrinking.
    - Still parts (`f3032eb`): `Options::skip_still` leaves out where GPS stays within 100 m for 10 min, but each
      end's minute; it finds exactly the four known stretches. Accidental sessions are in `scripts/sweep-skip.txt`.
    - `just score` (`710b438`, `31296ca`): every score of eight examples, five replays a session, 4 sessions at once
      capped at 1200M each: 2:12 for all 18 sessions (7:12 one at a time), each session's in `data/work/score/`.
    - Open: the backward pass carries state across a whole ride. Cutting any minute (even one near the end of
      `20261024-220437`) changes smoothed speeds 45 min earlier by up to 29 mph, while the forward pass is unchanged
      before the cut. Fixes should anchor the backward pass; something (bias, heading?) doesn't reset at them.
    Constant cost per status (2026-10-25, `9b1a626` to `b1d8e7b`): `Replay::status_cost_ns` times each status
    (`crates/cli/examples/statuscost.rs`, scratch). On `20261022-002914` (194 min) a status took 1.2 ms in its
    first 10 minutes and 48.6 ms in its last; now 8 us and 20 us, and feeding the inputs no longer slows.
    Each step's output hash (statuses, timeline, vertical moves included) is the same on all 18 sessions,
    and the stop records and timeline were checked equal to a full rebuild at every status.
    - `ee2efc9`: the elevator check uses the live speed kept at each sample (`Fusion::live_speeds`), not smoothing: 48.6 to 1.9 ms.
    - `a04e59f`: stop records settled once the next stop is 15 min old (`RECORDS_SETTLE_S`); only the rest
      recomputed, once a status (was three times, and at every live estimate): 2.2 to 0.46 ms.
    - `ffffc06` (`riding_lines`), `b514416` (`vertical::moves_since`, the status's moves from recent heights: 0.13 ms),
      `864d35e` (each pair of stations' track remembered: 25 us), `036a175` (dwell, route, fades by binary search).
    - `b1d8e7b`: `Fusion::timeline` (asked at every smoothing tick) keeps its settled segments: 4 to 74 us before,
      6 to 17 us now (the copy of what's kept).
    - Done (`bad96b9`, `1f11f16`, `51f946b`, `282afe6`, `28f997f`): the smoothing tick's FFI sends only what changed.
      `stops_since` and `timeline_since` take the count the app's copy has settled (`SettledList`) and return the rest:
      settled records never change, and the timeline's last kept segment still grows, so it isn't counted settled.
      On `20261022-002914` a tick sends 4.7 items in the first 10 minutes and 4.9 in the last (94.7 before);
      the getters take 3.3 and 16.9 us there (6.7 and 26.0 us for the whole lists), most of it the open tail's recompute.
      `crates/cli/examples/deltas.rs` (scratch, `replay_with_hook`) applied the deltas at every status (and every 7th)
      on all 18 sessions: equal to the whole lists at all 5,662 ticks; `deltas_rebuild_the_lists` does it on a synthetic ride.
      `smoothed()` already sends only the 10-minute window live (flat); `LiveTrack.applySmoothed` now looks only there.
      `Fusion::aboard_at` and the elevator check's departures by binary search and newest first: statuscost hash the same on all 18.
      Unchecked on the phone. Still per tick in Kotlin: copying the lists of references for the `StateFlow`s (one per fix too).
      Done (`da9ff08`): `missed_stop` by binary searches (stops by `recent`): 2.2 and 5.4 us a call in the first and last
      10 minutes of `20261022-002914` before, 1.4 and 0.9 us now (only 102 calls a ride). `f144c62`: `on_train_stop`'s
      door cycles and departures since the stop by binary search.
      `607ed02`: the live smoothing tick's track hold built every record, good fix, and leg of the ride;
      now from a dwell before the window: 4 and 547 us a tick there before, 2 and 21 us now.
      `statuscost` misses it (replay is whole-ride, one smoothing): measured by replaying with `Fusion::new`.
      statuscost hash the same on all 18, whole-ride and live.
      Done (`8447edf`): `subway_periods` keeps its periods and reads only the switches since its last call;
      every replay hash in `just score` the same on all 18.
      Permanent check (`f16e582`): `just score` (`ONLY=cost`) replays live (`Fusion::new`) with every status and
      smoothing tick (`fusion.recent_smoothed`, `stops_since`, `timeline_since`, as `LiveSpeed.kt`), reports the
      first and last 10 minutes, flags growth over 3x, and hashes every replay.
      On `20261022-002914` (194 min), first and last 10 minutes: status 6 and 15 us, tick 8 and 32 us
      (7 and 48 us before, timing `smoothed()`, which the FFI doesn't send), feeding 58 and 259 ms per 10 s.
      Open, the rider's call: live feeding is 95% the windowed backward smoothing pass (`smooth_window`),
      which re-runs every second with new GNSS over the whole window: up to 10 min after a measurement,
      or 1 h without one (`MAX_UNMEASURED_NS`). Bounded, not by ride length, but its last 10 minutes feed at
      1.27 s per 10 s on `20261021-215922` (12 ms in its first), 0.64 s on `20261021-155919`, 0.74 s on `20261024-003357`.
      - Re-sorting: once one input arrives late, every re-run sorts a copy of the window (10% of live time).
        Inserting it in place, as over a whole ride, changes the live output on 8 of 18 (it leaves the window sooner); not committed.
      - Prototype (not committed, `data/work/livewin/prototype.diff`, scratch `crates/cli/examples/livewin.rs`):
        redo only the last N min each re-run, older values keeping their last smoothing.
        Feeding in the last 10 min, base / N=2 / 5 / 10 min (ms per 10 s): `20261022-002914` 252 / 72 / 135 / 242;
        `20261021-215922` 1272 / 227 / 288 / 396; `20261021-155919` 638 / 129 / 236 / 431; `20261024-003357` 739 / 174 / 205 / 256.
        The rest still grows: the prototype still walks (and sorts) the whole window to skip the old part.
        The live estimate (`signs`'s input) is unchanged, as are all `just score` numbers (those replays are whole-ride).
        The final live smoothed speeds change badly: median 0 to 0.05 mph but p99 13 to 43 mph, max 20 to 106 mph,
        12 to 39% of values over 1 mph: a fix after a tunnel can no longer correct the tunnel before the last N min,
        which is what the window is for. Not worth it as is.
      - Prototype (not committed, `data/work/livewin/correction-only.diff`): re-run only after a correction
        (a fix, a stop anchor, walking), extending with the forward estimate between.
        Output nearly the same (final live smoothed speeds: p99 0 to 0.45 mph, max 0 to 19.5 mph; right after a fix
        p99 0.01 to 0.32 mph, max 9.1 mph), but little saved: the costly re-runs are the ones a fix makes.
        Feeding in the last 10 min, base / correction-only (ms per 10 s): `20261022-002914` 305 / 202;
        `20261021-215922` 1242 / 1198; `20261021-155919` 601 / 596; `20261024-003357` 702 / 800.
      - Prototype (not committed, `data/work/livewin/gap-only.diff`): the same, each re-run reaching back only to the
        previous correction. Feeding (first / last 10 min, ms per 10 s): `20261022-002914` 28 / 33;
        `20261021-215922` 16 / 259; `20261021-155919` 21 / 95; `20261024-003357` 19 / 197.
        But the output changes badly: final live smoothed speeds p99 up to 40 mph, max 291 mph on `20261022-002914`,
        17 to 38% over 1 mph on two rides; right after a fix p99 5 to 19 mph, max 6 to 120 mph.
        The backward pass started at the last fix lacks what the full window gave it (the raw GNSS speeds, the stop
        ramps before the previous correction), so it isn't pinned there as assumed. Not usable as is.
        Rider-agreed next step (2026-10-25): fold this into the speed estimate work after the Saturday fixes.
        The smoother reaching 45 min back (likely the accelerometer bias state) is the same non-locality;
        once that is fixed, retry gap-only. Until then the live smoothing stays as it is.
