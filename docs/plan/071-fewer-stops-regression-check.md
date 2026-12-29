# Item 71: Check that listing fewer stops isn't a regression

**State:** done, on the phone (`dd4862e`, `eac098d`). Four bus dwells were never settled, and don't affect trains.

## What the rider asked (2026-12-28)

"make sure this isn't a regression, but not rn".
Since `5dae609`, no stop is listed while GNSS shows the train moving fast:
836 stops instead of 895 on 75 NYC rides, and 487 of 518 tapped ones found instead of 488 (item 65).
The taps don't settle it, since not every stop is tapped.

## The review (2026-12-28, raw in `data/work/ui-20261228/stops/`)

21 of the 75 rides changed (62 old stops and 3 new ones unmatched within 15 s).
One real stop at Gun Hill Rd was lost (a GNSS stand 26 m away, then walking,
374 s after the last departure, past the 300 s search);
the Junction Blvd arrival was 22 s late (door audio 3 s after the old arrival);
and an extra Broadway stop 221 m away looked false.
The train or bus was moving the other 60 times, though four nearby bus dwells were uncertain.

## The fixes

Doors heard at speed, and the phone lying still on smooth track, were taken for the train standing;
now neither counts while GNSS is sure the train moves.
A stop missed after a leg over 5 minutes is found if GNSS had the rider riding.
488 of 518 tapped stops are found again, as before `5dae609`, with 821 listed.

## What's left

The four bus dwells.

Tools: `data/work/rail/final.sh` and `tapcheck.py`, with outputs from before in `data/work/rail/shown/*-old.txt` (keep those).
The `*-final.txt` there are from the dropped variant (835 stops), so run it again first.
