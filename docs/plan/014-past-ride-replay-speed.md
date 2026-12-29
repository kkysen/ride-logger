# Item 14: Replaying past rides, and what it costs

**State:** partly done.

## What was built (`4b14848`, `e300d7a`)

Past rides have a "Ride" button that replays the ride (`replay_session`),
smoothed over all of it, on the live map and graph.
The replay is cached per app build in the app's files.
`ae5a245` and `9a0d57c` took one replay on the laptop from 42 s to 5.3 s.

A replay isn't run while recording, because of memory:
it took 483 MB at its peak on `20261024-003357`
(1.4 GB before `9d2f900` boxed the large inputs), and 40 s on the laptop.
It's unmeasured on the phone.
Since `18d424b` the replay streams its inputs:
on the 3:14:27 `20261022-002914` it peaks at 0.85 GB instead of 1.6 GB,
most of the rest being fusion's own.
While recording (`8a3fe94`, `4de4cb1`), a cached replay shows as usual (`cached_replay`, no replay);
an uncached ride up to 1:00:00 gets a "Replay now" button (about 300 MB by the laptop's peaks),
and a longer one still says to stop recording first.
This wasn't checked on the phone.

## Faster scoring (2026-10-25: `f3032eb`, `e25983d`, `9e68286`, `ad48d6c`, `710b438`, `31296ca`)

- The laptop was slow because `Replay::statuses`
  (on unless `no_statuses`, which the app sets)
  re-smoothed the whole ride at every status, through `vertical_moves`: 87% of the time.
  Now it smooths only while a recent elevator or escalator move needs it (`9e68286`).
  `20261021-215922` takes 6.1 s instead of 37 s,
  and all sessions 2:22 instead of 11:39 with statuses.
  Without statuses, the 3 hour ride took 19.5 s and the 51 minute ride 4.7 s.
  Live, the status no longer slows as a recording grows.
- Memory (`ad48d6c`): `Input` is 16 bytes (`f32` IMU samples, exact; rare inputs boxed),
  the buffer is reserved up front, and smoothing makes no sorted copy.
  The 3 hour ride peaks at 0.53 GB instead of 0.81 GB.
  `position_inputs`, `forward`, and `dead_reckoned` are each under 4 MB even on it, so not worth shrinking.
- `Options::skip_still` (`f3032eb`) leaves out stretches where GPS stays within 100 m for 10 minutes,
  except each end's minute. It finds exactly the four known stretches.
  Accidental sessions are listed in `scripts/sweep-skip.txt`.
- `just score` (`710b438`, `31296ca`) runs every score of eight examples, five replays a session,
  4 sessions at once capped at 1200M each:
  2:12 for all 18 sessions (7:12 one at a time), with each session's scores in `data/work/score/`.

## Cost per status (2026-10-25: `9b1a626` to `b1d8e7b`)

`Replay::status_cost_ns` times each status (`crates/cli/examples/statuscost.rs`, scratch).
On the 194 minute `20261022-002914`:

| | First 10 minutes | Last 10 minutes |
|---|---|---|
| A status, before | 1.2 ms | 48.6 ms |
| A status, after | 8 us | 20 us |

Feeding the inputs no longer slows either.
Each step's output hash (statuses, timeline, and vertical moves) is the same on all 18 sessions,
and the stop records and timeline were checked equal to a full rebuild at every status.

| Change | What it did |
|---|---|
| `ee2efc9` | The elevator check uses the live speed kept at each sample (`Fusion::live_speeds`): 48.6 to 1.9 ms |
| `a04e59f` | Stop records settle once the next stop is 15 minutes old (`RECORDS_SETTLE_S`): 2.2 to 0.46 ms |
| `ffffc06`, `b514416` | `riding_lines` and `vertical::moves_since` (moves from recent heights: 0.13 ms) |
| `864d35e`, `036a175` | Each pair of stations' track remembered (25 us); binary searches for dwell, route, and fades |
| `b1d8e7b` | `Fusion::timeline` keeps settled segments: 4 to 74 us before, 6 to 17 us now |

### What the screen gets each tick (`bad96b9`, `1f11f16`, `51f946b`, `282afe6`, `28f997f`)

`stops_since` and `timeline_since` take the count that the app's copy has settled (`SettledList`)
and return only the rest.
Settled records never change; the timeline's last kept segment still grows, so it isn't counted as settled.
On `20261022-002914`, a tick sends 4.7 items in the first 10 minutes and 4.9 in the last (94.7 before),
and the getters take 3.3 and 16.9 us there (6.7 and 26.0 us for whole lists).
`crates/cli/examples/deltas.rs` (scratch, `replay_with_hook`) applied the deltas at every status (and every 7th)
on all 18 sessions, equal to the whole lists at all 5,662 ticks;
`deltas_rebuild_the_lists` does it on a synthetic ride.
`smoothed()` already sends only the 10 minute window live, and `LiveTrack.applySmoothed` now looks only there.
`Fusion::aboard_at` and the elevator check's departures use binary search, newest first
(`statuscost`'s hash is the same on all 18).
Unchecked on the phone. In Kotlin, each tick still copies lists of references for the `StateFlow`s (and one per fix).

Later changes of the same kind:

- `da9ff08`: `missed_stop` uses binary searches (2.2 and 5.4 us a call before, 1.4 and 0.9 us now; only 102 calls a ride).
- `f144c62`: `on_train_stop`'s door cycles and departures since the stop, by binary search.
- `607ed02`: the live smoothing tick's track hold rebuilt every record, good fix, and leg of the ride;
  now only from a dwell before the window (4 and 547 us a tick before, 2 and 21 us now).
  `statuscost` doesn't see this, since a replay smooths once; it was measured by replaying with `Fusion::new`.
- `8447edf`: `subway_periods` keeps its periods and reads only the switches since its last call.

### A permanent check (`f16e582`)

`just score` (`ONLY=cost`) replays live (`Fusion::new`) with every status and smoothing tick
(`fusion.recent_smoothed`, `stops_since`, `timeline_since`, as `LiveSpeed.kt` does),
reports the first and last 10 minutes, flags growth over 3 times, and hashes every replay.
On `20261022-002914` (194 minutes):

| | First 10 minutes | Last 10 minutes |
|---|---|---|
| Status | 6 us | 15 us |
| Tick (7 and 48 us before, timing `smoothed()`, which the FFI doesn't send) | 8 us | 32 us |
| Feeding, per 10 s | 58 ms | 259 ms |

## What's left

### The backward pass carries state across the whole ride

Cutting any minute, even near the end of `20261024-220437`,
changes smoothed speeds 45 minutes earlier by up to 29 mph, while the forward pass doesn't change before the cut.
Fixes should anchor the backward pass, but something (bias or heading?) doesn't reset at them.

### Live smoothing is most of the live cost (the rider's call)

95% of live feeding is the windowed backward smoothing pass (`smooth_window`),
which re-runs every second with new GNSS over the whole window:
up to 10 minutes after a measurement, or 1 hour without one (`MAX_UNMEASURED_NS`).
It's bounded and doesn't grow with the ride's length,
but in its last 10 minutes it takes 1.27 s per 10 s on `20261021-215922` (12 ms in its first),
0.64 s on `20261021-155919`, and 0.74 s on `20261024-003357`.

Re-sorting: once one input arrives late, every re-run sorts a copy of the window (10% of live time).
Inserting in place, as over a whole ride, changes live output on 8 of 18 sessions
(it leaves the window sooner), so it isn't committed.

Three prototypes, none committed (in `data/work/livewin/`, scored by the scratch `crates/cli/examples/livewin.rs`),
with feeding time over the last 10 minutes in ms per 10 s:

**Redo only the last N minutes** (`prototype.diff`):

| Session | Base | N = 2 | N = 5 | N = 10 |
|---|---|---|---|---|
| `20261022-002914` | 252 | 72 | 135 | 242 |
| `20261021-215922` | 1272 | 227 | 288 | 396 |
| `20261021-155919` | 638 | 129 | 236 | 431 |
| `20261024-003357` | 739 | 174 | 205 | 256 |

The rest still grows, since it still walks (and sorts) the whole window to skip the old part.
The live estimate and `just score` numbers don't change,
but final live smoothed speeds change badly
(median 0 to 0.05 mph, but 99th percentile 13 to 43 mph, maximum 20 to 106 mph, 12 to 39% over 1 mph),
because a fix after a tunnel can no longer correct the tunnel before the last N minutes. Not worth it.

**Re-run only after a correction** (a fix, a stop anchor, or walking; `correction-only.diff`):
output nearly the same (99th percentile 0 to 0.45 mph, maximum 0 to 19.5 mph; right after a fix 0.01 to 0.32 mph, maximum 9.1),
but little saved, since the costly re-runs are the ones a fix makes:
305 to 202, 1242 to 1198, 601 to 596, and 702 to 800 ms on the four sessions above.

**Each re-run reaching back only to the previous correction** (`gap-only.diff`):
much cheaper (first and last 10 minutes: 28 and 33, 16 and 259, 21 and 95, 19 and 197),
but the output changes badly (99th percentile up to 40 mph, maximum 291 mph on `20261022-002914`,
17 to 38% over 1 mph on two rides; right after a fix, 99th percentile 5 to 19 mph, maximum 6 to 120),
because the backward pass started at the last fix lacks what the full window gave it
(the raw GNSS speeds and the stop ramps before the previous correction). Not usable as it is.

**Agreed with the rider (2026-10-25):** fold this into the speed estimate work after the Saturday fixes.
The smoother reaching 45 minutes back (likely through the accelerometer bias) is the same kind of non-locality;
once that's fixed, retry gap-only. Until then, live smoothing stays as it is.
Item 57 later made live smoothing stop going back once it stops changing.
