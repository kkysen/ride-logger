# Item 8: Using the track between stations

**State:** partly done (`13ead04`, `dcb8c74`, `ec85c9f`, `ba8a343`, `9610696`, `0df034c`, `3dea235`, `66e043e`, `43aa82f`).

## The idea

Underground, the track's shape between two known stations is known.
It can place the map's path, and correct the speed and distance.

## What was built

The shapes come from the MTA's GTFS
(`python/experiments/subway_track.py` writes `crates/fusion/data/subway_track.bin`, 182 KB;
`crates/fusion/src/track.rs` reads it).

A "leg" (`track::legs`) is two consecutive stops at named stations underground,
on the same train, with no good fix between, a shape joining them,
and no faster than a train can go (3 mph/s up and down, 55 mph between).
Over all sessions there are 126 pairs: 8 too fast (likely misnamed), 14 with a fix, and none without a shape.

### The map path

Each leg's samples are placed along the track by the share of the smoothed speeds' distance,
and each stop's dwell at its station.

Scored by `stop_positions` (`just sweep stop_positions`, `data/work/track/`), 166 stops:

| How a stop is placed | Median error | 90th percentile |
|---|---|---|
| Dead reckoned | 482 m | 2902 m |
| Joined to the track (0 m by construction) | 0 m | 353 m |
| Left out, its neighbors joined across it (88 stops) | 180 m | 737 m |
| The same stops dead reckoned | 830 m | 3189 m |

### The smoothed speed held to the track

`track::hold_to_track`, run after `bound_gaps`.
Underground, the speeds covered a median 0.46 of the track (90 legs; a tenth under 0.14),
so they're scaled to it, at most 55 mph.

Scored by `crates/cli/examples/legs_gnss.rs` (GNSS cut throughout, against the ride as recorded)
on the 13 legs with GNSS through them (3 rides):

| Measure | Before | After |
|---|---|---|
| Median error of a leg's distance (the track itself is 51 m off) | 462 m | 82 m |
| Speed error at each fix (RMS) | 12.3 mph | 12.5 mph |

The speed's shape stays the IMU's.
Forward and live speeds aren't touched (`curves` and `holds` are identical on `193658`).

### Average speed from the last station

`StopRecord::from_last_station` is a median 0.8 mph off on those legs,
against 5.0 mph from the raw speeds (a median 21.5 mph over all legs).

### The maps draw the joined path

`Replay::map_path` gives one point a second.
`just map` draws it as a colored line, with GPS fixes as a layer of dots (a layer control hides either),
and the app's past-ride map draws it through `RideReplay.positions`,
with the fixes as a thin dark line (not yet seen on the phone).
On `193658` and `20261024-003357`, the fused point within 1.5 s of a fix
is a median 1 and 2 m from it (90th percentile 2 and 7 m).

### Jumps in the path (`66e043e`, `43aa82f`)

The path jumped up to 5.5 km in a second (at least 8 and 5 jumps over 700 m on those rides),
where a sample placed at a station sat next to samples left dead reckoned:
`track::join` leaves samples outside legs where they were.
`track::blend` now shifts each stretch that `track::place` left alone
by an offset blended over time between its ends' shifts (none at a good fix).

| Largest step in a second (`just sweep jumps`) | Before | After |
|---|---|---|
| `193658` | 5509 m | 688 m |
| `003357` | 4443 m | 333 m |
| `151449` | 7019 m | 285 m |

What's left is the dead reckoning's own jumps (`135509` keeps a 3305 m one).
Steps over 55 mph that the dead reckoning doesn't make went from 523 to 636 over all sessions:
a few km of offset spread over minutes reads as a smooth 56 to 85 mph (82 more on `135509`).
At good fixes nothing changed. The 88 left-out stops were placed the same,
and all 166 joined improved from 353 to 40 m at the 90th percentile.

## What was tried and not committed: blending by distance

Blending by the unshifted path's distance (time under 1 m) instead of by time:

- Steps over 55 mph went from 1624 to 1551 (those the dead reckoning doesn't make, 636 to 635),
  `135509` from 115 to 32, and its largest step from 3305 to 1121 m.
- But the largest step grew on six rides
  (`182135` 358 to 505 m, `011209` 153 to 220 m, `160303` 119 to 189 m, `214427` 1009 to 1071 m),
  where the dead reckoning's own jumps take the shift.
- Capping each step at 55 mph, adding 0.5 m/s for dwells, undid most of that but was worse overall:
  1663 steps (740 not the dead reckoning's).

Good fixes and left-out stops didn't change either way.
Next would be to weight by the smoothed speed, or fix the dead reckoning's jumps first.

## What's left

- The live map still draws GPS fixes.
- The hold to the track is a scaling after smoothing, not a distance measurement inside the filter's passes,
  which would fix the speeds' shape too.
- The live (forward) speed isn't held to the track.
- The app doesn't show the average speed from the last station.
- The repo has no licensing note for the MTA's data, for this or for `open_track.bin`.
- Lorimer St on `193658` (681 m in 47 s, 32 mph) is unchecked.
- A leg needs both ends' stations right, and a cell a station off within the time bound still passes.

Item 72 later rebuilt the path underground (`crates/fusion/src/path.rs`).
