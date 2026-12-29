34. Partly done (b180c3e): the 2 from GTFS-RT keeps being lost (Mon Oct 26, 8:08 pm, at 8:19 pm). Check against v2 (item 29).
    Looked into (2026-11-15, `skip_still`, live): not reproduced at 8:19 pm, with the code now or at 0.1.16 (the phone's that night).
    The status names the 2 from 8:13:16 pm to 8:27 pm; the recorded v1 feeds list the rider's trip (`118950_2`, 5 stops from Bergen St)
    throughout, and have no polls from 8:17:41 pm to 8:20:14 pm (no cell under the East River), which changes nothing.
    What is lost: (1) no route before 8:13:16 pm, as stop detection found no stop at Atlantic Av or Nevins St until 8:12:30 pm (item 7);
    (2) from 8:27 pm the route drops each time the cell names a station the 2 doesn't serve while it runs express
    (Canal St, Houston St, Christopher St, 23 St and 28 St, all the 1's): the `stops_here` filter in `Fusion::status`.
    v2 (item 29) wouldn't change either: the trip is in v1 at every stop.
    Fix tried, not committed (stash "item 34: keep the route at a cell-named station..."): apply that filter only at a station the train stopped at.
    Scored (2026-11-15, live, `no_live_smoothing`, `skip_still`, the 37 sessions with legs, 2 replays of about 3 minutes each; scratch example `routeonlegs`, taps unused):
    time on legs with a route named 15721 s of 25731 s to 16881 s (61% to 66%), drops 45 to 21, flips 1 to 3; 9 sessions changed, none lost time.
    Not landed: part of the gain is a wrong route, which the filter had been hiding by accident.
    On Fri Oct 30, 4:02 pm, the 1 locals 50 St to 96 St (4:04 to 4:11 pm) read GS (none before), and the stale 3 stays at 103 St until 4:18 pm (flip 3 to 1);
    on Sat Oct 31, 9:57 pm, the 3 reads at 86 St, 79 St, 66 St and 59 St (10:25 to 10:29 pm) while the rider is on a 1 (flip 3 to 1 at 50 St).
    Also new 3s on Sat Oct 24 8:51 am, Mon Oct 26 11:10 am and Thu Oct 29 11:07 pm, and GS on Sat Oct 24 10:04 pm: not checked against the rides.
    The 2 on Mon Oct 26, 8:08 pm gains 120 s and Tue Nov 3, 6:01 pm 10 s (drops 8 to 2, 1 to 0), so the filter is right to be relaxed only if the route is also trustworthy:
    the next try should keep the filter unless the feeds' trip itself lists the station as passed express (the trip's stop list, not the cell).
    Second try (2026-11-15, not landed; stash "item 34 fix v11"), scored the same way at `e582069`, whose base is 15621 s named, 44 drops, 1 flip
    (not the 15721 s and 45 above: item 43's live speed changed Sat Oct 24, 8:51 am):
    15621 s to 17101 s of 25731 s (61% to 66%), drops 44 to 21, flips 1 to 2; 14 sessions changed, each checked against the taps and the recorded feeds.
    Checked against the feeds, two of the wrong routes above weren't wrong:
    - Sat Oct 31, 9:57 pm was the 3 from 10:23 pm, not a 1: trip `133150_3..S01R` is within 11 s of each tap (96 St, 72 St, Times Sq, 34 St, 14 St), with nothing tapped between.
      The 3 at 86 St to 59 St was right; the wrong route was the base's 1 from 10:29 pm, from an untapped stop record at 59 St, which ruled out the 3 for a 1 ahead.
    - Fri Oct 30, 4:02 pm: the first train was the 2 (`095900_2..N01R`, Times Sq 4:02 pm, 72 St 4:07 pm, 96 St 4:11 pm), the second the 1 from 96 St.
      Its GS came from the boarding stop named at Times Sq's shuttle platform (`902`): a trip of another line matches only at a stop's own platform, so only GS could.
      Its 3 at 96 St was a southbound 3 (`094600_3..S06R`): stop IDs drop their direction, so one stop matched a train going the other way.
    What the try does (`trips.rs`, `track.rs`, `Fusion::route` and `Fusion::status`):
    - A trip runs through a station when the station is between two of its stops in a row on a GTFS shape, at that time (`track::runs_through`).
      At a station named then, the route is kept if the line stops there or its trip runs through it: the 2 express past the 1's stations (Mon Oct 26, 8:08 pm) and the 3 past 86 St to 59 St.
    - No trip that went elsewhere than the stations the radio named since the first stop: the shuttle is gone at 50 St, a 3 from 96 St at 103 St.
    - One stop record at a station the trip runs through neither matches nor rules it out (the 59 St one); several do rule it out (the late-night 2 local isn't the 3 ahead, Fri Oct 23, 1:52 am).
    - No trip whose times at the rider's stations run the other way; stops in one dwell count once, and of two stops at one complex with a departure between, only the first counts (34 St named Times Sq, Fri Oct 23, 7:43 pm).
    Right now and wrong before: the 3 on Sat Oct 24, 8:51 am, Mon Oct 26, 11:10 am, Thu Oct 29, 11:07 pm and Sat Oct 31, 9:57 pm; the 2 on Mon Oct 26, 8:08 pm (the base's 1 at 72 St gone) and Tue Nov 3, 6:01 pm;
    the A on Sat Oct 31, 4:58 pm (the base's C at 125 St gone); no GS on Fri Oct 30 or Sat Oct 24, 10:04 pm.
    Not landed: wrong routes remain on checked rides.
    - A missed walk-off across the platform keeps the train left: the 2 shown at 96 St while the rider waits for and rides the 1 to 103 St, Fri Oct 30, 4:12 to 4:17 pm (the base showed a 3) and Sat Oct 24, 10:32 to 10:38 pm (new: the base had no route).
      Dropping the stops before a walk, as the riding lines do, cost 1090 s of right routes (walks inside trains); dropping a trip that got to its next stop while the radio still named the one it left cost right routes where one cell covers two stations.
    - The radio's platform within a complex is arbitrary, and a stop matches only its platform's lines: the Q from DeKalb Av named the 4 and the 6 at Canal St and Union Sq (Sat Oct 24, 10:15 to 10:20 pm, as before),
      and the late-night 2 lost at 59 St's A/B/C/D platform. Matching at the whole complex until the riding lines pick a platform is the likely fix, untested.
    - Untapped stop records at local stations still name a local over the express: the N for the Q from Union Sq to Canal St, Sat Oct 31, 1:42 to 1:46 pm (as before).
    Landed (2026-11-15, b180c3e): the second try plus a stayed-behind check, scored the same way at `d61772b` (base unchanged: 15621 s, 44 drops, 1 flip):
    15621 s to 16231 s of 25731 s named, drops 44 to 15, flips 1 to 2; the second try alone was 17101 s, 21, 2.
    - The 96 St walk-off: the stop records missed both (Fri Oct 30 a false departure 18 s into the stop, before the walk; Sat Oct 24 a hold short of the platform, the platform stop never recorded),
      and the live speed ran to 55 mph on the platform on Fri Oct 30 (4:12:36 to 4:15:25 pm, item 27), so neither is a signal there.
      The feeds are: the trips now keep when a poll stopped listing a stop (the train left it).
      When the rider walked while the trip was at their station and the radio still named it 60 s after the feeds dropped it, the stops up to the walk are another train's (`Fusion::left_behind`); no route until known, or until the radio names another station.
      Both rides now show no route from the walk until the 1 is matched at 103 St.
    - Cost against the second try, all routes withheld, none wrong: 860 s, mostly boardings from the platform waiting for the next station to be named
      (Fri Oct 23, 5:51 pm at 110 St; Tue Oct 27, 5:23 pm; Thu Oct 29, 1:23 am at 14 St; Sat Oct 31, 9:57 pm at 191 St; 40 to 90 s each).
      On Sat Nov 7, 5:59 pm it also removed the wrong N at 57 St and R at Times Sq after the rider walked off, and on Thu Oct 29, 11:07 pm the 3 after walking off at 96 St.
    - Checked against the feeds: the new 2 on Sat Oct 31, 1:11 pm (66 St to Times Sq, the base had a 1) is right: trip `075950_2..S01R` is at 72 St at 1:29:57 pm (tap 1:29:50 pm) and Times Sq at 1:34:05 pm.
    Left open: the Q named the 4 and 6 at Canal St and Union Sq (Sat Oct 24, 10:15 pm; matching at the whole complex, untried),
    the N for the Q at untapped local stops (Sat Oct 31, 1:44 pm, still the N from 1:44:28 pm),
    and a boarding walk withholding the route until the next station is named (a walk that ends at a departure from the stop could be told apart).
    Rider's idea (2026-11-15): while the route is unknown after boarding at a platform, show every line whose trip is at that station then in the recorded feeds,
      e.g. "1/2/3" at 96 St when a 1 and a 2 or 3 are both there, in the MTA's order (item 38), narrowed as stations and stops rule lines out.
      Mostly there already: with no route, the lines the train could be are shown, narrowed by its stations.
      Over all 75 rides, for the time riding: the route, right, 60.5%; no route but one line, right, 13.6%; several lines, the right one among them, 13.6%.
      Tried and dropped (2026-12-26): narrowing those to the lines with a trip at the last stop as the train stood there, give or take 45 s.
      One line, right, for 7:00 more of 15:55 h, but one wrong line for 2:00 more: trains of the lines sharing a platform come too close together.
