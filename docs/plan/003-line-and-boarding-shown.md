# Item 3: The line shown, and boarding from a platform

**State:** done (`b7011be`, `51aa0fb`, `0d40f12`).

## The problem

The status showed lines the rider wasn't on:
the 1 at 6 Av, the Q at Union Sq and 3 Av, and 14 St (L) on the 1's platform.

## The fix

- The route and stop count now start from the last walk off, with none between trains,
  where a station's lines are its whole complex's.
- A trip from the live feeds only matches its own line's platform.
- Boarding from the platform (the end of a transfer) counts as a 30 s stop
  at the station the radio named then,
  so the feeds can match the train that stopped while the rider waited.
- No line is named when two tie on one stop's timing,
  and never a line that doesn't serve the station shown.

## Result

On `193658`, the L is shown from 7:52:58 pm, just after boarding at 6 Av.
