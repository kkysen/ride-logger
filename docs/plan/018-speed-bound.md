# Item 18: The speed bound on trains

**State:** partly done, not on the phone when written.

## What the rider said (2026-11-08)

The bound was wrong. On CBTC, a train can't use its motors to speed up past 50 mph.
Trains generally don't go over 55 mph, except on long downgrades with no signal timers to hold them,
like the 60 St tunnel, where the rider expects about 60 to 62 mph
(notes on Tue Nov 3, 6:01 pm and Sat Nov 7, 5:59 pm).

So: no powered speeding up above 50 mph on CBTC lines;
55 mph as the usual cap, not a hard one;
and above 55 only when coasting down a long grade without timers.
Keep the bound per line or segment.

Related notes:

- "55 mph ± 28 mph is meaningless since it's supposed to be a cap";
  braking at 55 mph didn't bring the speed down (Tue Oct 27, 10:04 pm).
- The speed jumps from 0 to 55 mph right after leaving a station
  (Sun Nov 1, 1:50 am; Tue Oct 27, 10:04 pm).
- For the grade term: "accelerating on a downgrade"
  (Tue Oct 27, 10:04 pm, at 11:17 pm, going south from Woodlawn on the 4).

## What was done

**First** (2026-11-08, `bd29c7b`): an underground leg whose lines are all CBTC end to end (the 7 and L,
`live_speed::CBTC_LINES`) was capped at 50 mph.
A quick sweep of 203 legs (`no_live_smoothing`) changed 5, 4 of them on Fri Oct 23, 7:36 pm (the L),
one from 1.22 to 1.05 of the track (peak 55 to 50 mph). The counts didn't change
(30 legs under 0.5 of the track, 91 within 0.7 to 1.3, median 0.95, 47 over 1.3).

**Then** (2026-11-08, `1a4ea9c`), per track segment, not per line, as the rider asked
(this replaced the first, and `CBTC_LINES` is gone):

- `track::CBTC_TRACK` lists segments by line and GTFS stop IDs, with sources in the code:
  the 7, the L, Queens Boulevard from 50 St to Kew Gardens, and Culver from Church Av to W 8 St.
- The bound is on the motors, not the speed:
  on a CBTC stretch, the reach from a stand and the acceleration ceiling's rise stop at 50 mph,
  and a faster speed known from GNSS isn't pulled down.

A quick sweep of 204 legs changed 3, all on Tue Oct 20, 6:41 pm on Queens Boulevard
(one from 1.00 to 0.89, peak 55 to 50 mph). The counts didn't change (30, 91, 48; median 0.96 to 0.95).

Uncertain: when Culver's CBTC entered service (no source confirms it).
The 63 St line and Queens Boulevard east of Kew Gardens are left out until a source shows them in service.

## What's left

- Off a leg (no station known, or no track ahead), the cap and the acceleration ceiling are still 55 mph.
- There's no grade term yet, so the 60 St tunnel's 60 to 62 mph coasting is still cut to 55 without GNSS.
- The 0 to 55 jump after a station, and braking at 55, are untouched.
