# Item 51: Times in the ride's own time zone

**State:** partly done (`8842b22`, `601b474`, `ebddf33`, `161fb71`); on the phone in 0.1.26.

## What the rider said

"don't assume this is in NYC" (2026-11-15). Rides elsewhere, and flights, cross time zones.
The app formatted every time in `America/New_York` (`TapMarks.kt`, `PastRides.kt`, `LiveGraph.kt`),
and `ride_session::clock` (`6e4b1ce`) knew only New York.

## What was built

- `SessionInfo.time_zone` and `TimeZoneChange` records hold the phone's zone and its changes.
- `ride_session::clock::SessionClock` keeps three sources apart:
  the phone's zone, the location's (each fix's zone from `tzf-rs`, about once a minute,
  needing two lookups in a row to change), and the session ID's fixed offset.
- The rider chose: the location's zone whenever there are fixes, else the phone's recorded zone,
  else the ID's offset (`SessionClock::shown`; live, `RideClock::live` at the latest fix),
  so a flight in airplane mode shows local time where the plane is.
  `ride summary` lists all three and where they differ.
- Zone rules are `jiff`'s bundled IANA database, so the phone's older copy doesn't matter.
- The native library grew from 5.9 to 10.9 MB, mostly the boundaries (4.1 MB).
- The MTA's schedule hours use the GTFS `agency_timezone` (`crates/fusion/data/service_zone.txt`).
- The `python/experiments` scripts that used `America/New_York` (`train_line.py`, `actual_trips.py`,
  `sensor_trips.py`, `transfers.py`, `untagged_cells_check.py`, `train_beacons.py`, `boarding.py`, and
  `elevator_shape.py`) now take times from `ride.local_clock` and `ride.local_ms`,
  and `train_line.py` compares schedule times with `ride.agency_ms`. All are kept.

Old sessions fall back to the offset their ID implies.

## What's left

The `ACTION_TIMEZONE_CHANGED` receiver is untested on the phone.
