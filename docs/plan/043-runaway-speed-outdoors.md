# Item 43: Live speed over 100 mph outdoors

**State:** partly done (`9e8a903`, `2211995`), not on the phone when written.

## The report

"it's going crazy high speeds now even outdoors with gnss doppler, over 100 mph"
(Mon Nov 9, 12:50 pm, at 1:06:32 pm), 44 s after boarding (at 1:05:48 pm).
The average was "totally wrong" (1:06:48 pm),
then "more normal now but still too high (11 mph), but was 26 mph" (1:08:26 pm).
(Car 3681 was tagged at 12:51:08 pm on the ride before.)

## The cause: the IMU, not GNSS

GNSS read 3 to 4 mph the whole time, with the phone being handled (walking steps at times).
The gyro turned the travel axis with a first-order step, `v - omega x v dt`,
which lengthens it by `(omega dt)^2 / 2` every sample.
Once GNSS had learned the axis, nothing renormalized it,
so over about 15 minutes of handling it grew to 5.4 times its length,
and the acceleration along it too (about 8.5 m/s^2).
GNSS Doppler was then rejected 5 times in a row (3 sigma from a prediction already 20 mph off),
the filter restarted on GNSS, and ran off again: a 5 s sawtooth from 16 to 104 mph.
The caps stood aside because GNSS arrived (`last_gnss_ns`), though it was rejected.
The average includes the runaway: replayed, it rose from 9.7 to 15.4 mph from 1:05 to 1:09 pm,
against a GNSS mean of 3.3 mph.
The phone's 26 then 11 mph didn't reproduce, so why it fell isn't known.

## The fixes

- `9e8a903`: gravity, the axis, its mean, the GNSS cross term, and the horizontal integral turn exactly
  (`rotate_exact`), and the axis covariance as `R^T C R`. That ride's 1:04 to 1:09 pm now peaks at 4.7 mph.
- `2211995` (the rider's call: GNSS should usually win): a plausible GNSS Doppler speed
  (sigma at most 1.5 m/s, and a change from the last plausible one within `GNSS_REACH_MPS2`)
  isn't gated against the prediction; disagreeing, the variance grows to match and GNSS sets the speed at once.
  Poorer Doppler is gated as before: our own solution read 41 mph (sigma 5.6) while standing at home
  (Fri Oct 30, 4:00 pm, at 4:35:03 pm).
  With recent GNSS, the speed stays under the last GNSS speed plus 3 m/s^2 since and 3 sigma.
  The first measurement's speed now drops its correlation with the bias (`p01`),
  which had made the covariance indefinite and the update NaN.
  The average on the ride is 4.0 to 4.4 mph from 1:04 to 1:09 pm.

## Results

Scored by `crates/cli/examples/gnssgap.rs` (scratch: each second, live speed against a `gps` fix under 1 s old)
over 58 rides with `skip_still`:

| Seconds | Before | After `9e8a903` | After both |
|---|---|---|---|
| Over the fix by 10 mph | 2470 | 401 | 133 |
| Over by 20 mph | 1714 | 177 | 21 |
| Under by 10 mph | 59 | 62 | 18 |
| Rides over by more than 30 mph | 20 | 10 | 2 |

Runaways fixed: Tue Oct 20, 3:49 pm (185 mph), Thu Oct 22, 12:29 am (153), Thu Nov 5, 10:06 pm (198),
Mon Nov 9, 4:16 pm (213), and Sat Nov 14, 7:01 pm (104).

`liveratio` (212 legs, baseline `0de23c4`):

| | Under 0.5 | Within 0.7 to 1.3 | Over 1.3 | Median |
|---|---|---|---|---|
| Baseline | 31 | 94 | 55 | 0.99 |
| After `9e8a903` | 46 | 89 | 53 | 0.91 |
| After both | 38 | 92 | 51 | 0.91 |

The axis growth had also inflated underground speeds (80 legs on a grown axis: median 0.95 to 0.81),
hiding item 27's slow integration. Legs also flip from tiny changes, so differences of a few legs are noise.
The rider's call: land it; the legs under 0.5 are item 27's.

## What's left

- Sun Nov 1, 1:50 am still reads 51 mph over GNSS at 2:58:27 am.
- Sat Oct 31, 1:11 pm reads 30 mph over at its start (1:12 pm).
- A parked idea: take the vehicle's acceleration for gravity from the GNSS speeds' rate instead of the fused one
  (not scored on top of this).
