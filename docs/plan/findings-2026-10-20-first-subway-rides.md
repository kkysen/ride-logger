# Findings from the first subway rides (2026-10-20)

This file records what the first four rides showed about each sensor underground,
and what was planned from it.
Many of these plans were later carried out or replaced;
the numbered items in [`PLAN.md`](../../PLAN.md) hold the current state.

## The rides

| Session | What it was |
|---|---|
| `151449` | The 3 express, then the 7 under the East River |
| `154951` | The elevated 7 express |
| `184134` | The 7, R, M, and F, via 53 St |
| `214427` | The 2 express from 42 St, then the 1 local |

Prototypes are in `python/experiments/`, and run on CSVs written by `crates/cli/examples/`.

## Already done then, in the live speed (`crates/fusion`)

- Gravity follows the phone's tilt:
  over 30 s with GNSS, after subtracting the fused acceleration,
  and over 600 s without it.
- The travel axis comes from GNSS speed changes, weighted by precision, only above 3 m/s.
  It's turned only by the phone's tilting,
  and re-initialized from the median of rejected GNSS.
- The app shows the whole ride's average speed.
- The subway's top speed of 55 mph is applied as a projection that leaves the covariance alone
  (`Fusion::set_max_speed`).
  It wasn't yet set live, and should end at "Alighted".

## What each signal showed

### Wi-Fi and cell

- MTA Wi-Fi (BoldynWiFi, OFMTA1XWIFI, NYCTA, Passpoint) and a usable cell signal appear only at stations underground.
- Every underground station showed up,
  including express pass-throughs (windows of 0 to 15 s) and stops the rider didn't mark.
  Stops last 35 s or more.
- A delayed pass can be slow,
  so a stop needs a door opening, not just a long window.
- Access points identify a station across rides: 52 were shared between two rides at 96 St.
- Some tunnels have cell service between stations:
  14 St (L), Joralemon (4 and 5; AT&T and Verizon), G from Court Sq to Hoyt-Schermerhorn (AT&T),
  the North River and East River tunnels (Amtrak, LIRR, NJT), the 63 St lower level and Atlantic Av (LIRR),
  Lexington north of 59 St soon,
  and every future CBTC section.
  There, use Wi-Fi rather than cell, and read the carrier from the recorded cells.

### Naming stations without labels

The last GNSS fix before going underground gives the entrance station.
Then the sequence of stops and passes, their timing, and the chime type
fix the line, the direction, and express or local, against the line's station list.
Each named station records its access points,
so later rides recognize it directly.
A sudden jump of several stations (for example backward) is a mislabeled station:
reject it, report it, and correct the access point.

### Door chime

A tone of about 36 dB sounds 3 s before each "doors closed" press.
It's 441/555 Hz on the 7, 2, F, R, and M,
and 645/516 Hz on the 1,
so it identifies at least some car types.
It's more precise than the button.

### Lurch before a stop

Braking ends with a step of 0.5 m/s^2 or more, then a flat dwell.
It's clear at some stops, and messy in crowds.
A rule found 5 of 13 stops, with 1 false one.
It wasn't ported; combine it with the chime, radio, and power.

### Vibration

Vibration (accelerometer 1 to 25 Hz, audio 20 to 300 Hz) told stopped from moving with an AUC of 0.98 on the elevated 7,
but was useless underground with the phone in hand.
`151449`'s audio came from a headphone microphone.
Recheck with the phone's microphone, since the air conditioning turns up at stations on new trains.

### Magnetometer

Traction current shows as a change in the magnetic field, roughly proportional to motoring effort:

| Motion | Median field change |
|---|---|
| Speeding up at 0.5 m/s^2 and over | 109 uT |
| Coasting | 33 uT |

Braking looks like coasting.
It isn't yet a usable signal for acceleration or for powering on and off in the phone's frame
(precision 0.4 to 0.6).
The plan was to rotate it into the world frame with the gyro,
learn the gain while GNSS is available,
and then use it underground as "not motoring, so not accelerating", and to tell the phase.
Balises can't be seen: they're passive, at MHz, and read only by the train.

### Inverter (VVVF) sound

