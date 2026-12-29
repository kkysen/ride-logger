27. The live speed underground (rider, 2026-11-08: "just fix the live speed"). Mostly done (2026-11-08), not on the phone.
    Scored by `crates/cli/examples/liveratio.rs` (live distance over track length per leg; `skip_still`,
    `Options::no_live_smoothing` since `534a8bc`, byte-identical and 6x faster), over the 37 sessions with legs
    (`data/work/sessions-with-legs.txt`) at 5 jobs: about 1 minute. Compare with `data/work/cmp_liveratio.py`
    (legs matched by session and start). On 203 matched legs, baseline (`d0d7a43` plus the grid) to now (`f85f5cd`):
    within 0.7 to 1.3 of the track 63 to 82, runaways over 1.3 61 to 43, 90th percentile 2.05 to 1.66,
    under 0.5 45 to 46, median 0.85 to 0.85.
    Causes found and fixed:
    - Held at 0 after a stop (`4fec3d9`): the departure surge must hold 0.5 m/s^2 for 3 s; leaving Fulton St (2/3,
      Mon Oct 26, 8:08 pm) it stepped 1.0 then settled to 0.24 to 0.4, so the likely stop held the speed at 0 the
      whole leg. A weaker start (`train_stops::Event::Started`) now ends a likely stop only; counted as departures,
      weak starts added 42 untapped departures at 17 to 29 mph (false; `missed_stop` would add stops).
      Scored against the rider's 354 "train started" taps by `crates/cli/examples/departs2.rs`: 314 found.
    - Axis left behind by a phone turned in a hand (`8497e55`): once GNSS sets the axis, only tilting turned it;
      58 deg at 1.2 rad/s at 50 St (Sat Nov 7, 5:59 pm) left it 60 to 80 deg off. Faster than 0.25 rad/s about the
      vertical (no train turns over 0.18) now turns the axis with the phone.
    - Caps from known inputs only (rider: never the estimate itself; `988599e`): what a train reaches in the time
      since the departure, and the fastest any train goes on a leg to the next station its line stops at
      (`track::stations_ahead_m`, the farthest where lines disagree). Rider wanted an average-speed cap; with only
      accurate inputs, the leg's own average isn't known live.
    - IRT recorded peaks (`0c5a27a`, `f85f5cd`): the IRT Capacity Study (STV, July 2020, archive.org
      `irt-capacity-study-final-reportt-redacted`, in `data/downloads/speed-capacity-docs-20261108/`) charts event
      recorder speeds per stretch; `python/experiments/irt_digitize.py` and `irt_peaks.py` read 328 stretches from
      26 of 28 charts into `crates/fusion/data/irt_recorded_peaks.csv`; the cap is at most the peak plus the more of
      5 mph and 15% (speed limits changed since 2018 "somewhat, not massively").
    - Anchors (`19fb8a2`, `2074d2c`): a stop at a named station, or a station the radio names on the way (half
      weight), is a known place; the estimate's distance against it corrects the bias and speed.
    - GNSS is never capped (`01c19ce`): the 55 mph cap, the acceleration ceiling and the leg cap stand aside with
      GNSS in the last 5 s.
    - Stuck low (`29984be`): of the 46 legs under 0.5, 31 were held at 0 by a likely stop, 15 integrated too slowly
      with no hold, 1 by a transfer. 16 of the 31 held by a lurch 6 to 20 s after the live departure, no closing
      heard (motoring cut off); a likely stop within 20 s of a departure no longer holds (live only: the stop
      records never kept them). Under 0.5 46 to 30, within 0.7 to 1.3 82 to 91, median 0.85 to 0.95,
      over 1.3 43 to 47; 19 legs nearer the track by over 0.15, 3 further (4:13 on Mon Oct 26, 8:08 pm, 0.88 to 1.63).
    - Held at 0 then released (2026-11-08, `brakecause`, 147 stops): of the 16, 9 by a likely stop and 7 by a transfer.
      A transfer clamped a GNSS speed: boarding at 30 Av missed (Tue Nov 3, 6:01 pm), GNSS read 26 to 30 mph
      shown as 0; with GNSS in the last 5 s the clamp stands aside (`4178971`).
      Bowery at 44 mph (Thu Nov 5, 10:06 pm): a lurch 13 s after leaving, before the Williamsburg Bridge,
      was kept as a stop, and a walk along the M 245 s later counted as walking off at it;
      a stop within 20 s after a departure takes no walk off now (`59b151b`, offline too).
      Falls 79 to 81 of 147, held 16 to 13; `liveratio` unchanged (30 under 0.5, 91 within, median 0.95, 47 over).
      Open: likely stops with the departure missed, held the whole next leg: Times Sq to 50 St
      (Sun Nov 1, 1:50 am, 2 min dwell, then a slow pull at 0.2 to 0.4 m/s^2, under the surge's 0.5 and the weak start);
      the rest held under 8 mph by the replay (walking, slow pulls into stations).
    Open: stuck-low legs (30 under 0.5): held from a stop with no departure found, offline or live
      (the leg starts at the stop: Wed Oct 21, 6:21 pm, 11:28, the phone in hand); lurches mid-leg 40 to 80 s
      after the departure; slow integration without a hold (15);
    runaways (47): more mid-leg anchors (more tagged cells); the 3's charts (F.2-15, F.2-16) don't digitize;
    use the study's average peak speeds (B-8) and measured stop braking (2.11 and 1.83 mph/s, cars 8116, 8112).
    The MTA's Speed and Capacity Review (mta.info/document/13046) blocks scripted downloads: the rider is to save it.
    The rider's note on what works: with the phone very still, leaving a station from a correct stop,
    the numbers look accurate by eye (Mon Oct 26, 8:08 pm, at 8:18 pm).
    Gravity underground (2026-11-15, `cb95e4f`, item 19): the gyro's leftover bias tilted gravity
    15 to 23 deg between stills; now set while the train stands and the bias learned. Under 0.5 34 to 31,
    within 89 to 94, over 1.3 58 to 55 (baseline `664da70`, 212 legs). The axis between departures is item 19's open part.
    The axis off at departures (2026-11-15, `9d284c4`, not on the phone): item 43's exact rotation took the
    lengthened axis away (under 0.5 31 to 38, median 0.99 to 0.91), uncovering slow integration.
    Of the 38 legs under 0.5 at `7e197ba`, 15 were held (a likely stop or transfer over half the leg; the estimator
    itself pinned at the cap through the dwell, as at Elmhurst Av on Tue Oct 20, 6:41 pm) and 23 integrated too little.
    On 20 of those 23 with a departure, its 12 s speed change in the gyro's frame lay at median |cos| 0.56 to the
    axis (10 under 0.6), against 0.98 on the legs within 0.7 to 1.3 and 0.99 on those over 1.3;
    the bias was a real drag on only 4 or 5 (+0.24 m/s^2 after the doors zero at Elmhurst Av).
    Now, without GNSS, a departure's speed change sets the axis when |cos| is under 0.7 and gravity was set at a
    standing at most 40 s before, and the bias starts again (`LiveSpeedEstimator::on_departure`).
    `liveratio` under 0.5 38 to 26, within 0.7 to 1.3 92 to 100, over 1.3 51 to 53, median 0.91 to 0.95
    (24 legs nearer by over 0.15 in log ratio, 12 further); `gnssgap` (58 rides) 133 / 21 / 18 / 2 to 134 / 22 / 18 / 2.
    Variants (`liveratio`; stash "item27b scratch"): ungated, every departure (item 19's) 30 / 83 / 65 / 0.99;
    |cos| under 0.5, 0.6, 0.8: 30 / 93 / 53, 29 / 94 / 53, 30 / 95 / 53; bias kept 29 / 94 / 55, scaled by the cos
    28 / 96 / 53, reset 28 / 100 / 54; window 8 s 30 / 97 / 54, 16 s 29 / 99 / 53; phone turning under 0.4 rad/s
    29 / 100 / 54. Without the standing gate, Thu Oct 22, 6:18 pm (20:22 in) read 39 mph over GNSS
    and Sun Nov 1, 1:50 am 69 mph (68:17 in), from axes set with the phone turning 0.5 rad/s and gravity 63 s old.
    Open: the 26 left under 0.5, 15 of them held (the hold, and the estimator running to the cap while standing);
    Wed Oct 21, 6:21 pm at 13:31 in fell 1.38 to 0.36 (bias +0.33 at its departure; not traced); runaways (53).
    The held legs and the standing runaway (2026-11-15, not landed; stash "item27d scratch", `data/work/i27d/`):
    of the 14 legs under 0.5 held over half the leg, 13 are a likely stop, 1 a transfer.
    8 had the closing heard and no departure found: the start surge was under 0.5 m/s^2 or not steady
    (0.30 to 0.48 near the taps; none at all on Thu Oct 22, 12:29 am at 6:56 and 12:16), the phone in hand;
    5 had a departure but a later lurch held again; 1 had its departure 1 s after the stop, within `DEPART_AFTER_STOP_S`.
    The standing runaway is not new motion: braking integrates past zero into the station (item 19)
    and the estimate stands at -18 to -55 mph through the dwell, with nothing measuring the speed
    until the closing confirms the stop; pinned at 55 mph, the caps drag the bias
    (Thu Oct 22, 12:29 am at 19:19: -0.34 to -0.68 m/s^2), and after the closing's zero that bias runs it 0 to 55 mph in 1:00.
    After the closing's zero the estimator does see the pull-away: from there to the leg's end,
    the 12 closing-heard legs read 0.36 to 3.93 of the track (3 within 0.7 to 1.3, 3 at 0.6 to 0.7, 4 over 1.3).
    Tried (`liveratio` under 0.5 / within 0.7 to 1.3 / over 1.3 / median; baseline 26 / 100 / 53 / 0.95):
    a likely stop's hold ends once, after a zero since the stop and without GNSS, the estimator reaches 2 m/s,
    the leg cap counted from the zero: 19 / 100 / 61 / 0.99 (9 legs nearer by 0.15 in log ratio, 3 further);
    from the release itself (the time cap then too low): 25 / 99 / 53 / 0.94.
    After a Doors zero the estimate passes 4.5 mph more than 3 s before the "train started" tap at 13 of 168 held stops.
    The bias set to 0 when gravity is set at a standing: 32 / 110 / 42 / 0.88, but 59 legs nearer and 55 further;
    the bias put back to its value at the standing's start: 26 / 100 / 51 / 0.93.
    Not kept: the release only moves legs from under 0.5 to over 1.3 until the bias the caps teach while standing is fixed.
    Open: undo the caps' bias moves over a standing once it's confirmed, then the release again.
