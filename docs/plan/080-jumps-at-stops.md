# Item 80: Speed jumps where a stop starts or ends

**State:** done (`dd4862e`), on the phone.

The smoothed speed jumped by up to 25 m/s in a second where a stop started or ended.
These were item 71's false stands, held at 0 while at speed.

| Over all 88 rides | Before | After |
|---|---|---|
| Jumps over 2.5 m/s in a second | 244 | 115 |
| Seconds off a sure GNSS speed | 957 | 425 |

None over 6 m/s is left within 30 s of a stop.
Most of what's left is 2.5 to 5 m/s, on foot or in a car,
and on Sat Nov 28, 11:50 pm most are real braking and starting that GNSS shows too.
Item 81 has the rest.

Tools: `ridejumps` and `jumpwhy` in `crates/cli/examples/` (uncommitted), with outputs in `data/work/i80/`.
