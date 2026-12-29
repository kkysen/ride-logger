# Item 61: Fixes the phone guessed at 191 St

**State:** done (`4138c3d`, in 0.1.29).

## The question

"how does 191 St have gnss?" (Wed Dec 23, 5:33 pm, at 5:45:54 pm, on the 1).

## The answer (2026-12-24)

It didn't; the phone was guessing.
The last satellite measurements were at 5:44:31 pm, just past Dyckman St;
from 5:44:34 pm none were used, and at 191 St none were heard.
The phone kept giving `gps` fixes by dead reckoning for 107 s more, until 5:46:20 pm,
with accuracy growing steadily by 5 m a second (±12 to ±533 m) and speed accuracy from ±1.6 to ±27 m/s.
They still slowed to 0 at 191 St and sped up as the train left
(so they follow the phone's motion sensors, which Android doesn't say),
and stood about 135 m short of the station, while Android's own location was within about 50 m there (±19 to 62 m).
It's the longest such stretch on a moving train in any ride (the others last 10 to 51 s; scratch `coasted.rs`, `satdump.rs`).
Why is unknown: entering the tunnel after 125 St on the same ride, the fixes stopped at once.
Such fixes can be badly wrong (65 to 71 mph under the East River: Sat Nov 7, 5:59 pm, at 6:11 pm; Mon Nov 9, 4:16 pm, at 4:27 pm).
The app counted any `gps` fix as GNSS, showed "GNSS: live", and said above ground until 5:46:38 pm.

## The fix

The rider (2026-12-24): check for the growing error and missing satellites;
the guess is fine as one input to the fusion, with its error accounted for like every sensor's.
`satellites.rs` now tells such fixes apart: they're weighed by their own error but aren't GNSS
("dead reckoned" among the sensors shown). That ride goes underground at 5:44:48 pm.
Seconds the live speed is over a satellite fix by 10 mph, over all sessions, went from 160 to 156 of 58,775.
