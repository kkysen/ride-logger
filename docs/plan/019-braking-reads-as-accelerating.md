19. Braking into a station often shows as accelerating (Thu Oct 29, 1:23 am).
    Done in part (2026-11-08, `e5b11a3`), not on the phone: the replay's acceleration was the two passes' rates
    combined by the speed's weights, which change along the way, before the speeds are bounded and held to the track;
    at 18 St it read up to +2.2 m/s² while the shown speed fell from 18 to 4 mph.
    Now it's the shown speed's own slope over about a second each side (`accel_from_speeds`); speeds unchanged.
    Checked with `crates/cli/examples/brakesign.rs` (scratch, `skip_still`), the 20 s before each stop on 7 rides
    (Thu Oct 29, 11:07 pm to Sat Nov 7, 5:59 pm, 136 stops): samples where the replay's speed falls but its acceleration
    reads positive went from 74 to 38.
    Open: the live acceleration's sign was already right (the rate of the live speed shown); what's wrong is the live
    speed itself, which rises into many stops: it falls over those 20 s at only 79 of 147 stops (8 of 11 on Thu Oct 29).
    Underground, braking integrates past zero and the shown magnitude climbs again (18 St, 96 St on Thu Oct 29),
    or the live speed is stuck low then rises (item 27).
    Clamping the signed speed at zero once the axis sign is known was tried and dropped: on those 7 rides,
    stops where the live speed falls went from 71 to 55.
    The replay also reads positive where its speed itself rises before a stop (Sat Nov 7, 2:29 pm).
    Looked into (2026-11-08), nothing kept: `crates/cli/examples/brakecause.rs` (scratch, `no_live_smoothing`,
    same counts as `brakesign`) buckets the 68 of 147 stops where the live speed doesn't fall:
    30 where the replay itself speeds up in the window or the live speed runs away with no braking seen,
    16 held at 0 by a likely stop or transfer then released (some moving: Bowery at 44 mph on Thu Nov 5, 10:06 pm;
    item 27's hold), 9 with no approach (the replay under 3 mph), 8 crossing zero then rising, 5 pinned at the cap.
    The signed speed below zero isn't braking past the stop: often the whole leg runs negative with the right shape
    (DeKalb Av, Sun Nov 1, 1:50 am), so showing it as 0 made it 51 of 136 (from 71);
    re-checking the axis sign at each departure without GNSS, 69.
    The cap: on Thu Nov 5 the bias reaches -1 to -2 m/s^2 underground (a gravity tilt leak, not the accelerometer)
    and pins the speed at 55 mph through braking into 50 St and 14 St.
    Keeping the caps from moving the bias: 79 to 73; resetting the bias at each stillness without GNSS: 79 to 75.
    Not a gravity tilt leak (checked 2026-11-08, stash "item19: gravity tilt leak probe"):
    at each stop 2 s still, the accelerometer's mean against gravity as carried into the stop, along the axis.
    On Thu Nov 5, 10:06 pm, at the three underground stops 24 to 36 min from GNSS,
    the live gravity leaked -0.09, -0.10 and -0.34 m/s^2 while the bias read -1.59, -0.67 and -0.29;
    gravity carried by the gyro alone since the last stop leaked -1.49, -3.96 and -0.36 (the gyro's drift),
    so the 600 s time constant helps and dropping it would make it worse.
    Where the bias comes from (2026-11-08, stash "item19: bias source probe"; per-second bias changes by source):
    on Thu Nov 5, 10:06 pm, the caps move it (55 mph cap, leg cap, acceleration ceiling), but they follow
    the input: the along-axis acceleration itself averages -0.7 to -2.4 m/s^2 over 30 s for 15 min underground.
    Two causes: the first-order turn `v - (omega x v) dt` lengthens gravity and the travel axis each sample,
    so with the phone in hand the axis grew to 1.3 to 1.8 long and gravity about 2 m/s^2 too strong,
    scaling the along-track acceleration up to 1.8x; and gravity's direction drifting with the gyro.
    An exact rotation keeps both at length (axis 1.00, peak bias -2.05 to -1.36) but scored worse:
    falls 81 to 78 of 147, `liveratio` under 0.5 30 to 41, within 91 to 78, median 0.95 to 0.81,
    so the speed's scale underground had been leaning on the lengthened axis; not kept.
    Also not kept: the caps updating the covariance like an exact measurement (bias unchanged, peak -2.15),
    and no cap bias moves while a likely stop holds (only delays it).
    During the Canal St dwell (shown 0), the estimator's own speed ran to -55 mph and the caps pulled the bias down.
    Open: the exact rotation with the speed's scale found elsewhere (the leg cap, anchors), gravity's gyro drift,
    and item 27's holds.
    With the exact rotation in, what makes the speed low (2026-11-08, stash "item19: exact rotation (test passes)
    with scratch flags", `data/work/item19bias/`; nothing kept, none reached the baseline):
    not the axis: re-measured at each departure from the mean acceleration since the stop,
    it already pointed within cos 0.95 to 1.00 on Sat Nov 7, 5:59 pm;
    not the caps: with the leg cap, the acceleration ceiling or the anchors off, under 0.5 stays 39 to 49.
    It's the bias learned underground: with no bias without GNSS, most of the 15 legs that newly fell under 0.5
    recover (Sat Nov 7, 5:59 pm, 27:59 in: 0.53 to 0.97), but others need it (under 0.5 37, within 76).
    The ungated stop and door zeros and the caps swing it by 0.2 to 0.6 m/s^2 at a time
    (+0.65 to -0.29 in 4 min on Sat Nov 7, 5:59 pm), far more than an accelerometer bias moves,
    and a wrong one drags the speed (-0.15 m/s^2 is 10 m/s over a 75 s leg).
    Scores (`liveratio` under 0.5 / within / median, `brakecause` falls; baseline 30 / 91 / 0.95, 81):
    exact rotation 41 / 78 / 0.81, 78; bias frozen at its last GNSS value 40 / 72 / 0.88;
    bias walk x4 48 / 90 / 0.87; x0.25 35 / 82 / 0.88, 74; accel noise x2 43 / 73 / 0.85, 78;
    walk x0.25 and noise x2 38 / 82 / 0.90, 68; bias held within 0.2 m/s^2 43 / 86 / 0.84, 78;
    stops not moving the bias 47 / 67 / 0.82, 77; nor the caps 37 / 80 / 0.96, 73.
    A bias that only measurements of it move (GNSS, the cars), with the exact rotation (2026-11-08,
    stash "item19: exact rotation with only measurements moving the bias"; `liveratio` only, nothing kept):
    stops, doors and caps correcting only the speed (a Schmidt update: the bias and its variance kept),
    and the anchors too, 42 / 74 / 0.89; anchors still moving it, with the bias walk x4, 37 / 71 / 0.96;
    x0.25, 36 / 77 / 0.95 (over 1.3: 55, 67, 61, against 47).
    So the stop zeros were absorbing a real along-axis error that a frozen bias leaves in the speed.
    Open: what that error is (gravity's gyro drift, the axis between departures), rather than tuning the bias.
    Found (2026-11-15, `cb95e4f`, not on the phone): the gyro's bias left after Android's calibration,
    about 0.0003 rad/s, the same vector in the phone's frame ([-0.0002, -0.0003, ~0] rad/s) on every
    interval between stills on 5 rides. Carried by the gyro, gravity tilted 1.5 to 2 deg per leg,
    and 15 to 23 deg over 10 to 30 min with no stillness (the phone in hand underground);
    each degree leaks 0.17 m/s^2 along the track. Standing at stations on Thu Nov 5, 10:06 pm,
    the along-axis reading was -0.7 to -2.8 m/s^2 (should be 0), matching each leg's mean error,
    and the bias read -1.2 to -1.9, absorbing it; gravity was also 21% too long (11.9 m/s^2, the first-order turn).
    The old "not a gravity tilt leak" probe looked only at the phone's own stills, where gravity re-learns
    in 0.5 s, so it missed it. Probes: stash "item19: gravity and gyro bias probes".
    Fixed at the cause: gravity set from the accelerometer's mean while the train stands
    (`LiveSpeedEstimator::on_standing`, from `hold_standing`, in a gyro-carried frame since the phone moves in a hand
    and standings are found up to 25 s late), and the gyro's bias learned from how far gravity carried by the gyro
    alone turned away from each still or standing (`learn_gyro_bias`).
    Baseline at `664da70` (the plan's 30 / 91 / 0.95 / 48, 81 of 147 was about 50 commits older):
    `liveratio` 212 legs, under 0.5 34, within 0.7 to 1.3 89, over 1.3 58, median 0.98;
    `brakecause` falls 70 of 142. Now 31 / 94 / 55 / 0.99, falls 73.
    Variants (sweeps move by a few legs between near-identical runs): gravity at stands only with no GNSS
    28 / 94 / 55, 74; no bias learned from stands 34 / 98 / 49, 73; stand bias gain 1000 s 36 / 104 / 46, 77;
    300 s 40 / 95 / 50, 69; bias from stills only 34 / 88 / 56, 73; with the exact rotation 44 / 95 / 46, 75.
    A second cause, open: the travel axis between departures underground. Over the 12 s after 74 departures
    on 6 rides, the train's own acceleration (gyro-carried) against the axis: median |cos| 0.93, 30% under 0.83,
    10% under 0.68, and the sign reversed at 43 (the speed shown is its magnitude, so the sign matters little);
    the first-order turn lengthening the axis to 1.3 to 1.9 had covered the lost part, which is why the exact
    rotation scored low (along over the departure's speed change, median 0.95 first order, 0.79 exact).
    Setting the axis (unit length) from each departure's acceleration: 30 / 95 / 58, 70;
    keeping the axis's length 25 / 101 / 61, 69 (mean |log ratio| 0.514 to 0.477) but more runaways, so not kept;
    with the exact rotation 30 / 91 / 62, 70. Stash "item19: gyro bias, gravity at stands, and departure axis
    experiments with flags". Open: the departure axis with the runaways' caps, and the exact rotation with it.
    On the phone in 0.1.26 (installed 2026-11-15, 1:02 pm, from `aba369f`).
