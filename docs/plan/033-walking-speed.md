# Item 33: Walking speed far too high

**State:** partly done. The live part is done (2026-11-08), not on the phone when written; offline is open.

## The problem

"walking 55 mph" (Mon Oct 26, 8:08 pm, at 8:41 pm),
and 6.7 mph shown while walking at a normal pace with GNSS Doppler (Tue Oct 27, 5:23 pm, at 5:33 pm).
Both were the rider walking off a train underground.

## Why

A likely stop held the shown speed at 0 while the IMU alone ran on (38 mph by 8:41:10 pm).
One window of steps since the stop released the hold and showed the runaway, 39 to 55 mph, with mode "walking"
(8:41:17 pm), and 43 to 47 mph from 5:32:37 pm.
Walking is measured only after 6 windows (24 s), and between trains the cap was 3 m/s,
the 6.7 mph shown at 5:33:10 pm before GNSS came back at 5:33:38 pm.
With GNSS, the walk read 2 to 4 mph.

## The fix (live)

Without recent GNSS, after a likely stop with steps since, or between trains,
the live speed shows at most the rider's fastest pace on foot:
`WALK_MAX_MPS` 2.3 m/s (5 mph) walking and `RUN_MAX_MPS` 6.7 m/s (15 mph) running.
It's now the one pair of on-foot limits, offline gap holds included (they were 2.6 and 4.5 m/s).
Both cases show 5.1 mph.

`liveratio` at these caps (205 legs) is unchanged: 31 under 0.5, 93 within 0.7 to 1.3, median 0.97, 49 over 1.3.
At the first caps tried (1.4 and 3 m/s), 9 legs got shorter and one (236 s, averaging 5.4 mph)
dropped from 0.67 to 0.34 (peak 13.6 to 7.4 mph).

## What's left

Offline, the smoothed speed walking off at 8:41 pm still runs 14 to 30 mph (8:40:54 to 8:42:20 pm);
on Tue Oct 27 it reads 4 to 6 mph.
Offline has no hold between trains. Adding one, or measuring walking sooner,
is for the rider to approve, since it would be a difference between live and offline.
