# Item 62: Stops with no station name above ground

**State:** partly done.

## The report

"a bunch of stops seemed to be missed in the graph (it just says stop)" (rider, 2026-12-24).
On Wed Dec 23, 5:33 pm: 231 St, Marble Hill-225 St, 215 St, and 207 St.

## The cause

A stop is decided 40 s after it, and `on_train_stop` named it by where the train was then, over 100 m away.
238 St and Dyckman St were named only because the train was still near.
Underground it works because the last station named lingers.

## What was fixed

- `db5867b` (in 0.1.29): named by the station named 20 s into the stop, or at its departure if sooner.
- With item 63, over all 84 sessions, 396 of 518 tapped stops are found with a name (from 313).
  The 2 up the Concourse line (Tue Oct 27, 10:04 pm) has all its names.
- `db8ba71` (2026-12-26, not on the phone): stops the radio names nothing at, underground with no cell,
  are named by distance along the track: 450 to 460 of 518 found with a name,
  and Sat Nov 14, 7:01 pm has all its F stops from York St to 14 St.

## What's left

39 Av-Dutch Kills is named 36 St (Mon Nov 23, 2:47 pm), another line's station 400 m away;
the riding line should choose between stations that close.
