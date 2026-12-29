# Item 32: A transfer held wrongly

**State:** partly done (mostly done 2026-12-26), not on the phone when written.

## The problem

- "false resumption of transfer" once the train moved south from Woodlawn (Tue Oct 27, 10:04 pm, at 11:15 pm).
- The D from 161 St to 155 St was marked transfer the whole way,
  then jumped to 55 mph as soon as it moved (11:36 pm; the jump is item 18's).
- "still says transfer even though I'm at the next station on the 3 now" (Mon Nov 16, 2:57 pm, at 3:22:24 pm).

## What was fixed

Tapping or moving the phone as the train leaves looks like steps,
so the departure wasn't taken as the rider's.
Now the train's motion also ends the transfer, after 20 s of riding, 10 s of it with no steps.
Over all 75 rides, "transfer" now shows for 7:20 while moving over 10 mph, from 15:00
(`data/work/i64/transfer.py`).

A related bug is fixed too: walking whose smoothed speed was far too high (33 mph for 2:30,
Sat Nov 14, 7:01 pm, at 7:34 pm),
because the wait for the next train could end before the rider's last walk.

## What's left

20 to 50 s after some departures.
