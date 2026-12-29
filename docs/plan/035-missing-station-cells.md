# Item 35: Missing station cells

**State:** partly done (mostly fixed 2026-12-26), not on the phone when written.

## The problem

Some stations weren't named from the registered cell (2026-10-21 item 7):

- No cell at 138 St or 149 St-Grand Concourse on the 5 (Tue Oct 27, 10:04 pm, at 10:16 and 10:21 pm).
- The southbound 4 missed 110 St, 103 St, 86 St, and 59 St (Mon Nov 2, 6:04 pm, at 6:22 and 6:24 pm).
- On the next 4 (Mon Nov 2, 6:31 pm), none from 125 St south, in other apps too,
  even after restarting the phone and moving to the next car, until Brooklyn Bridge-City Hall (6:38 pm).
- "missed cell stations on 4 express from Utica to Franklin" (Mon Nov 16, 2:57 pm, at 3:32:25 pm)
  and "missing cell still at Brooklyn museum" (on the 2, at 3:35:01 pm).

So the cell can be missing for a whole run, and the station must then come from other things.

## The fix

On that last ride the cells were there, a new one at each station; the app's table lacked them,
since it had only the 53 the rider tagged up to Oct 24.
`station_cells_from_stops.py` added 246 from the stops of all 75 rides.

- On rides left out, underground, it names 74% of the stops (96% as the replay did).
- Tapped stops named went from 456 to 468 of 518.
- Franklin Av and Eastern Pkwy (cells 29444478 and 86, and 29444477 and 85) were added by hand,
  since the replay named neither; both are now named on Mon Nov 16, 2:57 pm.

## What's left

Where the cell is gone for a whole run (item 47), the station must come from the rest.
Item 62 adds naming by distance along the track.
