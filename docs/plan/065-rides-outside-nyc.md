# Item 65: Rides outside the NYC subway

**State:** partly done.

## What the rider asked

"add Amtrak support" and "need different speed limits for different lines in different cities" (2026-12-24 and 26).

## Test rides (pulled 2026-12-28, all on 0.1.29)

- Amtrak train 45 (Thu Dec 24, 1:37 pm, 5 minutes with audio; then 1:42 pm, 1:25 h without).
- The SEPTA T1 (Thu Dec 24, 3:13 pm).
- The SEPTA L (Sat Dec 26, 1:43 pm, car 1178, the first car).

They were replayed with the working tree of 2026-12-28 (`eac81a5` and changes up to `e40a6ad`), unless it says 0.1.29.

## What was NYC only

The stations, tracks, lines, train feeds, door chimes, car types, and the 55 mph cap.
Outside the city no stop was named; SEPTA's L showed as an R62, and Amtrak as a new technology train
then an R62 in the tunnel; Amtrak showed as the subway in the tunnel until 1:41:18 pm,
and again around Newark (1:48:56 to 1:50:16 pm, and 1:52:36 to 1:54:26 pm).

## Design (decided with the rider, 2026-12-28)

Rail everywhere in the world, from OpenStreetMap, with agencies' own data where it exists:
one file per fixed square of the map, holding its stations, lines, and tracks, with tunnels and speed limits.
Common places are built ahead and hosted on `ride-logger`'s GitHub releases;
anywhere else, the phone gets the square from public servers. Nothing is published without the rider's yes.
The fusion uses these files instead of NYC's built-in ones.

## What's built (2026-12-28, not tried on the phone)

The squares and their builder, `crates/rail` (`d827703`); stations and tracks from them (`8f627fc`);
trains, speed limits, and stops from the map's tracks (`5dae609`); download while recording (`c847793`);
and downloaded tracks on the map with no network (`7934acc`).

The phone always asks the public server for now: about 2.5 MB downloaded for Philadelphia's square,
and 84 KB kept. At that size, no files are built ahead or hosted for now (rider: "yes skip for now").
SEPTA's stations are named from OpenStreetMap, without its GTFS.

## Results with it

- Amtrak lists only Newark and Trenton, both within 11 s of the taps, and none of the 10 false stops.
- On 75 NYC rides, not listing a stop while GNSS shows the train moving fast
  takes stops listed from 895 to 836, and tapped stops found from 488 to 487 of 518.
  The one lost is Gun Hill Rd (Tue Oct 27, 10:04 pm): the walk off was only taken for leaving
  because of a false stop, now gone, between it and E 180 St.
  Looking for fast fixes 1 to 4 s after the lurch didn't get it back, so that was dropped.
  (Item 71 later fixed this and got back to 488.)

## Speed limits and Amtrak in detail

- With GNSS, Amtrak's speed is right, up to 125 mph; the cap doesn't bind there.
- In the North River tunnel with no GNSS it did: the replayed speed sat at 55 mph for almost 2:00,
  jumped to 86 mph when the status changed from subway to vehicle, and was 60 mph where GNSS returned.
  That's 6.3 km by the first fix, against 4.9 km in a straight line from Penn Station, so too long.
  The 86 comes from taking the subway's cap off other rides (`981f973`); the drift is older.
  The live speed did better there (45 to 52 mph in the minute before GNSS).
  With the map's railroads (replayed 2026-12-29) it rises smoothly to 62 mph and is 59 where GNSS returns.
- Stops (before the fix): Newark found, but not Trenton (tapped 2:26:37 pm) or Philadelphia (3:06:16 pm),
  with GNSS at 0 at Trenton, and 10 of 11 listed stops false (9 at 64 to 123 mph, 1 at 28).
  A stop should never be listed while fresh GNSS shows the train moving that fast.
  `162daf3` (on the phone in 0.1.32) lists 3 stops, at Newark, Trenton, and Philadelphia 30 St, none false.
  Philadelphia's is 12 s before the tap, with the phone nearly still and no GNSS; getting off is 2 s before its tap.
- The SEPTA L's limit is 55 mph (a SEPTA instructor, in the Inquirer, 2024-01-11),
  the same as NYC's cap by chance; this ride's smoothed speed tops out at 41 mph.
- The SEPTA T1: 2 of 4 tapped stops found, and live the second lasts 2:05, over the ride to the next.
  The live status changes between vehicle, subway, and unknown 9 times in 5 minutes.
- A ride starting outside NYC with no position polls all of the MTA's feeds once
  (9 responses on both SEPTA rides): small, but useless.

## What's left

- A region or railway for each ride, found from where it is, that picks stations, lines, feeds, chimes, car types,
  and caps, with no NYC car type or line outside NYC.
- Philadelphia on Amtrak (item 70).
- The T1's second stop, named 33rd St like its first.
- One false stop on the L, by 13th St.
- SEPTA's GTFS (`https://github.com/septadev/GTFS`) and Amtrak's
  (`https://content.amtrak.com/content/gtfs/GTFS.zip`) aren't downloaded or checked yet.
  Whether SEPTA has a real-time feed for the L is unknown, and no official one for Amtrak was found.
