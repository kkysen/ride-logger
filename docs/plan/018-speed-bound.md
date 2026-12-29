18. The speed bound is wrong (rider, 2026-11-08). On CBTC, a train can't use its motors to accelerate past 50 mph.
    Trains generally don't exceed 55 mph, except on long downgrades without signal timers to hold them,
    like the 60 St tunnel, where the rider expects about 60 to 62 mph
    (notes on Tue Nov 3, 6:01 pm and Sat Nov 7, 5:59 pm).
    So: no powered acceleration above 50 mph on CBTC lines; 55 mph as the usual cap, not a hard one;
    above 55 only coasting down a long grade without timers. Keep the bound per line or segment.
    Also from notes: "55 mph ± 28 mph is meaningless since it's supposed to be a cap",
    braking at 55 mph doesn't bring the speed down (Tue Oct 27, 10:04 pm),
    and the speed jumps from 0 to 55 mph right after leaving a station (Sun Nov 1, 1:50 am; Tue Oct 27, 10:04 pm).
    For the grade term: "accelerating on a downgrade" (Tue Oct 27, 10:04 pm, at 11:17 pm, south from Woodlawn on the 4).
    Done in part (2026-11-08, `bd29c7b`), not on the phone: a leg underground whose riding lines are all CBTC
    end to end (the 7, the L: `live_speed::CBTC_LINES`) is capped at 50 mph, not 55.
    Fast sweep (203 legs, `no_live_smoothing`): 5 legs changed, 4 on Fri Oct 23, 7:36 pm (the L),
    one 1.22 to 1.05 (peak 55 to 50 mph); counts unchanged (30 under 0.5, 91 within 0.7 to 1.3, median 0.95, 47 over 1.3).
    Done (2026-11-08, `1a4ea9c`), not on the phone: CBTC per track segment, not per line (the rider):
    `track::CBTC_TRACK` by line and GTFS stop IDs (the 7, the L, Queens Boulevard 50 St to Kew Gardens,
    Culver Church Av to W 8 St; sources in the code), and the bound on the motors, not the speed:
    on a CBTC stretch, the reach from a stand and the acceleration ceiling's rise stop at 50 mph,
    a faster speed known from GNSS isn't pulled down. `CBTC_LINES` is gone.
    Fast sweep (204 legs, against `HEAD` the same way): counts unchanged (30, 91, 48), median 0.96 to 0.95;
    3 legs changed, all Tue Oct 20, 6:41 pm on Queens Boulevard (one 1.00 to 0.89, peak 55 to 50 mph).
    Uncertain: Culver's date in service (no source confirms it); the 63 St line and Queens Boulevard east of
    Kew Gardens are left out until a source shows them in service.
    Open: off a leg (no station known, or no track ahead), the cap and the acceleration ceiling are still 55 mph;
    no grade term yet, so the 60 St tunnel's 60 to 62 mph coasting is still cut at 55 without GNSS;
    the 0 to 55 jump after a station and braking at 55 are untouched.
