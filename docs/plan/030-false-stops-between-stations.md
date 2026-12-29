# Item 30: False stops between stations

**State:** partly done (mostly done 2026-12-26, `353f577`).

## The problem

The app marks stops between stations where the train didn't stop.
(Item 7 finds real stops between stations; these are wrong ones.) From notes:

- A station stop in the middle of the Joralemon tunnel, though the train surely moved on
  (Mon Oct 26, 1:38 pm, at 1:43 pm).
- Mon Oct 26, 8:08 pm: after Borough Hall (8:16 pm), right before Wall St on the curve (8:20 pm),
  and right before Canal St, with false walking after it, on the express 2 (8:27 pm).
- Tue Oct 27, 10:04 pm: after leaving 138 St (10:17 pm), then a true stop in the tunnel,
  and before West Farms Sq (10:36 pm).

## The six, classified

Scored by the untracked scratch `crates/cli/examples/falsestops.rs` (`skip_still`, 37 rides with legs),
with rules in `crates/fusion/src/stops.rs` (`CURVE_RAD_S`).

**A curve's pull read as braking** (fixed): before Wall St (8:19:49 pm), turning 0.13 rad/s at about 7 m/s,
with a lurch of 0.92 m/s^2.
A lurch while turning 0.08 to 0.25 rad/s now counts as a stop only with a closing heard (no likely hold live).

| Measure | Before | After |
|---|---|---|
| Stops with no tap and no closing | 109 | 99 |
| Stops backed by a tap or closing | 356 | 354 (the 2 lost had only an "at station" tap) |
| Tapped stops found / missed | 239 of 303 / 82 | the same |
| Legs under 0.5, within 0.7 to 1.3, over 1.3 (of 204, then 205) | 91 within, 48 over | 31 under, 93 within, 49 over; median 0.95 to 0.97 |

(The two lost are Tue Oct 20, 6:41 pm, at 7:26 pm, and Tue Oct 20, 9:44 pm, at 9:55 pm.)

**Slowing mid-leg, a lurch with no closing and no turn:** before Canal (8:26:49 pm), after 138 St (10:16:58 pm),
and after Borough Hall (8:16:18 pm, 34 s after a hold at 8:15:44 pm).
Nothing told these from real stops with no closing heard (tapped ones at 1:52:30 pm and 11:41:09 pm look the same).

**A closing heard at speed:** Joralemon (1:41:51 pm, 39 mph, cell 29950588 in the tube),
and before West Farms Sq (10:35:43 pm, 17 mph). These are false door cycles.

## What fixed most of it

What tells them apart is the phone itself (item 64):
if it keeps shaking as on a moving train after the lurch, it's a stop only with a closing heard,
or the rider walking off.
Over 75 rides, untapped stops with no doors at over 3 mph fell from 39 to 15.
The stops before Canal St, after Borough Hall, and those of Sun Nov 8, 2:40 pm (item 39) are gone.

## What's left

- A closing heard at speed (13 of the 15 are over 3 mph).
- Item 31 has another cause: no lurch is found at all at 10:29 and 10:32 pm,
  and the subway flag drops at each station there (10:26 to 10:45 pm), so no likely hold.