Fixed lines at 385, 1418, and 1924 Hz are auxiliary equipment or air conditioning.
A 1 kHz line at 5 to 20 km/h on the 7 may be the traction inverter's fixed carrier.
The idea was to track spectrogram ridges whose pitch follows the speed, as a speed without GNSS.

### OMNY taps

The reader's beep is a pure tone near 2.85 to 3.0 kHz, about 0.25 s long,
at a stair transition seen in the pressure.
All three Google Wallet taps on 2026-10-20 matched:

| Place | Time | Pitch | Session |
|---|---|---|---|
| Flushing | 18:56:03 | 2852 Hz | `184134` |
| Grand Av | 19:16:02 | 2945 Hz | `184134` |
| Times Sq | 21:45:06.8 | 2984 Hz | `214427` |

At Times Sq, fainter beeps of the same pitch afterwards are other riders.
It gives the fusion a station-entry signal, with the station's access points.
A detector was to be built and checked on more taps.

### Train beacons

A family of BLE beacons (manufacturer `02FD`, ID prefix `e2c56db5-dffb-48d2-b060-d0f5a710`), one per car,
is on CBTC-equipped or CBTC-ready cars:
the R188 (7), the R160 (F, M, R), and the R211 (C; also a few R179s there).
There are none on the R62, R62A, or R142 (1, 2, 3).
The R142 is a new-technology train from 2000 that doesn't have them.
They give the exact boarding, alighting, and car; short sightings are other trains.
The varying bytes were still to be decoded.
Piper's BLE beacons (B Division, not the L) power the countdown clocks,
on trains or in stations, and weren't yet identified.
Phones and trackers (Apple, and Find My Device `0x40` Eddystone) belong to riders.

### Crowding

BLE device counts reach 300 to 600 on platforms,
but the unfiltered scan pauses with the screen off, so counts must allow for that.

The rider's Aranet4, seen in the BLE data, gives CO2
(640 to 1180 ppm on a crowded 2),
temperature, humidity, and a second barometer.
`ride_fusion::aranet` decodes it (`crates/cli/examples/co2.rs` prints each reading).

Over 694 readings with the screen on,
CO2 followed the number of devices nearby (at -80 dBm or stronger, over 30 s),
with a Spearman correlation of 0.55:

| Devices nearby | Median CO2 |
|---|---|
| Under 50 | 570 ppm |
| 150 to 200 | 970 ppm |
| Over 300 | 1025 ppm |

Cars differ more than crowds explain, because of ventilation:
2050 ppm on a 2 (Oct 21, 6:28 pm) and 1720 ppm on a 7 at about 190 devices,
against 700 ppm on the C at 80.
Transfer passages reached 1230 to 1600 ppm from 14 St to the L (Oct 23, 7:47 pm) with only 76 devices.
Still to do: fetch the device's stored history over GATT for stretches with the screen off,
when the filtered scan drops its advertisements.

### Pressure

The noise is 0.6 m.
Stair descents are clear.
Tunnel pressure waves are large (a "-95 m" dip under the East River),
so a grade estimate has to reject them.
Battery temperature is useless: it's the phone's heat, in 1 minute steps.

### Manual or automatic operation

CBTC can be detected from the beacon, the line, and smooth spacing.
Automatic operation (ATO) can be told from manual (ATPM) by ATO's repeatable, jerk-limited profile and stopping point,
against ATPM's notched, hunting speed.
Out of Flushing on `184134`, the speed hunted between 56 and 60 km/h,
unlike the smooth peaks later.
That fits the first stop out of a terminal being ATPM, but needs labeled rides.

## Next steps planned then

### 2026-10-20 next step 1: stations into the fusion

Use stops (chime, radio, lurch, power) as zero speed,
station-to-station distances from the line's geometry,
and the entrance station from the last fix.
Wi-Fi, cell, and the needed audio features go into Rust, so that live matches replay.

### 2026-10-20 next step 2: identify line and station

From the sequence of stops and passes,
with an access point database built from rides.

### 2026-10-20 next step 3: subway mode from the sensors

