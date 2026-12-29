# Item 84: Average speed and times

**State:** done (`887f90b`), on the phone (0.1.32), not tried there yet.

## What the rider asked (2026-12-29)

"avg speed with stops should be the default for avg speed",
"why doesn't time moving + time standing still = total time?",
"add time on foot", "probably say avg speed on vehicle?".

## What it does

- "Average speed on vehicle" is its distance over its time, stops included; "Average while moving" comes second.
- Time moving, standing still (on the train), on foot, waiting, and with no speed data add up to the total.
  Standing on the platform is waiting, and walking on it is on foot (rider: "it should detect this and separate it").

## Results

On 75 rides with taps, comparing each tap with the nearest time found:

| Tap | Within 40 s | Median | Within 10 s |
|---|---|---|---|
| "Alighted" | 86 | 0 s | 70 |
| "Boarded" | 58 | 2 s before | 36 |

Another 82 taps have no time within 40 s, many of them on rides started aboard.
Boarding with no steps felt counts from 30 s before the train left, or from the last walk if that's later.
