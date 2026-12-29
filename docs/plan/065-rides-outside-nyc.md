65. Rides outside the NYC subway (rider, 2026-12-24 and 26: "add Amtrak support"; "need different speed limits for different lines in different cities").
    Pulled 2026-12-28, all recorded on 0.1.29: Amtrak train 45 (Thu Dec 24, 1:37 pm, 5 min with audio, then 1:42 pm, 1:25 h without),
    the SEPTA T1 (Thu Dec 24, 3:13 pm), and the SEPTA L (Sat Dec 26, 1:43 pm, car 1178, the first car).
    Replayed with the working tree of 2026-12-28 (`eac81a5` and the changes since committed up to `e40a6ad`) unless it says 0.1.29.
    - What is NYC's only: the stations, the tracks, the lines, the train feeds, the door chimes and car types, and the 55 mph cap.
      Outside the city no stop is named. The SEPTA L shows as an R62, and Amtrak as an NTT, then an R62, in the tunnel.
      Amtrak shows as the subway in the tunnel until 1:41:18 pm, and again around Newark (1:48:56 to 1:50:16 pm, 1:52:36 to 1:54:26 pm).
      To do: a region or railway for each ride, found from where it is, that picks all of these; no NYC car type or line outside NYC.
    - Speed limits per line. With GNSS, Amtrak's speed is right, up to 125 mph; there the cap doesn't bind.
      In the North River tunnel, with no GNSS, it does: the replayed speed sits at 55 mph for almost 2:00, then jumps to 86 mph
      when the status changes from subway to vehicle, and it is 60 mph where GNSS comes back.
      That is 6.3 km by the first fix, 4.9 km in a straight line from Penn Station (if it started there), so far too long.
      The 86 mph is from the change that takes the subway's cap off other rides (`981f973`); the drift under it is older.
      The live speed (replayed) did better there: 45 to 52 mph over the last minute before GNSS.
      The SEPTA L's limit is 55 mph (a SEPTA instructor, in the Inquirer, 2024-01-11), so its cap is the same as NYC's by chance;
      this ride's smoothed speed tops out at 41 mph.
    - Amtrak's stops: Newark is found, but not Trenton (tapped 2:26:37 pm) or Philadelphia (3:06:16 pm), with GNSS at 0 at Trenton.
      Of the 11 stops listed, 10 are false: 9 at 64 to 123 mph, and 1 at 28 mph.
      A stop should never be listed while fresh GNSS says the train is moving that fast.
      Fixed (`a42d374`, not on the phone): 3 stops listed, at Newark, Trenton, and Philadelphia 30 St, none false.
      Philadelphia's is 12 s before the tap, with the phone nearly still and no GNSS; getting off is 2 s before its tap.
    - The 86 mph in the tunnel only comes without the map's railroads: with them (replayed 2026-12-29) it rises smoothly to 62 mph,
      and is 59 mph where GNSS comes back.
    - The SEPTA T1: 2 of 4 tapped stops found, and live the second lasts 2:05, over the ride to the next.
      Live, the status changes between vehicle, subway, and unknown 9 times in 5 min.
    - Design (decided with the rider, 2026-12-28): rail everywhere in the world, from OpenStreetMap, with agencies' own data where it exists.
      One file per fixed square of the map, holding its stations, lines, and tracks, with tunnels and speed limits.
      Common places are built ahead and hosted on `ride-logger`'s GitHub releases; anywhere else, the phone gets the square from public servers.
      Nothing is published without the rider's yes. The builder, `crates/rail`, is in progress.
      Then: the fusion uses these files instead of NYC's built-in ones, and these rides are replayed on them.
    - Built (2026-12-28), not tried on the phone: the squares and their builder (`d827703`), the stations and tracks from them (`8f627fc`),
      trains, speed limits, and stops from the map's tracks (`5dae609`), the download while recording (`c847793`),
      and the downloaded tracks on the map with no network (`7934acc`).
      The phone always asks the public server for now: about 2.5 MB downloaded for Philadelphia's square, and 84 KB kept.
      At that size, no files are built ahead or hosted for now (rider, 2026-12-28: "yes skip for now").
      SEPTA's stations are named from OpenStreetMap, without its GTFS.
    - Replayed with it: Amtrak lists only Newark and Trenton, both within 11 s of the taps, and none of the 10 false stops.
      On 75 NYC rides, not listing a stop while GNSS has the train moving fast takes the stops listed from 895 to 836,
      and the tapped stops found from 488 to 487 of 518.
      The one lost is Gun Hill Rd (Tue Oct 27, 10:04 pm): the walk off the train was only taken for leaving
      because of a false stop, now gone, between it and E 180 St, where the rider had already gotten off once.
      Looking for the fast fixes 1 to 4 s after the lurch instead of around it doesn't get it back, so that was dropped.
    - Left: Philadelphia on Amtrak (item 70); the T1's second stop, named 33rd St like its first; and one false stop on the L, by 13th St.
    - Data to look into: SEPTA's GTFS (`https://github.com/septadev/GTFS`) and Amtrak's (`https://content.amtrak.com/content/gtfs/GTFS.zip`).
      Not downloaded or checked yet. Whether SEPTA has a real-time feed for the L is unknown, and no official one for Amtrak was found.
    - A ride starting outside NYC with no position yet polls all of the MTA's feeds once (9 responses on both SEPTA rides); small, but useless.
