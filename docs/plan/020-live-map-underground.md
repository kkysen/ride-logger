# Item 20: The live map underground

**State:** partly done, on the phone but unchecked (`34cfce3`, `6b7d63f`, `10fdd80`, `00681c8`).

## The problem

The live map didn't draw the path underground, noted on four rides
(Mon Oct 26, 8:08 pm at 8:48 pm; Tue Oct 27, 10:04 pm at 11:51 pm;
and Sat Nov 7, 5:59 pm at 6:28 pm).

## What was built

`Fusion::recent_track_path` draws under the GPS path:

- each leg between stations once the train stops at the far station
  (placed as a past ride's by `track::Along`);
- into a tunnel from the last good fix to the first station
  (`track::to_station`; Queensboro Plaza to 5 Av/59 St on Sat Nov 7), and out of one;
- the leg in progress through the next 4 stations on the riding line (`track::ahead`),
  by the live speed's distance times the median of the window's legs' track over it.
  That's a stopgap, since the live speed underground had no steady factor (item 27).

The map follows the newest point of either path.

## Results

Scored by `crates/cli/examples/livetrack.rs` (`skip_still`):
legs came within 4 and 7 m of the past-ride path.
The newest point at each tick against the whole-ride replay's place:

| Ride | Median | 90th percentile | Maximum |
|---|---|---|---|
| Sat Nov 7, 5:59 pm | 0 m | 54 m | 635 m |
| Thu Nov 5, 10:06 pm | 0 m | 653 m | 1033 m |

A tick takes 173 to 225 us.

## What's left

- The leg in progress lags or leads by up to 1 km, from the live speeds underground.
- A station stop the app misses makes a leg go past it.
- Walking into a station (no train path from the street) isn't drawn, by design.
- The Queensboro Plaza walk off at 6:11 pm on Sat Nov 7 (then a departure at 6:13 pm) is the app's guess,
  and the rider doesn't remember changing trains there; check it against the steps.
