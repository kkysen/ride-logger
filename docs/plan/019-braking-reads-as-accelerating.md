# Item 19: Braking into a station shows as accelerating

**State:** partly done, on the phone in 0.1.26 (installed 2026-11-15, 1:02 pm, from `aba369f`).

## The problem

While braking into a station, the app often showed positive acceleration
(Thu Oct 29, 1:23 am).
Item 64 later replaced the live estimator without GNSS, which was the source of much of this,
so this needs checking on new rides.

## The replay's acceleration (fixed, `e5b11a3`, 2026-11-08)

It combined the two passes' rates by their speeds' weights, which change along the way,
before the speeds were bounded and held to the track.
At 18 St it read up to +2.2 m/s² while the shown speed fell from 18 to 4 mph.
Now it's the shown speed's own slope over about a second each side (`accel_from_speeds`).
Checked with `crates/cli/examples/brakesign.rs` (scratch, `skip_still`)
on the 20 s before each stop on 7 rides (Thu Oct 29, 11:07 pm to Sat Nov 7, 5:59 pm, 136 stops):
samples where the speed falls but the acceleration reads positive went from 74 to 38.
The replay also reads positive where its speed itself rises before a stop (Sat Nov 7, 2:29 pm).

## The live speed

The live acceleration's sign was right; the live speed itself was wrong, rising into many stops.
It fell over those 20 s at only 79 of 147 stops (8 of 11 on Thu Oct 29).
Underground, braking integrates past zero and the shown magnitude climbs again
(18 St and 96 St on Thu Oct 29), or the live speed is stuck low, then rises (item 27).

Where the 68 non-falling stops come from (scratch `crates/cli/examples/brakecause.rs`):

| Cause | Stops |
|---|---|
| The replay itself speeds up, or the live speed runs away with no braking seen | 30 |
| Held at 0 by a likely stop or transfer, then released (some moving) | 16 |
| No approach (the replay under 3 mph) | 9 |
| Crossing zero, then rising | 8 |
| Pinned at the cap | 5 |

