# Item 6: The dwell at Lorimer St, and the speed's sign at Bedford Av

**State:** partly done (`69b80ca`).

## The problems

1. Arriving at Lorimer St on the L, the app already read "stopped 0:48".
2. Braking into Bedford Av on `193658`, the live speed rose from 33 to 55 mph (8:01:11 pm).

## Lorimer St

A lurch at 8:02:19 pm, 20 s after leaving Bedford Av, with no tap
(braking taken for a stop, or a slowdown), started the live dwell.
The arrival's own lurch at 8:03:06 didn't restart it,
because the L's settling surge 1 s later read as a departure.

Now the dwell restarts at 8:03:06 (10 s at 8:03:18 in the replay's statuses),
but the early one still shows from 8:02:28.
Its cell (29256324) is another sector of Bedford Av's site (29256316),
so item 7's cue misses it.

## Bedford Av

Two causes stack:

- A door cycle heard in the middle of the river at 8:00:10 pm zeroed the speed at 47 mph (a false closing).
- While cruising, the travel axis wanders through sideways and round to backward within seconds,
  because the spread it's learned from is centered,
  so a departure's steady push goes into the mean and only sway is left.

From that zero, the sideways axis drove the speed negative,
and braking along the axis (back to forward by then) took it to the limit.

The axis's sign was checked over all tapped rides
(untracked scratch `crates/cli/examples/signs.rs`, `just sweep signs`, results in `data/work/cmp/signs-*.txt`).
In the 10 s before each "train stopped" tap the live speed should fall:
it falls before 43, rises before 25 (7 of them from under 5 mph, which any axis would do), and stays within 1 mph before 40.

## What didn't work

Everything below was no better or worse, and isn't committed (patches in `data/work/cmp/`):

| Change | Falls / rises |
|---|---|
| Baseline | 43 / 25 |
| Hold the sign by an anchor carried from when it was learned (`sign-anchor.patch`) | 37 / 30 |
| Freeze the spread's axis once its sign is known (on `193658`, `011209`, `003357`) | 19 / 14, from 24 / 13 |
| Update the axis only when one direction holds 3 times the rest of the spread (`axis-gate.patch`) | 19 / 13 |

The first of these, plus signing again at each departure, gave 4 and 5 on `193658`, against 5 and 3.
Starts can't score the sign: from rest, the speed rises either way.

Learning the axis from the departure's push was also tried (patches in `data/work/axis/`),
with braking falls, rises, and flat counts, and starts that were right, wrong, or flat:

| Change | Braking falls / rises / flat |
|---|---|
| Baseline at `HEAD` | 43 / 25 / 40 (starts: 93 right, 10 wrong, 11 flat) |
| Axis and sign from the acceleration over 10 s after a stop and a leaky 8 s sum before one (`push.patch`) | 43 / 27 / 38 |
| Also a push at each door closing (`push2.patch`) | 39 / 24 / 45 |
| At each start surge and stopping lurch from `crate::stops` instead (`surge.patch`) | 34 / 27 / 47 |
| The spread's covariance uncentered | 28 / 30 / 50 |

The phone is rarely still long enough to mark a stop: `push.patch` found 9 pushes on `193658`.

## The false door cycle

On `193658` (opening 7:59:22, closing 8:00:05 pm, found 8:00:10),
there's no lurch or start surge around it, as is true of several real ones.
Scored with the scratch `crates/cli/examples/doorscore.rs`
(`DUMP=1 just sweep doorscore`, `data/work/axis/doors-base.txt`):
of 251 cycles on all rides, 137 are near a tap.
The quietest 5 s of this cycle (median of 1 s standard deviations of `|a|`) was 0.37 m/s^2,
but real cycles reach 0.38 to 0.98 from the rider handling the phone,
so vibration doesn't tell them apart, and nothing changed.
Cycles whose quietest 5 s is over 1.0 (25 cycles, none near a tap, mostly walking) could be dropped by it.

## What's left

- The early dwell at Lorimer St still shows.
- The travel axis's sign can still come out wrong.
- The false door cycle in mid-river is unexplained.

Item 64 later replaced the live estimator without GNSS.
