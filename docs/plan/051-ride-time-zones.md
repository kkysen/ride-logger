51. Clock times in the ride's own time zone, not New York's (rider, 2026-11-15: "don't assume this is in NYC";
    rides elsewhere, and flights, cross zones). Today the app formats every time in `America/New_York`
    (`TapMarks.kt`, `PastRides.kt`, `LiveGraph.kt`), and `ride_session::clock` (`6e4b1ce`) is New York only.
    Sessions record no zone; their ids are the phone's local time at the start, so old ones imply the start's offset.
    Do: record the phone's zone (IANA id) in `SessionInfo`, and its changes during a ride; format every time, in the app and the tools,
    in the zone in effect then, with that zone's daylight saving rules; old sessions fall back to the offset their id implies.
    Done (`8842b22`, `601b474`, `ebddf33`, `161fb71`; not on the phone yet, so the next version needs `just bump`):
    `SessionInfo.time_zone` and `TimeZoneChange` records in `events` hold the phone's zone and its changes.
    `ride_session::clock::SessionClock` keeps three sources apart: the phone's zone, the location's
    (each fix's zone from `tzf-rs`'s lite boundaries, about once a minute, needing two lookups in a row to change),
    and the session id's fixed offset. Times are shown in the phone's zone if recorded (its clock timed the taps),
    else the location's, else the id's offset (changed below); `ride summary` lists all three and where they differ.
    Zone rules are `jiff`'s bundled IANA database, so the phone's older `/system` copy (2025c) doesn't matter.
    The native library grew from 5.9 MB to 10.9 MB, mostly the boundaries (4.1 MB).
    The MTA schedule's hours use the GTFS `agency_timezone` (`crates/fusion/data/service_zone.txt`).
    The rider chose the location's zone whenever there are fixes, else the phone's recorded zone, else the id's offset
    (`SessionClock::shown`; live, `RideClock::live` at the latest fix), so a flight in airplane mode shows local time
    where the plane is; the tools still list the phone's zone and where it differs.
    Done: the `python/experiments` scripts that used `America/New_York` (`train_line.py`, `actual_trips.py`,
    `sensor_trips.py`, `transfers.py`, `untagged_cells_check.py`, `train_beacons.py`, `boarding.py`, `elevator_shape.py`)
    take ride times from `ride.local_clock` and `ride.local_ms` (the session's zone, from `SessionClock`),
    and `train_line.py` compares GTFS times in the schedule's zone with `ride.agency_ms`; none is obsolete, all are kept.
    The `ACTION_TIMEZONE_CHANGED` receiver is untested on the phone.
    On the phone in 0.1.26 (installed 2026-11-15, 1:02 pm, from `aba369f`).
