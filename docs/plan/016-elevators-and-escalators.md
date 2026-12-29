# Item 16: Elevators and escalators

**State:** partly done (`ee2efc9`, `7074047`, `2b458ae`, `93565b5`, `b816883`).

## The problem

The rider saw "elevator or escalator down" while on trains.

## Results

Against the taps (from "boarded" to the next "alighted"):

| Measure | Before | After |
|---|---|---|
| Statuses showing one while aboard | 5 | 1 |
| Rides aboard counted as one | 4 | 0 |

None now happens while aboard: `Fusion::aboard_at` needs a stop or departure felt
with no steps around it since the last walk off,
and a ride faster than 5 m/s by the live speed is a train.
Judging only live speeds near GNSS (without GNSS they aren't judged) let 21 statuses aboard through:
just after boarding, no stop or departure of that train had been felt yet.
The one left is 55 s after boarding on `20261022-181802`.

The rider labeled all 21 rides found
(`crates/cli/examples/score/vertical_labels.csv`, the `vertical:` part of `just score`):

| What it really was | Count |
|---|---|
| Elevator (7 at home, 2 in Edgewater, 1 in Flushing) | 11 |
| Stairs out of a station | 5 |
| Pressure noise | 6 |

There are no elevators in the subway, and only one or two escalators in all.
A ride under 40 s now counts as stairs (`VERTICAL_MIN_RIDE_S`):
elevators are right 11 of 11 (all the rides found were elevators),
and exit stairs show as stairs 5 of 5.

## What's left

- The 6 noise moves (Edgewater, `002914`, 2:06 to 2:49 am) show as stairs.
- A rule that a ride in the subway can only be an escalator (the rider's idea) is untried.
- From notes: false stairs up on the 180 St platform (Tue Oct 27, 10:04 pm, at 10:40 pm).

## Labels from notes

- "escalator" at Borough Hall's exit (Sat Oct 24, 8:51 am, at 9:31 am).
- "96 St I took the stairs, there are no escalators", run down two at a time
  (Fri Oct 30, 2:49 pm, at 2:50 pm).
- "boarded elevator" (Sat Oct 31, 4:58 pm, at 5:38 pm).
