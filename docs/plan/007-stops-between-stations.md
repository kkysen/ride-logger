# Item 7: Stops between stations

**State:** partly done (`d56a86b`). It works; one improvement is noted.

## What it does

A stop with no door closing heard, in the same registered cell as the stop before, with the rider aboard,
is a stop between stations (`StopRecord::between_stations`).
It keeps zero speed, gets no dwell, doesn't start the live dwell,
and is labeled "between stations" on the graph.

## Why that cue

Against the "train stopped" taps
(an "at station" tap is within 60 s before 15 found stops, none of them labeled this way):

| Cue | Tapped stops matched, of 87 | Untapped stops matched, of 47 |
|---|---|---|
| Same cell and no closing | 0 | 9 (5 labeled) |
| Same cell alone | 1 | 13 |
| A station named by the cell (no use as a cue) | 79 | 39 |
| The same cell site, ID / 256 (shared by neighboring stations) | 73 | not given |

The time since the stop before overlaps between real and between-station stops.
Some untapped stops are real ones the rider didn't tap, so the 47 aren't all false.

## Possible next step

Use the time since the departure (Lorimer St's was 20 s after it),
once more taps can check it.
