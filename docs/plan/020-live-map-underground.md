20. Done, unchecked on the phone (`34cfce3`, `6b7d63f`, `10fdd80`, `00681c8`): the live map underground, noted on
    four rides, the latest Sat Nov 7, 5:59 pm. `Fusion::recent_track_path`, drawn under the GPS path:
    each leg between stations once the train stops at its far station (placed as a past ride's by `track::Along`);
    into a tunnel from the last good fix to the first station (`track::to_station`; Queensboro Plaza to 5 Av/59 St
    on Sat Nov 7), and out of one; the leg in progress through the next 4 stations on the riding line
    (`track::ahead`), by the live speeds' distance times the median of the window's legs' track over it
    (a stopgap: see item 27; the live speed underground has no steady factor).
    The map follows the newest point of either path. `crates/cli/examples/livetrack.rs` (`skip_still`):
    legs within 4 and 7 m of the past-ride path; the newest point at each tick against the whole-ride replay's place:
    Sat Nov 7, 5:59 pm median 0 m, 90th 54 m, max 635 m; Thu Nov 5, 10:06 pm 0, 653, 1033 m. 173 to 225 us a tick.
    Left: the leg in progress lags or leads by up to 1 km (live speeds underground); a station stop the app
    misses makes a leg past it; walking into a station (no train path from the street) isn't drawn, by design.
    The Queensboro Plaza walk off at 6:11 pm on Sat Nov 7 (then a departure at 6:13 pm) is the app's guess, not the rider's:
    the rider doesn't remember changing trains there; check it against the steps.
    Notes that the map wasn't drawn underground: Mon Oct 26, 8:08 pm (at 8:48 pm), Tue Oct 27, 10:04 pm (at 11:51 pm),
    Sat Nov 7, 5:59 pm (at 6:28 pm).
