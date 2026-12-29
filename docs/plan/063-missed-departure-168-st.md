# Item 63: A missed departure at 168 St

**State:** partly done (`5139e43`, in 0.1.29).

## The report

"at 168 St, it didn't notice I left, and so missed 157 St" (rider, 2026-12-24).
On Wed Dec 23, 5:33 pm, 168 St's stop lasted from 5:49:13 to 5:51:23 pm (130 s), and 157 St had no stop.

## Causes and fixes

- The departure from 168 St was felt (5:49:38 pm, as tapped) but its closing wasn't heard,
  so `stop_records` took 157 St's closing as 168 St's.
  Now a closing after a departure, with another station named since, is another stop's.
- The stop at 157 St (tapped 5:51:00 pm) wasn't found by its lurch (live speed only fell to 2.8 mph),
  but the doors were heard (closed 5:51:23 pm) and the radio named it, which is enough to add the stop.
  41 more stops are found this way over all sessions, 40 confirmed by taps
  (59 St-Columbus Circle on Sun Nov 1, 1:50 am had none near);
  416 of 518 tapped are found, from 381.

## What's left

Such a stop shows only about a minute after its closing,
and 4 of the 41 are timed 20 to 55 s late (long dwells, whose opening isn't used).
Live speed over the legs is about the same (within 0.7 to 1.3 of the track, 127 then 122 of 265).

The rides of Sat Dec 19, 7:52 pm and Sun Dec 20, 3:07 am, pulled with this one, have no notes
(car 1862 is tagged on the second).
