# Item 66: The SEPTA L, the first ride to check the speed underground on

**State:** partly done, the fixes not on the phone when written.

This was the first ride outside NYC to check item 64 on (Sat Dec 26, 1:43 pm).

## Findings and fixes

- "resumed from stopped speed at 45 mph" (1:53:59 pm): 0.1.29 read 0 for the first seconds after leaving 40 St
  (tapped 1:53:33 pm), then 44 mph at once and soon 55, and read 0 for the whole leg from 34 St to 30 St.
  Fixed since: 3, 7, 11, 15, and 18 mph, 2 s apart.
- Stops: at first 7 of 8 tapped were found, all within 3 s, not 5 St (2:02:54 pm, the last),
  with 2 false ones at 17 and 32 mph. The stations came from the order of taps and "skipped 11 St".
  Once stations were named (item 65), 8 stops were listed, one false.
  `88b0997` and `4bcf80f` find all 8 with no false one; 5 St and getting off there are 4 s before the taps.
- Doors: of 8 openings, none was heard. Of the 2 door cycles listed, one is before boarding,
  and one is 0:55 long while riding. The chimes are learned from NYC's trains.

## The rider's note on doors

"I've been getting door opening a little late. on SEPTA L it seems basically simultaneous with train stopping"
(2:00:05 pm), and "sometimes a slight door opening delay but very little" (2:03:19 pm).
So the "doors open" taps here are late, by a median 1.2 s after "train stopped".
Don't fit door times to them; on this line an opening can be taken at the stop itself.

## What's left

The live speed still drifts before a stop is known:
at the "train stopped" taps it read 51 mph at 30 St, 42 mph at 8 St, and 13 mph at 5 St,
and at 5 St it rose to 28 mph while the train stood there.
