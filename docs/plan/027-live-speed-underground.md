# Item 27: The live speed underground

**State:** closed. Item 64 replaced the live estimator, and has what's left of the live speed underground.
The rider asked: "just fix the live speed" (2026-11-08).

Item 64 later replaced the live estimator without GNSS,
and says to check this item on the next rides.

## How it was scored

`crates/cli/examples/liveratio.rs` compares the live distance with the track's length on each leg
(`skip_still`; `Options::no_live_smoothing` since `534a8bc`, byte-identical and 6 times faster)
over the 37 sessions with legs (`data/work/sessions-with-legs.txt`), about 1 minute at 5 jobs.
Legs are compared with `data/work/cmp_liveratio.py`, matched by session and start.

On 203 matched legs, from the baseline (`d0d7a43` plus the grid) to `f85f5cd`:

| Legs | Before | After |
|---|---|---|
| Within 0.7 to 1.3 of the track | 63 | 82 |
| Over 1.3 (runaways) | 61 | 43 |
| Under 0.5 | 45 | 46 |
| 90th percentile | 2.05 | 1.66 |
| Median | 0.85 | 0.85 |

## Causes found and fixed

- **Held at 0 after a stop** (`4fec3d9`): the departure's surge had to hold 0.5 m/s^2 for 3 s.
  Leaving Fulton St (2 and 3, Mon Oct 26, 8:08 pm) it stepped 1.0 then settled to 0.24 to 0.4,
  so the likely stop held 0 for the whole leg.
  A weaker start (`train_stops::Event::Started`) now only ends a likely stop;
  counted as departures, weak starts added 42 untapped ones at 17 to 29 mph, which were false.
  Against the rider's 354 "train started" taps, `crates/cli/examples/departs2.rs` finds 314.
- **The axis left behind by a turned phone** (`8497e55`): once GNSS set the axis, only tilting turned it.
  A turn of 58 degrees at 1.2 rad/s at 50 St (Sat Nov 7, 5:59 pm) left it 60 to 80 degrees off.
  Turns faster than 0.25 rad/s about the vertical now turn the axis with the phone
  (no train turns faster than 0.18).
- **Caps from known inputs only** (the rider: never from the estimate itself; `988599e`):
  what a train can reach in the time since departure,
  and the fastest any train goes on a leg to the next station its line stops at
  (`track::stations_ahead_m`, the farthest where lines disagree).
  The rider wanted a cap from the average speed, but the leg's own average isn't known live.
- **Recorded peaks on the IRT** (`0c5a27a`, `f85f5cd`): the IRT Capacity Study (STV, July 2020,
  archive.org `irt-capacity-study-final-reportt-redacted`,
  in `data/downloads/speed-capacity-docs-20261108/`) charts event recorder speeds per stretch.
  `python/experiments/irt_digitize.py` and `irt_peaks.py` read 328 stretches from 26 of 28 charts
  into `crates/fusion/data/irt_recorded_peaks.csv`.
  The cap is at most the peak plus the larger of 5 mph and 15%,
  since speed limits changed "somewhat, not massively" since 2018.
- **Anchors** (`19fb8a2`, `2074d2c`): a stop at a named station, or a station the radio names on the way (half weight),
  is a known place, and the estimate's distance against it corrects the bias and speed.
- **GNSS is never capped** (`01c19ce`): the 55 mph cap, acceleration ceiling, and leg cap stand aside
  with GNSS in the last 5 s.
- **Stuck low** (`29984be`): of 46 legs under 0.5, 31 were held at 0 by a likely stop,
  15 integrated too slowly without a hold, and 1 was held by a transfer.
  16 of the 31 were held by a lurch 6 to 20 s after the live departure, with no closing (the motors cutting off),
  so a likely stop within 20 s of a departure no longer holds (live only).
  Under 0.5 went from 46 to 30, within 0.7 to 1.3 from 82 to 91, median from 0.85 to 0.95, over 1.3 from 43 to 47;
  19 legs got nearer by over 0.15, 3 further (4:13 on Mon Oct 26, 8:08 pm, 0.88 to 1.63).
- **A transfer clamping a GNSS speed** (`4178971`): boarding at 30 Av was missed (Tue Nov 3, 6:01 pm),
  and GNSS read 26 to 30 mph shown as 0. The clamp now stands aside with recent GNSS.
- **A walk off at a false stop** (`59b151b`): at Bowery, 44 mph (Thu Nov 5, 10:06 pm),
  a lurch 13 s after leaving (before the Williamsburg Bridge) was kept as a stop,
  and a walk along the M 245 s later counted as walking off at it.
  A stop within 20 s after a departure takes no walk off now.
  These last two took falls to 81 from 79 of 147 stops and held stops to 13 from 16.
- **Gravity tilted by the gyro's leftover bias** (2026-11-15, `cb95e4f`, item 19):
  15 to 23 degrees between stills; gravity is now set while the train stands.
  Under 0.5 34 to 31, within 89 to 94, over 1.3 58 to 55 (baseline `664da70`, 212 legs).
