# Item 39: More false stops on 0.1.18

**State:** done (2026-12-26, `353f577`, see item 30), not on the phone when written.

## The report

"seems to be detecting way more false stops now" (Sun Nov 8, 2:40 pm, at 3:27 pm), on 0.1.18.

## The check (2026-11-09): no regression

The pass rules (`cb3d2db`, `03f018d`) and item 30's curve rule came after 0.1.18, so weren't on the phone.
Replayed (`skip_still`) at 0.1.16 (`9a6ea7e`), 0.1.17 (`91e5506`), and 0.1.18 (`40e18ab`),
in worktrees under `data/work/wt39-*`:

| Version | Stops backed, unbacked, 2:40 pm | Same, 9:29 pm |
|---|---|---|
| 0.1.16 | 13 and 13 | 8 and 8 |
| 0.1.17 | 16 and 10 | 8 and 5 |
| 0.1.18 | 16 and 10 (identical to 0.1.17) | 8 and 5 |

So 0.1.16 had more false ones.
Live as shown (`data/work/livestops.rs`), the difference between 0.1.17 and 0.1.18 comes from `4fec3d9`'s
weak start ending false holds: at 3:01:51, 3:10:57, and 3:19:18 pm a lurch at 34 to 47 mph held 0 for
105 to 138 s; now it holds 27 to 93 s, then shows the train moving, then the true stop.
That means more stops seen, but less time wrong.

This ride's rate was high (10 of 26 unbacked, against 99 of 453 over 37 rides),
and its unbacked lurches were mid-leg at 34 to 47 mph live with no closing
(3:01:51, 3:15:41, 3:19:18, 3:26:02, and 3:27:17 pm, the note's time),
while tapped stops at 3:14:47, 3:25:03, and 3:30:17 pm came in at 30 to 42 mph live too,
so the speed before didn't tell them apart (item 30's kind).
Item 30's fix removed them.
