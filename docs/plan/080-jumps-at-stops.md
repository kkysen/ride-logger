80. Done, on the phone (`dd4862e`): the smoothed speed jumped where a stop starts or ends, by up to 25 m/s in a second.
    - Those were the false stands of item 71, held at 0 at speed. Jumps over 2.5 m/s in a second went from 244 to 115 on all 88 rides,
      and seconds off from a sure GNSS speed from 957 to 425. None over 6 m/s is left within 30 s of a stop.
    - Most of the rest are 2.5 to 5 m/s, on foot or in a car, and on Sat Nov 28, 11:50 pm most are real braking and starting that GNSS shows too.
    - Tools: `ridejumps` and `jumpwhy` in `crates/cli/examples/` (uncommitted), with the outputs in `data/work/i80/`.
