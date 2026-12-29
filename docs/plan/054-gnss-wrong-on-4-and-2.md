# Item 54: GNSS gone or wrong on the 4 and 2

**State:** done (2026-12-26), not on the phone when written.

## The report (Mon Nov 16, 2:57 pm)

"need to figure out why gps got fucked after crown heights Utica" (3:35:42 pm),
"other app put gps back at Wilson on the L" (3:35:18 pm, so another app had a fix when ours didn't),
and "now it's at Chauncey J" (3:36:47 pm).

## The cause

There was no GPS fix at all from Utica Av to Grand Army Plaza, being underground, and none was rejected.
Android's own location put the phone at Wilson Av (27 to 42 m sure), then Chauncey St (40 to 112 m),
from some misplaced access point, and the app followed it:
two stops were named there, and the position was up to 3 km off.

## The fix

A station Android names is now turned down if no line goes there from the last one named, within 5 minutes of it.
Over 75 rides nothing else changes. Of 575 pairs of stops in a row, 10 shared no line, 3 of them these;
now 7 do, all real changes.
