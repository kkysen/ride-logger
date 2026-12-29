# Item 31: Stops above ground on the 5

**State:** partly done (2026-12-26), not on the phone when written.

## The problem

Stops on the 5 above ground weren't counted, or at least showed no dwell and not 0 mph
(Tue Oct 27, 10:04 pm, at 10:29 and 10:32 pm).
Another note: "stop detection while elevated should also use gnss"
(Mon Nov 16, 1:53 pm, at 2:34:30 pm; see item 53).

## What was fixed

The subway flag dropped 30 s after the train last moved on elevated track.
It's now held 2 minutes while the fixes stay within 60 m of the track.
The route is right for 60.5% of the time riding (59.2% before).

The stop at 10:29 pm (Simpson St) is done:
it was found and moved to where the train stood, then dropped as a departure's pull fading.

## What's left

The text doesn't say the 10:32 pm stop or the dwells were fixed.
