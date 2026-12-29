# Item 9: Finding walks off trains

**State:** partly done (`80c1aa5`, `374cb64`, `37fc39e`).

## The problem

When the rider walks off a train and isn't detected doing so,
the live speed and the dwell stay wrong until much later.

## Results

Scored by `crates/cli/examples/walkoffs.rs`:

| Measure | Before | After |
|---|---|---|
| Walk offs found within 20 s before to 45 s after an "alighted" tap, of 33 | 27 | 29 |
| False walk offs (no tap near) | 5 | 4 |
| Seconds the live speed is over 6 mph between "alighted" and "boarded", of 11540 | 2742 | 2587 |
| Seconds of dwell held, of 3570 | 2233 | 2354 |

`154951` got 2 more untapped stops (589 to 594 s over 6 mph).

What changed:

- 90 St was dropped (a short walk, then the rider was carried to the next stop felt, with no departure between).
- 74 St is found from the next stop met on the platform with no departure from this one
  (27 s after the tap, when the steps began).
- The `181802` 6:34 pm one is found from a missed stop, tried at each step window, not only at departures.

## What's left

- `184134` 7:24 pm: one step window, and no stop found.
- `135509` 2:17 pm: the rider walked before the tap, and the train's stop was missed.
- `182135` 6:27 pm is a step out (boarded again 2 s later), not a miss.
- `002914` 1:15 am is found 26 s before the tap (the rider walking to the doors).
- The 4 false ones have no taps near (likely untapped ends of rides), plus `002914` 3:04 am.
- The car beacon fading wasn't tried.
