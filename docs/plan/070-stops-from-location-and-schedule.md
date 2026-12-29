70. Stops from the location and the live schedule (rider, 2026-12-28: "use gps location (incl recent nearby ones fused with underground localization)
    and the live schedule to estimate stops too. this could work well on amtrak for example").
    Now a stop is mostly felt (a lurch, doors, standing still); outside New York, also from GNSS standing still at a mapped station (`5dae609`).
    - Location: when the last good fix was close by and recent, carry it on along the track by the speed underground,
      and count a stop where the train slows at a mapped station, with GNSS lost or not.
      First case to fix: Philadelphia 30 St on Amtrak (Thu Dec 24, tapped 3:06:16 pm), missed with no GNSS inside the station.
      Found since (`a42d374`), from standing nearly still at the station Android's location names, not from the track yet.
    - Live schedule: the trip's expected times say which stations the train stops at and about when,
      so a weak sign of a stop there and then counts, and one between stations, or where the train runs through, counts less.
      The subway's feeds already pick the route (`trips.rs`), but not the stops.
      Not checked yet: whether Amtrak has live times that can be used (no official feed was found, item 65), and SEPTA's for the L and T.
      Without live times, the timetable (GTFS) shifted by the delay at the last stop found could do.
    - Both are evidence to weigh, not stops by themselves: trains run late, skip stops, and wait outside stations.
