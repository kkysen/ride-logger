# Item 34: The route from the live feeds keeps being lost

**State:** partly done (`b180c3e`, 2026-11-15).

## The problem

The 2 from the live feed kept being lost (Mon Oct 26, 8:08 pm, at 8:19 pm).
The version 2 feeds (item 29) wouldn't change it, since the trip is in version 1 at every stop.

## What was found

The 8:19 pm loss didn't reproduce, with the current code or 0.1.16 (the phone's that night):
the status names the 2 from 8:13:16 pm to 8:27 pm.
The recorded feeds list the rider's trip (`118950_2`) throughout,
with no polls from 8:17:41 to 8:20:14 pm (no cell under the East River), which changes nothing.
What is lost:

1. No route before 8:13:16 pm, because no stop was found at Atlantic Av or Nevins St until 8:12:30 pm (item 7).
2. From 8:27 pm, the route drops each time the cell names a station the 2 doesn't serve while running express
   (Canal St, Houston St, Christopher St, 23 St, and 28 St, all the 1's),
   from the `stops_here` filter in `Fusion::status`.

## What landed

The second try plus a "stayed behind" check.
The rules, in `trips.rs`, `track.rs`, `Fusion::route`, and `Fusion::status`:

- A trip runs through a station when it's between two of its stops in a row on a shape at that time
  (`track::runs_through`). The route is kept at a named station if the line stops there or runs through it.
- No trip that went elsewhere than the stations the radio named since the first stop.
- One stop record at a station the trip runs through neither matches nor rules it out; several rule it out.
- No trip whose times at the rider's stations run the other way; stops in one dwell count once;
  and of two stops at one complex with a departure between them, only the first counts.
- **Stayed behind** (`Fusion::left_behind`): the trips keep when a poll stopped listing a stop.
  When the rider walked while the trip was at their station,
  and the radio still named it 60 s after the feeds dropped it,
  the stops up to the walk are another train's, and no route shows until one is known or another station is named.

## Results

Scored with the scratch example `routeonlegs` at `d61772b` over the 37 sessions with legs (live, `no_live_smoothing`, `skip_still`):

| | Time on legs with a route named (of 25731 s) | Drops | Flips |
|---|---|---|---|
| Base | 15621 s | 44 | 1 |
| Second try alone | 17101 s | 21 | 2 |
| Landed | 16231 s | 15 | 2 |

The cost against the second try is 860 s of routes withheld (none wrong),
mostly boardings from the platform waiting for the next station to be named
(Fri Oct 23, 5:51 pm at 110 St; Tue Oct 27, 5:23 pm; Thu Oct 29, 1:23 am at 14 St;
Sat Oct 31, 9:57 pm at 191 St; 40 to 90 s each).
It also removed some wrong routes after walking off (Sat Nov 7, 5:59 pm; Thu Oct 29, 11:07 pm).
Right now and wrong before: the 3 on Sat Oct 24, 8:51 am, Mon Oct 26, 11:10 am, Thu Oct 29, 11:07 pm,
and Sat Oct 31, 9:57 pm; the 2 on Mon Oct 26, 8:08 pm and Tue Nov 3, 6:01 pm;
the A on Sat Oct 31, 4:58 pm; and no shuttle (GS) on Fri Oct 30 or Sat Oct 24, 10:04 pm.
A new 2 on Sat Oct 31, 1:11 pm (66 St to Times Sq) is right: trip `075950_2..S01R` is at 72 St at 1:29:57 pm
(tap 1:29:50 pm) and Times Sq at 1:34:05 pm.

Lessons from the feeds, in case this is revisited:

- Sat Oct 31, 9:57 pm really was the 3 from 10:23 pm (`133150_3..S01R` within 11 s of each tap),
  though it first looked like a wrong route.
- On Fri Oct 30, 4:02 pm, the first train was the 2 (`095900_2..N01R`) and the second the 1 from 96 St.
  Its wrong shuttle came from a stop named at Times Sq's shuttle platform (`902`),
  and its wrong 3 at 96 St was southbound (`094600_3..S06R`): stop IDs drop their direction.

The second try was first scored at `e582069`, against a base of 15621 s named, 44 drops, and 1 flip.

A first, simpler fix (apply the filter only at a station the train stopped at; stash
"item 34: keep the route at a cell-named station...") scored 15721 to 16881 s named (61% to 66%), drops 45 to 21,
but wasn't landed, since part of the gain was wrong routes the filter had hidden by accident.
The second try is also in the stash "item 34 fix v11".

## What's left

- The radio's platform within a complex is arbitrary:
  the Q from DeKalb Av named the 4 and 6 at Canal St and Union Sq (Sat Oct 24, 10:15 to 10:20 pm),
  and the late-night 2 is lost at 59 St's A/B/C/D platform.
  Matching at the whole complex until the riding lines pick a platform is untested.
- Untapped stop records at local stations still name a local over the express
  (the N for the Q from Union Sq to Canal St, Sat Oct 31, 1:42 to 1:46 pm).
- One stop record at a station a trip runs through neither matches it nor rules it out,
  but several rule it out (the late-night 2 local isn't the 3 ahead, Fri Oct 23, 1:52 am).
  Of two stops at one complex, only the first counts (34 St named Times Sq, Fri Oct 23, 7:43 pm).
- A missed walk off across the platform keeps the train that was left
  (the 2 shown at 96 St while the rider waits for and rides the 1 to 103 St, Fri Oct 30, 4:12 to 4:17 pm,
  and Sat Oct 24, 10:32 to 10:38 pm); "stayed behind" withholds the route there.
  Both stop records missed it, and the live speed ran to 55 mph on the platform on Fri Oct 30
  (4:12:36 to 4:15:25 pm), so only the feeds could say.
  Dropping all stops before a walk was tried, but cost 1090 s of right routes (walks inside trains),
  and dropping a trip that got to its next stop while the radio still named the last one
  cost right routes where one cell covers two stations.
- A boarding walk withholds the route until the next station is named;
  a walk ending at a departure from the stop could be told apart.

**The rider's idea** (2026-11-15): while the route is unknown after boarding at a platform,
show every line whose trip is at that station then in the recorded feeds,
for example "1/2/3" at 96 St, in the MTA's order (item 38), narrowed as stations and stops rule lines out.
It's mostly there already: with no route, the lines the train could be are shown, narrowed by its stations.
Over all 75 rides, of the time riding: the route shown and right 60.5%,
no route but one line, right, 13.6%, and several lines including the right one 13.6%.
Narrowing those to lines with a trip at the last stop as the train stood there (give or take 45 s)
was tried and dropped (2026-12-26): one right line for 7:00 more of 15:55 h, but one wrong line for 2:00 more,
since trains of lines sharing a platform come too close together.
