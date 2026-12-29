# Item 5: Departures on the L

**State:** done. Checked, with no code change needed.

## The concern

The rider thought departures on the L were detected poorly,
likely because automatic operation starts gently, under a threshold tuned on manually driven lines.

## The finding

Since `69b80ca`, departures on the L are found well.
Scored against the "train started" taps with the untracked scratch `crates/cli/examples/departs.rs`
(`just sweep departs`, results in `data/work/cmp/departs-before.txt`):

| Measure | Result |
|---|---|
| Start surge within 2 s of a tap, over 11 rides | 100 of 114 taps |
| The same on `193658` | all 14, median under 0.5 s |
| Stop record's departure within 2 s | 81, and 10 of 14 on `193658` |

The 4 missed on `193658` had no stop record before them
(boarding at 7:52:49 pm, 7:55:30, 7:58:15, and the hold at 8:04:45), not a missed departure.

## Tried: the car beacons' accelerometers

They can't do better. The rider's car is heard on only 4 tapped rides
(`135509`, `155919`, `181802`, `193658`; the L stretch on `003357` had no steady car),
about 0.4 readings a second on the L, with gaps of up to 5 s.
The start does show (the long axis goes from about 0.4 to 1.2 to 1.5 m/s^2 within 1 to 3 s of the tap),
but a detector (steady over the 4 s before, then two readings off by over 0.6 m/s^2)
found 3 of the L's 10 taps with the car heard, each 1 to 1.5 s late.
Over 8 s and 2 readings it found 4 of 10, and 3 of 6 on `135509`, with 10 starts no tap was near.
It wasn't committed.
