64. The speed underground (rider, 2026-12-26: "I want underground speed to actually be good", with the rides above ground as the control).
    Done (`738b57a`), not on the phone: `strapdown.rs`, inertial navigation between stops, in place of a learned travel axis and bias.
    It replaces the live estimator wherever there's no GNSS; items 19, 27, and 52 were its axis and bias, so check them on the next rides.
    Scored with all GNSS hidden, against satellite speeds on 70 legs above ground (75 rides; the constants were chosen on the same rides):
    replayed median error 4.57 to 0.50 mph, 90th percentile 19.8 to 3.8; live 7.27 to 2.43, 90th percentile 25.7 to 17.0.
    Live distance within 0.7 to 1.3 of the track over 373 legs: 42% to 74%.
    What mattered most, in order:
    - Zero velocity at each stop, measuring gravity and the gyro's bias together, and only while the phone is steady:
      a stop's record can run past its departure, and gravity learned while pulling away spoils the next leg.
    - Dropping stops the rest of the ride contradicts (a lurch at 17 mph before Times Sq on Tue Oct 20, 3:14 pm).
    - Telling a standing train from 5 s of stillness: the shaking, the turning, the magnetic field, and the air pressure.
      Over 4 for 54% of standing seconds, 0.3% of those at 5 to 15 mph, none faster.
      Fitted to the taps alone it called slow, steady trains above ground standing (the J at 8 to 14 mph); satellite speeds fixed that.
    Tried and dropped: a heading state holding sideways speed to 0 (`data/work/i64/strapdown.heading.rs`):
    drift at stops 14.5 to 9.4 mph, but the live distance fell from 0.97 to 0.90 of the track, as a wrong heading eats speed.
    Track lengths agree with GNSS to about 1% over 49 legs, so a leg far off its track has a wrong stop or station.
    Open:
    - The live speed just after a stop: still over 2 mph 10 s after 40% of the "train stopped" taps (35% before), over 10 mph 19% (25% before).
      Before a stop is known, the live speed has drifted by a median 14 mph over the leg.
    - Stops: done for missed and false ones (items 30, 39, 55, `353f577`), and early ones (`f1ba75c`):
      braking that eases on the way in looked like the stop, so 37 of 420 legs ended over 5 s before the train stood.
      75 s after, the smoothed speed tells whether the train rode on, and the stop moves to where it stood.
      Recorded at over 8 mph: 59 to 25; tapped stops within 2 s 421 of 518 (from 406), within 10 s 462 (from 447).
      Left: about a dozen still over 10 s early, some with a closing heard at speed.
      Listed twice, a few seconds apart, 49 times over 75 rides: a stop guessed or moved before its lurch was decided on. Fixed: 1 left.
      Standing still after a leg the live speed missed or that was crawled, done (2026-12-26): tapped stops with none listed 42 to 36 of 518,
      and to 33 with those where the smoothed speed stood 15 s or more between two others.
      By then 29 were left (item 31), and 14 had the replayed speed at 0 there: mostly no stillness found, or steps just before (`data/work/i64/missctx.py`, `whymiss.py`).
      Those the rider got off at, done (`e105ff4`): the walk off was taken for leaving the stop before, though the train had ridden on. 29 to 24.
      Then to 23: York St (Thu Oct 22, 6:18 pm) was found to the second, then left out as the departure's pull fading.
      The other stops found and left out were at speed, rightly (`data/work/i64/leftout.py`).
      Of those left, a few are listed 26 to 40 s late, as the speed is still high coming in (Bedford Av, Canal St, Crown Hts-Utica Av).
      A false stop 6 s after leaving Hoyt-Schermerhorn Sts (Fri Nov 27, 6:20 pm), with doors heard, is older than these.
    - Legs far off their track's length: 61 of 420 to 30 of 445. With GNSS above ground, most such legs have a wrong stop or station, not speed.
      Long legs the speed sags over are now held to the track by its sigmas (`c563a15`): 90th percentile 3.53 to 3.09 mph.
    - Waiting for a train, the speed drifted to the 55 mph cap, and the next train left at that (item 52). Done (`273968a`):
      once the rider has left, the filter is told they were on foot. Live median 2.43 to 2.26 mph, 90th percentile 16.95 to 16.11.
      Thu Oct 29, 11:37 am, which left 96 St at 37 to 55 mph (2026-12-26): the walk off was found only once the next train left,
      so the filter was never told of the wait. Now it is, and the replayed speed on the platform is 11 mph over 1:31, from 24.
      Left there: the stop is found 34 s late, so up to 55 mph shows for its first 45 s.
    - The speed at the subway's limit, 55 mph, made the filter sure of it, so it left out the next stop. Done (`bf87273`): held to it loosely.
      Live 90th percentile 16.1 to 12.2 mph; one tapped stop fewer found (474 of 518).
    - The live speed late in a leg, off by 20 mph and more. Done (`ece41ab`): how the train shakes, the magnetic field's changes,
      and the air pressure's give a speed to about 10 mph that doesn't drift, taken as a weak measurement each second.
      Live 90th percentile 12.2 to 10.4 mph, live legs within 0.9 to 1.1 of the track 43% to 47%;
      at 53 mph or more for 0:48 h, from 1:50 h; doors closed over 40 mph 18 to 6 of 524. With GNSS, stops as good or better (475 of 518).
      Walking no longer reads as a train's shaking, and corrects a drifted filter (`75abfd0`).
    - The live speed at 0 while the train ran. Done for most:
      a missed departure left the rider "waiting" for whole legs, now ended by how the phone shakes (`1d0fe7f`, Mon Nov 9, 8:34 pm);
      and steady running at 35 to 45 mph was taken for standing, now weighed by how still the phone was (`25240e4`).
      At 0 while over 10 mph: 57 to 16 min over 75 rides (leaving out Thu Oct 22, 12:29 am, whose gap from `skip_still` isn't real).
      Off by over 10 mph: 5:33 to 4:15 h. Live median error now 1.76 mph, 90th percentile 10.0.
      Left: Sat Nov 14, 7:01 pm at 33 min (the change to the D), Tue Nov 3, 6:01 pm at 3 min, and 20 to 60 s at a dozen departures.
    - The live speed just after a stop. Better (`6344a13`): 0 shows 3 s sooner where the train was under 10 mph.
      Within 6 s of the tap, still over 2 mph 40% (from 75%), over 10 mph 27%.
    - Tried and dropped: telling the filter of the wait as soon as the departure is felt (live 90th percentile 12.2 to 13.9:
      an early false one used it up); the speed from shaking as a sign of riding (a hand shakes as much as a train).
    - Where the live error is now, with GNSS hidden: small for 45 s after a departure (90th percentile 6.5 mph), then it drifts (19 mph after 1:30);
      in the last 10 s before a stop it reads 6 mph high on average.
      Tried and dropped (2026-12-26): holding the speed to what still lets the train stop at the next station.
      That station was right at 330 of 392 departures where one was known, but it helped by 1% (seconds over 10 mph off 6384 to 6319);
      held whether or not the train braked, it was worse (6875). Kept in `data/work/i64/strapdown.ahead.rs`.
      Tried and dropped: speed from the train's sound. On rides it wasn't fitted to, sound and shaking together are 7.3 mph off (rms),
      shaking alone 8.3, sound alone 8.6: too little for the bigger model.
      What the drift is (2026-12-26, `data/work/i64/tilt.py`): gravity at neighboring stops, carried by the gyro, differs by a median 2.28 degrees
      over 370 legs with nothing taken out, 1.05 with one bias for the phone, and 0.84 with the bias learned over the ride so far, which is about 11 mph after 1:30.
      What's left grows with the time between stops (0.5 degrees at 1:20, 2.1 over 3:20), so it's the gyro, not the platforms.
      So the IMU alone won't do much better on long legs: it takes something outside it.
      Tried and dropped (2026-12-26): the raw gyro (Android's own bias, changed about 100 times a ride, takes out most of the error);
      telling what's left from Android's bias or its changes (0.76 to 0.73 degrees on rides left out of the fit);
      a better first bias and a sigma per axis (no change); a slower bias walk, 1 to 5e-6 for 8e-6
      (live legs over 5 mph off 30% to 23%, but all of it in one half of the rides, the other slightly worse: `halves.py`).
      Tried and dropped (2026-12-26): matching the turns felt to the track's curves on the map (`data/work/i64/curvefit.py`, `curvesim.py`).
      They agree, to about 50 m along the track on legs that turn over 45 degrees, but only 37% of 466 legs turn over 20.
      Simulated live with the next station known, the most it could help: mean error 6.0 to 5.5 mph from 45 to 90 s after a departure, and 9.4 to 8.5 after that,
      nearly all of the latter from keeping the train short of the next station, not from the turns.
      On the legs that turn over 45 degrees alone, 7.1 to 5.7 and 9.6 to 7.5.
    - Departures missing or late: the pull went unfelt, or a later one was taken. Done: the smoothed speed dates them.
      "Train started" taps with no departure 48 to 30 of 412 (74 before the doubled stops went), legs with both ends 462 to 488.
      Then to 26 (2026-12-26), with closings heard after the train left no longer hiding when it did; most of those left are the rider having left that train.
      Left: Clark St (Fri Oct 23, 1:12 am), 125 St and Grand Central (Mon Nov 2, 6:04 pm).
    - Cost: replays take as long as 0.1.29's on two rides, 10% longer on the longest (Tue Oct 27, 10:04 pm), measured before `ece41ab`;
      after it, 12 to 13% longer on both rides timed (28.3 to 32.1 s, 78.3 to 87.8 s).
    - The filter is about 4 times too sure of its speed, so its sigmas aren't to be trusted yet.
    Tools, all scratch in `data/work/i64/`: `both.sh` (scores), `tapscore.py`, `ev2.py`, `stillfit3.py`, `cost.sh`, `gap.sh`.
