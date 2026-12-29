# Item 55: Mid-tunnel stops missed or late

**State:** partly done (2026-12-26, `353f577`), not on the phone when written.

## The reports (on the 1, Sun Nov 15, 2:08 pm)

- "stopped very briefly in the tunnel about 20-30 s ago" (2:12:53 pm).
- "stopped in the tunnel a few seconds earlier than my tap" (2:18:30 pm).
- "did not detect mid tunnel stop, says 20 mph" (2:19:01 pm).
- "east end of 5 Av, sloped platform" (2:39:19 pm): a slope tilts the gravity estimate while stopped.

## The fix

A stop is now also found from the phone standing still, with no lurch or doors.
Over 75 rides, 473 of 518 tapped stops are found, from 439, and 406 within 2 s, from 356.

Checked: the smoothed speed shows all three tunnel stops
(0 mph 0:28 to 0:12 before the first note, and at 2:18:30 and 2:19:01 pm),
and the 5 Av stop is found with speed 0.

## What's left

The live speed still missed the first one (13 to 21 mph).
