6. Partly done (`69b80ca`): Lorimer St: stopped 0:48 on arriving. A lurch at 8:02:19 pm, 20 s after leaving
   Bedford Av with no tap (braking taken for a stop, or a slowdown), started the live dwell; the arrival's own
   lurch at 8:03:06 didn't restart it because the L's settling surge 1 s later read as a departure. Now the
   dwell restarts at 8:03:06 (10 s at 8:03:18 in the replay's statuses), but the early one still shows from
   8:02:28: its cell (29256324) is another sector of Bedford Av's site (29256316), so item 7's cue misses it.
   The travel axis's sign braking into Bedford Av (checked, no code change; scored with the untracked scratch
   `crates/cli/examples/signs.rs`, `just sweep signs`, results in `data/work/cmp/signs-*.txt`):
   the live speed should fall over the 10 s before each "train stopped" tap. Over all tapped rides it falls before 43,
   rises before 25, and stays within 1 mph before 40. Of the 25, 7 rise from under 5 mph, which any axis would.
   At Bedford Av on `193658` (8:01:11 pm, 33 to 55 mph), two causes stack:
   a door cycle heard mid-river at 8:00:10 pm zeroed the speed at 47 mph (a false `Doors`, worth its own look);
   and while cruising, the spread axis wanders through sideways and round to backward within seconds,
   because the covariance is centered, so a departure's steady push goes into the mean and only sway is left.
   From the zero, that sideways axis drove the speed negative, and braking along the axis (back to forward by then)
   took it to the limit. Tried, all worse or no better, not committed (patches in `data/work/cmp/`):
   holding the sign by an anchor carried from when it was learned (`sign-anchor.patch`), braking falls 37, rises 30;
   that plus signing again at each departure, on `193658` 4 and 5 (was 5 and 3);
   freezing the spread axis once its sign is known, on `193658`, `011209` and `003357` 19 and 14 (was 24 and 13);
   updating the axis only when one direction holds 3 times the rest of the spread (`axis-gate.patch`), 19 and 13.
   Starts can't score the sign: from rest, the speed rises either way.
   Learning the axis from the push itself, also tried, none better, not committed (patches in `data/work/axis/`;
   baseline at `HEAD` braking falls 43, rises 25, flat 40; starts right 93, wrong 10, flat 11):
   the axis with its sign from the horizontal acceleration summed over the first 10 s after each stop ends
   and leaky-summed (8 s) up to each stop, kept only when at least 2 m/s and 60% of the summed magnitude,
   the spread no longer turning it after (`push.patch`), braking 43, 27, 38: the phone is rarely still long enough
   to mark a stop (9 pushes on `193658`); the same also starting a push at each door closing (`push2.patch`),
   39, 24, 45; at each start surge and stopping lurch from `crate::stops` instead (`surge.patch`), 34, 27, 47;
   the spread's covariance uncentered, 28, 30, 50.
   The false door cycle mid-river on `193658` (opening 7:59:22, closing 8:00:05 pm, found 8:00:10) has no lurch
   or start surge around it, like several real ones; scored with the scratch `crates/cli/examples/doorscore.rs`
   (`DUMP=1 just sweep doorscore`, `data/work/axis/doors-base.txt`): of 251 cycles on all rides, 137 near a tap.
   The quietest 5 s of the cycle (median of 1 s stds of `|a|`) was 0.37 m/s^2 there, but real cycles reach 0.38
   to 0.98 (rider handling), so vibration doesn't separate it; no change made.
   Cycles whose quietest 5 s is over 1.0 (25, none near a tap, mostly the rider walking) could be dropped by it.
