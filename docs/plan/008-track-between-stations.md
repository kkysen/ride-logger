8. Partly done (`13ead04`, `dcb8c74`, `ec85c9f`, `ba8a343`, `9610696`, `0df034c`, `3dea235`, `66e043e`, `43aa82f`): the track between stations, from the MTA's GTFS
   shapes (`python/experiments/subway_track.py` to `crates/fusion/data/subway_track.bin`, 182 KB; `crates/fusion/src/track.rs`).
   Legs (`track::legs`): consecutive stops at named stations underground on the same train, no good fix between,
   a shape joining them, and no faster than a train can go (3 mph/s up and down, 55 mph between): 126 pairs
   over all sessions, 8 too fast (likely misnamed), 14 with a fix, none without a shape.
   - The map path: each leg's samples placed along the track by the share of the smoothed speeds' distance, each
     stop's dwell at its station. `stop_positions` (`just sweep stop_positions`, `data/work/track/`): 166 stops,
     dead reckoned a median 482 m off (90th 2902 m), joined 0 m (353 m) by construction; the honest score, each
     stop left out with its neighbors joined across it (88 stops): 180 m (737 m), against 830 m (3189 m)
     dead reckoned on the same stops.
   - The smoothed speed held to the track (`track::hold_to_track`, after `bound_gaps`): underground the speeds
     covered a median 0.46 of the track (90 legs; a tenth under 0.14), so they're scaled to it, at most 55 mph.
     Scored by `crates/cli/examples/legs_gnss.rs` (GNSS cut throughout, against the ride as recorded) on the 13
     legs with GNSS through them (3 rides): each leg's distance a median 462 m off to 82 m (the track 51 m);
     the per-fix speed RMS unchanged, 12.3 to 12.5 mph: the shape stays the IMU's. Forward and live speeds
     are untouched (`curves`, `holds` identical on `193658`).
   - The average speed from the last station (`StopRecord::from_last_station`): a median 0.8 mph off on those
     legs, against 5.0 from the raw speeds; a median 21.5 mph over all legs.
   - The maps draw the joined path (`Replay::map_path`, one point a second): `just map` as a colored line with
     the GPS fixes as a dot layer (a layer control hides either), and the app's past-ride map through
     `RideReplay.positions`, with the fixes as a thin dark line (not yet seen on the phone). On `193658` and
     `20261024-003357`, the fused point within 1.5 s of a fix is a median 1 and 2 m from it (90th 2 and 7 m).
     The path jumps up to 5.5 km in a second (at least 8 and 5 jumps over 700 m on those rides), where a sample placed at a
     station sits next to ones left dead reckoned: `track::join` leaves samples outside legs where they were.
   - Done (`66e043e`, `43aa82f`): the jumps. `track::blend` shifts each stretch `track::place` left alone by an
     offset blended over time between its ends' shifts (none at a good fix). `jumps` (`just sweep jumps`, one point
     a second): the largest step 5509 to 688 m on `193658`, 4443 to 333 m on `003357`, 7019 to 285 m on
     `151449`; what's left is the dead reckoning's own jumps (`135509` keeps 3305 m). Steps over 55 mph the dead
     reckoning doesn't make, all sessions, 523 to 636: a few km of offset spread over minutes reads as a smooth
     56 to 85 mph (82 more on `135509`); a blend by distance or speed might fix that. At good fixes unchanged.
     `stop_positions`: the 88 left out stops placed on the track unchanged; all 166 joined, 90th 353 to 40 m.
   - Tried, not committed: blending by distance instead of time. By the distance the unshifted path travels
     (time under 1 m), steps over 55 mph 1624 to 1551 (those the dead reckoning doesn't make 636 to 635),
     `135509` 115 to 32 and its largest step 3305 to 1121 m; but the largest step grows on six rides
     (`182135` 358 to 505 m, `011209` 153 to 220 m, `160303` 119 to 189 m, `214427` 1009 to 1071 m)
     where the dead reckoning's own jumps take the shift. Capping each step at 55 mph and adding 0.5 m/s
     for dwells undoes most of that but gets worse overall: 1663 steps (740 not the dead reckoning's).
     Good fixes and left out stops unchanged in both. Next: weight by the smoothed speed, or fix the
     dead reckoning's jumps first.
   Left: the live map still draws GPS fixes; the hold is a scaling after smoothing, not a distance measurement inside the
   filter's passes (that would fix the speeds' shape too); the live (forward) speed isn't held; the average isn't
   shown in the app; no licensing note for the MTA's data exists in the repo, for this or `open_track.bin`;
   Lorimer St on `193658` (681 m in 47 s, 32 mph) unchecked; legs need both ends' stations right, and a
   cell a station off within the time bound still passes.