An example of the second: Bowery at 44 mph on Thu Nov 5, 10:06 pm (item 27's hold).

## The cause: the gyro's leftover bias (found 2026-11-15, `cb95e4f`)

The gyro's bias after Android's own calibration is about 0.0003 rad/s,
the same vector in the phone's frame ([-0.0002, -0.0003, about 0] rad/s)
on every stretch between stills on 5 rides.
Carried by the gyro, gravity tilted 1.5 to 2 degrees per leg,
and 15 to 23 degrees over 10 to 30 minutes with no stillness (the phone in hand underground).
Each degree leaks 0.17 m/s^2 along the track.
Standing at stations on Thu Nov 5, 10:06 pm, the along-track reading was -0.7 to -2.8 m/s^2 (should be 0),
matching each leg's mean error, and the bias read -1.2 to -1.9, absorbing it.
Gravity was also 21% too long (11.9 m/s^2) from the first-order turn.

An earlier check ("not a gravity tilt leak", 2026-11-08; stash "item19: gravity tilt leak probe")
looked only at the phone's own stills, where gravity re-learns within 0.5 s, so it missed this.
It had found the live gravity leaking only -0.09 to -0.34 m/s^2 while the bias read -0.29 to -1.59,
and gravity carried by the gyro alone leaking -0.36 to -3.96.
Per-source bias changes are in the stash "item19: bias source probe",
and the newer probes in the stash "item19: gravity and gyro bias probes".

**Fix:** set gravity from the accelerometer's mean while the train stands
(`LiveSpeedEstimator::on_standing`, from `hold_standing`,
in a frame carried by the gyro, since the phone moves in a hand and standings are found up to 25 s late),
and learn the gyro's bias from how far gravity carried by the gyro alone turned away from each still or standing
(`learn_gyro_bias`).

Against the baseline at `664da70`
(212 legs; "falls" is the number of stops where the live speed falls, of 142;
it differs from the earlier 147 because the baseline was about 50 commits older):

| | Under 0.5 of the track | Within 0.7 to 1.3 | Over 1.3 | Median | Falls |
|---|---|---|---|---|---|
| Baseline | 34 | 89 | 58 | 0.98 | 70 |
| With the fix | 31 | 94 | 55 | 0.99 | 73 |

Sweeps move by a few legs between near-identical runs.
Variants tried: gravity at stands only with no GNSS (28 / 94 / 55, falls 74);
no bias learned from stands (34 / 98 / 49, 73); stand bias gain 1000 s (36 / 104 / 46, 77);
300 s (40 / 95 / 50, 69); bias from stills only (34 / 88 / 56, 73);
with the exact rotation (44 / 95 / 46, 75).

## Earlier dead ends, kept so they aren't retried

All were measured before the gyro fix, on the baseline of 30 / 91 / 0.95 and 81 falls of 147:

- Clamping the signed speed at zero once the axis sign is known: falls went from 71 to 55 on the 7 rides.
- Showing a negative signed speed as 0: often a whole leg runs negative with the right shape
  (DeKalb Av, Sun Nov 1, 1:50 am), making it 51 of 136 (from 71).
  Re-checking the axis sign at each departure without GNSS gave 69.
- Keeping the caps from moving the bias: 79 to 73 falls. Resetting the bias at each stillness without GNSS: 79 to 75.
- An exact rotation (instead of the first-order turn `v - (omega x v) dt`, which lengthened gravity and the axis:
  with the phone in hand the axis grew to 1.3 to 1.8 long and gravity about 2 m/s^2 too strong,
  scaling the along-track acceleration up to 1.8 times).
  It kept both at length (axis 1.00, peak bias -2.05 to -1.36) but scored worse:
  falls 81 to 78, under 0.5 30 to 41, within 91 to 78, median 0.95 to 0.81.
  The speed's scale underground had been leaning on the lengthened axis.
- Making the caps update the covariance like an exact measurement (bias unchanged, peak -2.15),
  and allowing no bias moves from caps while a likely stop holds (only delays it).

Also observed: on Thu Nov 5, 10:06 pm, the caps moved the bias, but only following the input,
since the along-track acceleration averaged -0.7 to -2.4 m/s^2 over 30 s for 15 minutes underground;
the live bias pinned the speed at 55 mph through braking into 50 St and 14 St,
and during the Canal St dwell (shown as 0) the estimator ran to -55 mph, dragging the bias down.

What made the speed low with the exact rotation (stash "item19: exact rotation (test passes) with scratch flags",
`data/work/item19bias/`; none reached the baseline):
not the axis (re-measured at each departure from the mean acceleration since the stop,
it already pointed within cosine 0.95 to 1.00 on Sat Nov 7, 5:59 pm),
and not the caps (turning off the leg cap, acceleration ceiling, or anchors left 39 to 49 legs under 0.5).
It was the bias learned underground: with none without GNSS, most of the 15 legs that newly fell under 0.5 recover
(Sat Nov 7, 5:59 pm, 27:59 in: 0.53 to 0.97), but others need it (under 0.5 37, within 76).
The ungated stop and door zeros and the caps swing it by 0.2 to 0.6 m/s^2 at a time
(+0.65 to -0.29 in 4 minutes on Sat Nov 7, 5:59 pm), far more than an accelerometer's bias moves,
and a wrong one drags the speed (-0.15 m/s^2 is 10 m/s over a 75 s leg).

| Variant with exact rotation (under 0.5 / within / median, falls) | Result |
|---|---|
| Plain | 41 / 78 / 0.81, 78 |
| Bias frozen at its last GNSS value | 40 / 72 / 0.88 |
| Bias walk 4 times faster | 48 / 90 / 0.87 |
| Bias walk 0.25 times | 35 / 82 / 0.88, 74 |
| Accelerometer noise 2 times | 43 / 73 / 0.85, 78 |
| Walk 0.25 times and noise 2 times | 38 / 82 / 0.90, 68 |
| Bias held within 0.2 m/s^2 | 43 / 86 / 0.84, 78 |
| Stops not moving the bias | 47 / 67 / 0.82, 77 |
| Caps not moving it either | 37 / 80 / 0.96, 73 |

Letting only measurements of the bias move it (GNSS and the cars), with stops, doors, and caps correcting only the speed
(a Schmidt update; stash "item19: exact rotation with only measurements moving the bias"):
with anchors excluded too, 42 / 74 / 0.89; with anchors still moving it and the bias walk 4 times, 37 / 71 / 0.96;
0.25 times, 36 / 77 / 0.95 (over 1.3: 55, 67, and 61, against 47).
So the stop zeros were absorbing a real error along the track that a frozen bias leaves in the speed.
The gyro bias above is that error.

## What's left

A second cause is still open: the travel axis between departures underground.
Over the 12 s after 74 departures on 6 rides, the train's own acceleration (carried by the gyro) against the axis
had a median |cos| of 0.93, with 30% under 0.83 and 10% under 0.68, and the sign reversed at 43
(the speed shown is its magnitude, so the sign matters little).
The first-order turn lengthening the axis to 1.3 to 1.9 had covered for the lost part,
which is why the exact rotation scored low (along-track change over the departure's speed change:
median 0.95 first order, 0.79 exact).

Setting the axis (unit length) from each departure's acceleration gave 30 / 95 / 58, 70 falls;
keeping the axis's length gave 25 / 101 / 61, 69 (mean |log ratio| 0.514 to 0.477) but more runaways, so it isn't kept;
with the exact rotation, 30 / 91 / 62, 70.
The stash is "item19: gyro bias, gravity at stands, and departure axis experiments with flags".

Open:

- the departure axis together with the runaways' caps, and the exact rotation with it;
- gravity's gyro drift;
- item 27's holds.
