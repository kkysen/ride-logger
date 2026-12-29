# Item 70: Stops from the location and the live schedule

**State:** partly done.

## What the rider asked (2026-12-28)

"use gps location (incl recent nearby ones fused with underground localization) and the live schedule to estimate stops too.
this could work well on amtrak for example".

## Where stops come from now

Mostly from what's felt (a lurch, doors, standing still);
outside New York, also from GNSS standing still at a mapped station (`5dae609`).

## The idea

Both are evidence to weigh, not stops by themselves: trains run late, skip stops, and wait outside stations.

- **Location:** when the last good fix was close and recent, carry it along the track by the speed underground,
  and count a stop where the train slows at a mapped station, with or without GNSS.
  First case: Philadelphia 30 St on Amtrak (Thu Dec 24, tapped 3:06:16 pm), missed with no GNSS inside the station.
  Found since (`162daf3`), but from standing nearly still at the station Android's location names, not from the track.
- **Live schedule:** the trip's expected times say which stations it stops at and about when,
  so a weak sign of a stop there and then counts more,
  and one between stations, or where the train runs through, counts less.
  The subway's feeds already pick the route (`trips.rs`), not the stops.
  Without live times, the timetable (GTFS) shifted by the delay at the last stop could do.

## What's left

Both ideas need building.
It isn't checked whether Amtrak has usable live times (no official feed was found, item 65),
nor whether SEPTA does for the L and T.
