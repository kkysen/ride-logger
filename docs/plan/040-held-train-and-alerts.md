# Item 40: A held train is a delay, not a stop

**State:** partly done (recording is done in `8606bcf`, in 0.1.25).

## The report

The A was held from 9:35 pm to 9:46 pm (Sun Nov 8, 9:29 pm):
"delay on A at Nostrand, unsanitary condition on A train in front of us".
The app should show it as one hold, and its dwell shouldn't count as a normal stop.

## What the feeds show (checked 2026-11-09)

The rider was on trip `127600_A..N20X002`, which stopped at Hoyt-Schermerhorn at 9:50:53 pm
(the rider's next stop, 9:50:55 pm).
The feed showed it "in transit to" Hoyt from 9:35:29 pm while it was still at Nostrand,
and its arrival time at Hoyt slid 10 s each poll from 9:40 pm until it moved at 9:46 pm.
The A ahead (`124500_A..N55R`) sat at Hoyt from 9:34:44 to 9:45:45 pm (the train with the unsanitary condition).

So a hold can be seen live: our trip's next arrival slides with the clock, and the trip ahead stops for minutes.

## What was done

The subway alerts feed (the text of delays) is now recorded every 60 s while any subway feed is polled.
Replay skips it.

## What's left

Check it on the next ride's recording, then show alerts for the rider's line live.
Check the app showed the hold as one, with no normal dwell.
This ride is also a label for item 26.