The mode is detected from the sensors, through the settle queue.
The 1.4 m/s^2 bound comes in only if it helps,
since the runaway came from 0.2 to 0.4 m/s^2 of bias.

The rider's marks are labels for calibrating and checking, never inputs (rider, 2026-10-21).
A version driven by the marks was built and reverted.
Detect the subway from the sensors instead:
position against the subway map, station Wi-Fi, train and station Bluetooth,
cell service patterns, pressure, sound (traction and chimes), and vibration.
The marks then score the detection.

**Built (2026-10-21):** `SubwayDetector` uses the subway's Wi-Fi, or no fix among few networks.
The speed is held to 55 mph while in it, live and in replay,
and every ride's smoothed top speed became 55 mph.
It misses elevated lines, where GNSS keeps the speed in check anyway;
adding position on the subway map would catch them.

More signals were scored (`python/experiments/subway_signals.py`, AUC of on a train against off):

| Signal | Result |
|---|---|
| Magnetometer spread | Best: 0.76 to 0.91 on every ride. Median 13 to 31 uT on trains, 3 to 6 uT on the street |
| Train beacon | 0.78 to 0.98 on CBTC and C, D, E rides; absent on the 1, 2, 3 |
| A fix within 25 m of a track while moving | Catches the elevated 7 |

With all three combined by "or", trains are caught 99 to 100% of the time (the elevated 7: 61 to 99%),
but it also fires in 20 to 50% of off-train windows that have a fix.
Some of those are platforms, which the labels can't tell from the street.

Chimes and OMNY beeps are events, not window features (`chime_omny.py`, 32 ms):

- Chimes precede 28 of 31 "doors closed" presses on rides recorded with the phone's microphone,
  with pitches found per car type.
- All 4 known OMNY taps were found within 0.3 s.
  2026-10-21's was at 110 St at 13:57:06.1, between two stair descents in the pressure
  (Google Wallet says 1:57 pm).
  There are 3 to 8 other beeps per ride (other riders, an elevator),
  so pair a beep with the stair pattern to tell the rider's own.

What didn't work:

- Pressure is weak per window.
- "Hunting" (speed swaying) came out backwards, since walking's steps at about 2 Hz swamp it.
  Lateral sway has to be separated from the steps' vertical bounce.
- A logistic regression did worse than the rules,
  because it was trained on labels that call stations "off".

The same limits apply to walking (runaways of up to 187 mph on transfers underground),
and to trains faster than the subway (LIRR, Amtrak).

### 2026-10-20 next steps 4 to 7

4. Magnetometer in the world frame, with its gain learned with GNSS; tracking the inverter's pitch.
5. Beacon decoding; Piper; classifying CBTC and ATO or ATPM.
6. A grade term from pressure that stands up to tunnel waves.
   Grades reach 4.6% on the 7 under the East River, and 5.5% on the Manhattan Bridge.
7. Recording: the input device in the session,
   and the ambient temperature sensor if the phone has one.

For step 7, the rider was to be asked for "train stopped" and "train started" taps, the most precise labels.
The ride of 2026-10-21 (`20261021-135509`) has them.
Every such tap is precise enough to tune on,
except the "train stopped" at 14:17:29,
a mistap 0.9 s before the "train started" (it predates the Taps screen).

That ride also shows:

- An elevator up 34 floors, plain in the pressure:
  1018.6 to 1005.0 hPa (about 113 m) from 14:29:35 to 14:29:59,
  cruising at 0.70 hPa/s (about 5.8 m/s).
  It's a check for detecting vertical motion, with the accelerometer's push at its start and end.
- The "Alighted" at 14:17:09 should have been "Boarded":
  the rider got off the D at 7 Av/53 St (14:14:06),
  then onto the E there (its doors closed 17 s later, then "7 Av/53 St (E)").

Against its 9 stop and 9 start taps (`python/experiments/startstop.py`):

- The start surge is sharp (detections a median 0.1 to 0.3 s after the tap),
  but handling the phone makes false ones.
- Stops don't show in the size of the acceleration, because braking fades,
  and a phone held still in a stopped train looks like one that's moving.
