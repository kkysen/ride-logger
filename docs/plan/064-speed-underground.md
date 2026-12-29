# Item 64: Good speed underground

**State:** partly done (`738b57a`), not on the phone when written.

## What the rider asked (2026-12-26)

"I want underground speed to actually be good", with the rides above ground as the control.

## What was done

`strapdown.rs` does inertial navigation between stops, in place of a learned travel axis and bias,
and replaces the live estimator wherever there's no GNSS.
Items 19, 27, and 52 were problems with that axis and bias, so check them on the next rides.

## Results

Scored with all GNSS hidden, against satellite speeds on 70 legs above ground (75 rides;
the constants were chosen on the same rides):

| Error | Before | After |
|---|---|---|
| Replayed, median | 4.57 mph | 0.50 mph |
| Replayed, 90th percentile | 19.8 mph | 3.8 mph |
| Live, median | 7.27 mph | 2.43 mph |
| Live, 90th percentile | 25.7 mph | 17.0 mph |
| Live distance within 0.7 to 1.3 of the track, 373 legs | 42% | 74% |

Track lengths agree with GNSS to about 1% over 49 legs, so a leg far off its track has a wrong stop or station.

## What mattered most, in order

- Zero velocity at each stop, measuring gravity and the gyro's bias together, only while the phone is steady:
  a stop's record can run past its departure, and gravity learned while pulling away spoils the next leg.
- Dropping stops the rest of the ride contradicts (a lurch at 17 mph before Times Sq on Tue Oct 20, 3:14 pm).
- Telling a standing train from 5 s of stillness by the shaking, turning, magnetic field, and air pressure.
  A score over 4 holds for 54% of standing seconds, 0.3% of those at 5 to 15 mph, and none faster.
  Fitted to taps alone, it called slow steady trains above ground standing (the J at 8 to 14 mph);
  satellite speeds fixed that.

A heading state holding sideways speed to 0 was tried and dropped (`data/work/i64/strapdown.heading.rs`):
drift at stops went from 14.5 to 9.4 mph, but the live distance fell from 0.97 to 0.90 of the track,
since a wrong heading eats speed.

## Fixes since

### The live speed just after a stop

It was still over 2 mph 10 s after 40% of "train stopped" taps (35% before), and over 10 mph 19% (25% before);
before a stop is known, it has drifted by a median 14 mph over the leg.
`6344a13` made 0 show 3 s sooner where the train was under 10 mph:
within 6 s of the tap, it's still over 2 mph 40% of the time (from 75%), over 10 mph 27%.

### Stops

Missed and false ones: items 30, 39, and 55 (`353f577`).
Early ones (`f1ba75c`): braking that eased on the way in looked like the stop,
so 37 of 420 legs ended over 5 s early. 75 s later the smoothed speed tells whether the train rode on,
and the stop moves to where it stood.

| Stops | Before | After |
|---|---|---|
| Recorded at over 8 mph | 59 | 25 |
| Tapped stops within 2 s, of 518 | 406 | 421 |
| Within 10 s | 447 | 462 |

About a dozen are still over 10 s early, some with a closing heard at speed.
Stops listed twice a few seconds apart went from 49 (over 75 rides) to 1.
Tapped stops with none listed went from 42 to 36, to 33, then 29 once standing 15 s or more between two others counted,
then 24 for those the rider got off at (`e105ff4`: the walk off was taken for leaving the stop before),
then 23 (York St on Thu Oct 22, 6:18 pm, was found then left out as the departure's pull fading;
other left-out stops were rightly at speed).
By then 29 were left (item 31), and 14 had the replayed speed at 0 there, mostly with no stillness or steps just before
(`data/work/i64/missctx.py`, `whymiss.py`, `leftout.py`).
Of the rest, a few are listed 26 to 40 s late because the speed is high coming in
(Bedford Av, Canal St, Crown Hts-Utica Av).
A false stop 6 s after leaving Hoyt-Schermerhorn Sts (Fri Nov 27, 6:20 pm), with doors heard, is older than these.

### Legs far off their track

61 of 420 went to 30 of 445. With GNSS above ground, most have a wrong stop or station, not speed.
Long legs where the speed sags are now held to the track by its sigmas (`c563a15`):
90th percentile 3.53 to 3.09 mph.

### Waiting for a train

The speed drifted to the 55 mph cap, and the next train left at it (item 52).
`273968a`: once the rider has left, the filter is told they're on foot.
Live median 2.43 to 2.26 mph, 90th percentile 16.95 to 16.11.
Thu Oct 29, 11:37 am left 96 St at 37 to 55 mph because the walk off was found only once the next train left;
now the replayed speed on the platform is 11 mph over 1:31 (from 24).
Left there: the stop is found 34 s late, so up to 55 mph shows for its first 45 s.

The cap also made the filter sure of the speed, so it left out the next stop; `bf87273` holds it loosely:
live 90th percentile 16.1 to 12.2 mph, with one tapped stop fewer found (474 of 518).

