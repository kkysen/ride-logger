# Item 68: Finding switches in the track

**State:** not started. The rider's question is answered.

## The question

"could you feel the jerk as we went over a switch at about 40 mph to switch tracks?"
(Thu Dec 24, 1:42 pm, at 2:15:17 pm).

## The answer: yes

At 2:14:01 pm (1:16 before the note), at 42 mph, at 40.3761, -74.5479:
the hardest jolt of the 1:45 at that speed (2.1 to 2.4 m/s² level and 2.8 up and down, averaged over 0.1 s).
The GPS fixes move 4 to 5 m to the side of their line within 5 to 10 s and stay there: one track over.

Jolts alone don't identify a switch: there are harder ones within 3 minutes (2:11:04, 2:15:26, and 2:15:55 pm),
not looked into.

## To do

Find switches from the jolt and the sideways shift together,
and use them underground against the tracks' map, where a switch also says which track the train is on.

Tools for items 65 to 68, scratch in `data/work/rides-20261228/`: `trace.py`, `switch.py`, `track.py`,
and `smoothdump.rs`.