- The replayed speed estimator registered only 3 of 9 stops and 3 of 9 starts.
- In the frame tracked by the gyro, the final lurch is clear.
  It's a collapse of sustained braking 0.5 to 0.9 s before all 9 stop taps
  (the rider's reaction, median 0.78 s).
  A gravity moving average hides it, because tilting the phone leaks into it.
- Requiring braking for half of the 10 s before, and a still phone after,
  keeps 5 of the 9 with no false ones.
  The rider often moves to leave right after a stop,
  so confirm stops with the train, not with the phone being still.
- Doors can be heard (`doors.py`): above 200 Hz, the level rises 4 to 7 dB as they open,
  and moves -2 to 4 dB as they close (the chime comes 2 s before).
  A door cycle (a step up, then a step down 8 to 90 s later with a chime)
  found 25 of 39 openings and 26 of 31 closings, at 22 an hour elsewhere.

The plan then was to combine the lurch, door cycle, and start surge into one stop sequence,
use the magnetometer in the world frame for starts,
and port it all to Rust and the speed estimator's zero-velocity handling underground.

For express passes, each station's Wi-Fi is seen in one scan per pass (about every 5 s),
and the cell signal peaks at stations (sampled every 5 s).
That gives the speed between stations from pass times and distances, not within one.
The ideas were to poll the cell every 1 s, look for fixed station BLE beacons,
and check `is_80211mc_responder` (now recorded) for Wi-Fi ranging.

## Open from earlier sessions, as listed then

- **A horizontal position estimate** (stage 1 of a combined estimator):
  own GNSS position and velocity, the phone's fixes where there's no own solution,
  and the IMU's along-track speed and gyro heading between them,
  smoothed backward like the speed, and gated on `just test-sdc` with GNSS cut out.
  Built (2026-10-21) in `crates/fusion/src/position.rs`, fed by `Fusion`, in `Replay::positions`;
  not in the app then.
  - On the 2026-10-20 rides it's a median 1.2 to 1.9 m from the fixes.
  - The app's own GNSS solutions are left out (`USE_OWN_SOLUTIONS_FOR_POSITION`),
    because they made it far worse, hundreds of meters off with tight covariances.
  - The gate is `just test-sdc-position`.
    It failed on the speed estimator, not the position filter:
    in 120 s outages the speed ran away (95 m/s against 15),
    or stuck at zero while moving, with an untruthful sigma.
  - Through the 32 minute tunnel from Jackson Heights to Herald Square,
    the gyro's heading alone wanders by kilometers, so that needs the track's geometry.
- Position, velocity, and acceleration should each come from the best fusion available,
  and one failing should never take down the others.
  The ride's average speed by position, over the rough path, is a cross-check.
- **GNSS:** all five constellations decode (GPS, QZSS, Galileo, BeiDou, and GLONASS),
  but their bit positions are unverified on a real S26+ log.
  Check that both frequencies (L1/E1/B1 and L5/E5a) are measured and used.
  Add ionosphere (Klobuchar) and troposphere models (about 12 m of upward bias).
- **Ground truth from the trip itself:** SubwayNow and GTFS-realtime trip pages
  (for example `data/trips/7X-*`) give the train's stop and pass times and trip ID.
  Save them during or right after a ride, before they expire.
- Live and offline run the same Rust code; any difference or duplication is justified first.
- **Testing without the phone:** `just test-sdc` (the Kaggle Smartphone Decimeter Challenge;
  its redistribution terms need checking),
  the Android emulator, and CI (set up, never run for Rust).
  Then, the live map, live speed, the Rust writer, and `Health` were untested on the phone.
- **Inverter sound references:** VVVF-Simulator (`JOTAN-0655/VVVF-Simulator`)
  and its shared train files (`VvvfGeeks/YAML-Files`, 31 trains, mostly Japanese, none from NYC).
  NYC traction is Bombardier IGBT on the R188,
  Alstom ONIX or Siemens SITRAC on the R160,
  and Alstom ONIX on the R142.
  NYC's signatures have to be measured from rides with GNSS, by car type.
- Slow cell reconnection at stations is measured from `ServiceState`,
  since no app can force a network search.