### The live speed late in a leg, off by 20 mph and more

`ece41ab`: how the train shakes, and the changes in the magnetic field and air pressure,
give a speed to about 10 mph that doesn't drift, taken as a weak measurement each second.
Live 90th percentile 12.2 to 10.4 mph; legs within 0.9 to 1.1 of the track 43% to 47%;
time at 53 mph or more 1:50 h to 0:48 h; doors closed over 40 mph 18 to 6 of 524.
With GNSS, stops are as good or better (475 of 518).
`75abfd0`: walking no longer reads as a train's shaking, and corrects a drifted filter.

### The live speed at 0 while the train ran

Mostly fixed: a missed departure left the rider "waiting" for whole legs,
now ended by how the phone shakes (`1d0fe7f`, Mon Nov 9, 8:34 pm);
steady running at 35 to 45 mph was taken for standing, now weighed by how still the phone was (`25240e4`).
At 0 while over 10 mph went from 57 to 16 minutes over 75 rides
(leaving out Thu Oct 22, 12:29 am, whose `skip_still` gap isn't real),
and off by over 10 mph from 5:33 to 4:15 h.
The live median error is now 1.76 mph and the 90th percentile 10.0.
Left: Sat Nov 14, 7:01 pm at 33 minutes (the change to the D), Tue Nov 3, 6:01 pm at 3 minutes,
and 20 to 60 s at a dozen departures.

### Departures missing or late

The pull went unfelt, or a later one was taken; the smoothed speed now dates them.
"Train started" taps with no departure went from 48 to 30 of 412 (74 before the doubled stops went),
legs with both ends from 462 to 488, then missing ones to 26, with closings heard after the train left
no longer hiding when it did (most left are the rider having left that train).
Left: Clark St (Fri Oct 23, 1:12 am), and 125 St and Grand Central (Mon Nov 2, 6:04 pm).

## Where the live error is now, with GNSS hidden

It's small for 45 s after a departure (90th percentile 6.5 mph), then it drifts (19 mph after 1:30),
and in the last 10 s before a stop it reads 6 mph high on average.

**What the drift is** (2026-12-26, `data/work/i64/tilt.py`):
gravity at neighboring stops, carried by the gyro, differs by a median 2.28 degrees over 370 legs with nothing taken out,
1.05 with one bias for the phone, and 0.84 with the bias learned over the ride so far (about 11 mph after 1:30).
What's left grows with the time between stops (0.5 degrees at 1:20, 2.1 over 3:20), so it's the gyro, not the platforms.
So the IMU alone won't do much better on long legs: it takes something outside it.

## Tried and dropped (all 2026-12-26 where dated)

| Idea | Why it was dropped |
|---|---|
| Telling the filter of the wait as soon as the departure is felt | An early false one used it up (live 90th percentile 12.2 to 13.9) |
| Speed from shaking as a sign of riding | A hand shakes as much as a train |
| Holding the speed to what lets the train stop at the next station | The station was right at 330 of 392 departures, but it helped 1% (seconds over 10 mph off 6384 to 6319), and was worse held whether or not the train braked (6875). Kept in `data/work/i64/strapdown.ahead.rs` |
| Speed from the train's sound | On unfitted rides, sound and shaking are 7.3 mph off (rms), shaking alone 8.3, sound alone 8.6: too little for a bigger model |
| Using the raw gyro | Android's own bias, changed about 100 times a ride, takes out most of the error |
| Telling what's left from Android's bias or its changes | 0.76 to 0.73 degrees on rides left out of the fit |
| A better first bias and a sigma per axis | No change |
| A slower bias walk (1 to 5e-6 for 8e-6) | Live legs over 5 mph off went 30% to 23%, all in one half of the rides, the other slightly worse (`halves.py`) |
| Matching turns felt to the map's curves (`curvefit.py`, `curvesim.py`) | They agree to about 50 m on legs turning over 45 degrees, but only 37% of 466 legs turn over 20; simulated, mean error 6.0 to 5.5 mph from 45 to 90 s after departure and 9.4 to 8.5 after (mostly from keeping the train short of the next station); 7.1 to 5.7 and 9.6 to 7.5 on legs turning over 45 |

## Cost

Replays took as long as 0.1.29's on two rides and 10% longer on the longest (Tue Oct 27, 10:04 pm) before `ece41ab`,
and 12 to 13% longer after it (28.3 to 32.1 s, and 78.3 to 87.8 s).

## What's left

- The live speed still drifts, most late in long legs and just before stops.
- The filter is about 4 times too sure of its speed, so its sigmas can't be trusted yet.
- Check items 19, 27, and 52 on the next rides.

Tools, all scratch in `data/work/i64/`: `both.sh` (scores), `tapscore.py`, `ev2.py`, `stillfit3.py`,
`cost.sh`, and `gap.sh`.