- **The axis off at departures** (2026-11-15, `9d284c4`): item 43's exact rotation took away the lengthened axis
  and uncovered slow integration (under 0.5 31 to 38, median 0.99 to 0.91).
  Of 38 legs under 0.5 at `7e197ba`, 15 were held and 23 integrated too little.
  On 20 of those 23, the departure's 12 s speed change in the gyro's frame was at a median |cos| of 0.56 to the axis
  (against 0.98 on good legs and 0.99 on legs over 1.3).
  Now, without GNSS, a departure's speed change sets the axis when |cos| is under 0.7
  and gravity was set standing at most 40 s before, and the bias starts again (`LiveSpeedEstimator::on_departure`).
  Under 0.5 went from 38 to 26, within from 92 to 100, median 0.91 to 0.95, over 1.3 51 to 53
  (24 legs nearer by over 0.15 in log ratio, 12 further);
  `gnssgap` over 58 rides stayed about the same (133 / 21 / 18 / 2 to 134 / 22 / 18 / 2).
  Without the standing gate, Thu Oct 22, 6:18 pm read 39 mph over GNSS (20:22 in)
  and Sun Nov 1, 1:50 am read 69 mph (68:17 in).

The variants tried for the axis (stash "item27b scratch") all did worse or the same:
every departure 30 / 83 / 65 / 0.99; |cos| under 0.5, 0.6, 0.8 gave 30 / 93 / 53, 29 / 94 / 53, and 30 / 95 / 53;
bias kept 29 / 94 / 55; scaled by the cosine 28 / 96 / 53; reset 28 / 100 / 54;
window 8 s 30 / 97 / 54, 16 s 29 / 99 / 53; phone turning under 0.4 rad/s 29 / 100 / 54
(under 0.5 / within 0.7 to 1.3 / over 1.3, and median where given).

## The held legs, and the speed running away while standing

Not landed (2026-11-15; stash "item27d scratch", `data/work/i27d/`).

Of 14 legs under 0.5 that were held over half the leg, 13 were a likely stop and 1 a transfer.
8 had the closing heard and no departure found
(the surge was under 0.5 m/s^2 or not steady: 0.30 to 0.48 near the taps, none at all on Thu Oct 22, 12:29 am, at 6:56 and 12:16 in),
5 had a departure but a later lurch held again, and 1 had its departure 1 s after the stop.

The runaway while standing isn't new motion:
braking integrates past zero into the station (item 19), and the estimate stands at -18 to -55 mph through the dwell
until the closing confirms the stop. Pinned at 55 mph, the caps drag the bias
(Thu Oct 22, 12:29 am at 19:19: -0.34 to -0.68 m/s^2), and after the closing's zero that bias runs it to 55 mph in 1:00.
After the closing's zero, the 12 closing-heard legs read 0.36 to 3.93 of the track.

Tried (baseline 26 / 100 / 53 / 0.95):

| Change | Result |
|---|---|
| End a likely stop's hold once the estimator reaches 2 m/s after a zero, cap counted from the zero | 19 / 100 / 61 / 0.99 (9 legs nearer, 3 further) |
| The same, counted from the release | 25 / 99 / 53 / 0.94 |
| Set the bias to 0 when gravity is set standing | 32 / 110 / 42 / 0.88 (59 legs nearer, 55 further) |
| Put the bias back to its value at the standing's start | 26 / 100 / 51 / 0.93 |

After a doors zero, the estimate passes 4.5 mph more than 3 s before the "train started" tap at 13 of 168 held stops.
None was kept: the release only moves legs from under 0.5 to over 1.3 until the bias the caps teach while standing is fixed.

## What's left

- **Legs stuck low** (30 under 0.5 at the first count; 26 after the axis fix, 15 of them held):
  held from a stop with no departure found, such as Wed Oct 21, 6:21 pm (11:28, phone in hand);
  lurches 40 to 80 s after departure; slow integration without a hold (15).
  Some are likely stops with the departure missed, held the whole next leg:
  Times Sq to 50 St (Sun Nov 1, 1:50 am: a 2 minute dwell, then a slow pull at 0.2 to 0.4 m/s^2).
  Others are walking or slow pulls into stations, held under 8 mph by the replay.
- Wed Oct 21, 6:21 pm at 13:31 in fell from 1.38 to 0.36 (bias +0.33 at its departure), not traced.
- Undo the caps' bias moves over a standing once it's confirmed, then try the release again.
- **Runaways** (53 legs): more mid-leg anchors (more tagged cells); the 3's charts (F.2-15, F.2-16) don't digitize;
  use the study's average peak speeds (B-8) and measured stop braking (2.11 and 1.83 mph/s, cars 8116 and 8112).
- The MTA's Speed and Capacity Review (mta.info/document/13046) blocks scripted downloads:
  the rider is to save it.
- The rider's note on what works: leaving a station from a correct stop with the phone very still,
  the numbers look accurate by eye (Mon Oct 26, 8:08 pm, at 8:18 pm).
