# Item 28: The trains' acceleration curves

**State:** partly done. The curves are learned (2026-11-08); telling CBTC from car model is open.

## The goal

Learn how trains speed up, cruise, and brake, per line and car model,
from rides above ground, to bound and shape the speed between stations (rider, 2026-11-08).

## What was done

**The open track** (`b7317bc`, `0377dfb`, `6f988ba`) now includes OpenStreetMap's subway ways not tagged as tunnels
(portals, ramps, open cuts, bridges, and viaducts), but not untagged ways in New Jersey (PATH under streets).
The rider's M60 on Broadway at 116 to 120 St over the 1 (Sat Nov 7, 2:29 pm) stays 177 m or more off it.
This found the Manhattan Bridge, the 1's 125 St viaduct (three rides),
and the Williamsburg Bridge on the M (Thu Nov 5, 10:06 pm, where the "J across the bridge" was the M).

**The curves** (`09b1b89`): `crates/cli/examples/accelcurves.rs` over 14 runs on 9 rides,
fit by `data/work/track/fit_curves.py` to each 2 mph bin's 90th percentile:

| Fleet | Acceleration limit |
|---|---|
| All | `min(1.00, 6.5/v, 75/v^2)` |
| R188 | `min(1.24, 9.5/v, 85/v^2)` (error 10 to 15%) |

Braking is flat at about 0.76 to 0.8 m/s^2 down to 30 mph.
All models ridden are rated 2.5 mph/s motoring, 3.0 full service, and 3.2 emergency (Wikipedia);
only the R188s went over motoring beyond GNSS noise (1.4 to 1.56 m/s^2 at 10 to 18 mph, 7 of 13 departures).
Car models ridden: 6458, 6303, and 1170 are R142; 5546 is R46 (the W, the rider's tag, correcting the app's, item 36);
8582 is R160; 5078 is R68A; 2718 is R68; 2387 is R62A; and the 7 is R188.
`subway_accel_limits` is the R188 fit with 15% margin, and braking of 3.0 mph/s.

**CBTC against car model** (2026-12-10, `a30f99c`, `db5ce8a`): 11 more runs from the rides pulled that day,
each flagged CBTC or not, with per-departure peaks and the time from 20 to 30 mph.

- The L on the East New York elevated (Mon Nov 16, 2:57 pm) was car 8152, an R143, not an R160,
  so no model has been ridden both on and off CBTC.
- Braking is the same: 0.6 to 0.9 m/s² at the 90th percentile to 35 mph everywhere.
- Starts over the rated 1.12 m/s²: the R188 on 12 of 22 departures (ten at 1.35 to 1.56),
  the R160A off CBTC never over 1.25, and the R211A on the A (off CBTC) 1.40 on one of 2.
  So hard starts look like the car, not CBTC.
- 20 to 30 mph takes a median 7.7 s on the R188 and on the R143's one leg, against 12.2 s off CBTC
  (R160A on the J, 8.6 to 18.9 s): possibly CBTC holding full power longer, on one leg that isn't an R188.
- The JFK AirTrain (ART 200, Mon Nov 16, 10:35 am and 1:41 pm; fixes capped at 70 mph):
  0 to 20 mph in 9 to 10 s, a hold near 30 mph, and a top of 58 to 59 mph;
  speeding up at 0.8 to 0.9 m/s² to 30 mph, falling to about 0.4 by 55 mph, never over rated;
  gentler braking than any subway, 0.55 at the 90th percentile.

## What's left

- To separate CBTC from car model: R160As on the L's East New York elevated, the lower Culver F (R160 on CBTC),
  more R211A departures on the A's Liberty Av elevated (the C is underground throughout),
  and R143 departures where GNSS catches the start.
- Check the R188 and R211A starts over the rated rate against the accelerometer carried by the gyro
  (there's no ready helper for forward acceleration in that frame).
