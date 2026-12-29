# Item 17: Which entrance the rider used

**State:** waiting on the rider to check the results (prototype in `70ef373`).

## Data

"MTA Subway Entrances and Exits: 2024" from data.ny.gov (`i9wp-a4ja`, data of 2025-12-05,
downloaded 2026-10-25), in `data/mta/entrances/`:
2,120 entrances with their type, whether entry or exit is allowed, and location, but no street or corner names.
The loader is `python/experiments/subway_entrances.py`.
Scratch: `crates/cli/examples/entrance_export.rs` (export per session)
and `data/work/entrances/match_entrances.py`; the report is `data/work/entrances/report.txt`.

## Method (sensors only)

A GPS gap of 90 s or more while the replay was in the subway:
entry is the last fix within 15 m before it, exit is the first after it,
and each gets the nearest entrance that allows entry or exit.
`subway_changes` alone lags the loss of GPS by about 30 s and flickers,
which put its ends 70 to 120 m off.

## Results

On `20261024-085154`, the exit is Borough Hall's IRT stair (`232`, NE),
8 m away at 9:32:42 am, beside the app's stairs (+5.7 m).
Entries and exits were found on 13 of 18 sessions.
Most are 2 to 30 m from the nearest entrance, with the next one often within 15 m,
so which corner it was is unsure.

## What's left

The rider checks the results, then it moves into Rust.
