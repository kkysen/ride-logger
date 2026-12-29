# Item 84: Average speed and times

**State:** built, not committed.

## What the rider asked (2026-12-29)

"avg speed with stops should be the default for avg speed",
"why doesn't time moving + time standing still = total time?",
"add time on foot", "probably say avg speed on vehicle?".

## What it does

- "Average speed on vehicle" is its distance over its time, stops included; "Average while moving" comes second.
- Time moving, standing still (on the train), on foot, waiting, and with no speed data add up to the total.
  Standing on the platform is waiting, and walking on it is on foot (rider: "it should detect this and separate it").

## Results

Against the taps on 75 rides, getting off is a median 0 s off, and boarding 2.5 s before.
Rides started on a platform with no steps count that wait as standing still.
