# Item 22: Missed transfers and switches

**State:** partly done.

## The problem

Changes of train went unnoticed: 3 to 1 (Thu Oct 29, 4:29 pm),
and "switched to Q" (Tue Nov 3, 6:01 pm; Sat Nov 7, 5:59 pm).

## Why they're hard (looked into 2026-11-08, nothing fixed)

All three were changes across a platform with almost no steps (7 s and 17 s; at 96 St the rider stood 1:42),
so no walk off was found, and no car beacons were heard, so `train_change` can't fire.

- **96 St:** the chime went from new technology train (the 3) to R62 at the 1's closing, 10 s before leaving.
  A train change from the chime before the stop against the closing's (stash "item22: chime train change")
  split Thu Oct 29's leg at 96 St, but over the 37 sessions with legs it flagged 13 stops not walked off at,
  only 3 of them real changes (also Wed Oct 21, 6:27 pm, 96 St).
  The chime family is too noisy for this alone.
- **57 St-7 Av, N/W to Q:** the same chime, and the feeds can't tell:
  the Q's trip lists no 57 St stop, and the N the rider left reached Times Sq within the slack of the Q,
  so the N, matched at 5 Av/59 St too, wins.

The rider's ground truth for Tue Nov 3, 6:01 pm: the W from 30 Av to 57 St-7 Av, then the Q to Times Sq
("switched to Q" at 6:19 pm, right after tagging the Q's car 5048).
Tue Nov 3 also shows the 7 from Queensboro Plaza to Times Sq (the stops between have no station; item 21).

Checked again with the recorded feeds: the W `108200_N..S72R` and the Q `109100_Q..S36R`
are both at 57 St-7 Av at 6:19:30 pm, inside the rider's dwell (6:19:17 to 6:19:32 pm).
Once settled, the W reached 49 St at 6:22:26 pm, after the rider stopped at Times Sq (6:21:49 pm), so not the W.
But the Q's last Times Sq time is 6:24:06 pm, 2:17 late, so the feeds don't confirm the Q either,
and live, the W was still predicted at Times Sq at 6:22:25 pm.
The rider (2026-11-08): the feeds are often off by a little, so their times can't settle it,
but the train didn't stop at 49 St, so it was a Q on the express track.

Another one (2026-12-26): Mon Nov 16, 2:57 pm was the 3 to Crown Hts-Utica Av, the 4 to Franklin Av, then the 2,
and the 3 is shown for all of it (from Franklin Av on only since its cells were added; no route before).
The 3 was 1:31 and 2:28 late at the two stops after the change, by the feeds,
but trains the rider did stay on are up to 3:40 late (the L at 14 St, the 1 at 96 St), so lateness can't tell.

## What works: passing a station (`b8f5187`, scored by `crates/cli/examples/passes.rs`, `a1d1cfd`)

A station passed (`Fusion::passes`) is one the radio named in the subway with no lurch (kept or not),
stop, departure, or door cycle within 20 s, with the live speed at least 3 m/s while named,
no stop or lurch at its complex within 2 minutes, and stops felt before and after at other stations;
it's decided 15 s after.
The riding lines and the feeds' trips then drop the lines that stop at that platform;
with none left, the rider changed at the stop before (57 St-7 Av), to its lines that passing leaves.
The status shows the riding lines aboard when there's no route.

Replayed Tue Nov 3: 49 St passed (6:20:25 to 6:21:22 pm), the W still shown to 6:21:43 pm
(the pass is only decided then), and the Q at Times Sq from 6:22:03 pm.
Over the 37 rides with legs, 33 passes: express 2 and 3 past the 1's stations,
the 4 past Spring St and Canal St, the F past 36 St, the 1 to the 2/3 after 96 St
(Mon Oct 26, 11:22 am; Sat Oct 24, 9:09 am) and from 72 St (Mon Oct 26, 8:39 pm),
and none on the A/C on Sat Oct 31.
Without the stops felt around it, missed stops read as passes:
the 1 from 137 St to 96 St (Sat Oct 31, 10:13 to 10:20 pm, no stop felt or tapped at four stations) lost its route.

**Improved** (`cb3d2db`, `03f018d`):

- A pass now counts against the lines stopping there only if no trip the feeds listed rules it out:
  one at the stop before's station, heading toward it, that doesn't stop there (`Pass::skipped_by_a_trip`).
  Without feeds polled from the stop on, it counts as before.
- It's decided once a lurch after its window is scored, else 8 s after (was 15 s),
  and no stop felt after is needed when such a trip skips it (an express can run over 2 minutes to its next stop).

Replayed: the Q on Tue Nov 3 from 6:21:53 pm (was 6:22:03 pm), before the doors opened.
Over the 37 rides, 42 passes (was 33): 27 with a trip skipping them and 14 without feeds,
and Franklin St (Mon Oct 26, 11:36 am) not counted, on the 3 after a false stop at Houston St.
The 9 new ones are express 2 and 3 runs past the 1's stations, 49 St on Fri Oct 30, 4:04 pm,
and 49 St's BMT platform named from the 2 at 50 St; no stop was tapped during any.

**The 79 St pass at 3:13 am on Thu Oct 22 was real** (once doubted on 2026-11-08; the doubt is withdrawn).
The MTA's schedule has an overnight 3, express there (Times Sq 3:08:30 am, 72 St 3:13 am, 96 St 3:16 am);
the train left Times Sq at 3:08:18 am and 72 St at 3:12:10 am, stopped at 96 St at 3:15:03 am,
with nothing of a stop at 79 St or 86 St; the next 1 left Times Sq at 3:12:30 am.
Only the chime at 72 St, heard as the new technology train's (the 2's), says otherwise.
The rider (2026-11-09) confirms Times Sq to 96 St in about 6 minutes, getting off there.

## What's left

- A sensor sign of a change across the platform, and showing the change live
  (the express passing 49 St, named by the cell at 6:20:33 pm, is a sign the W would have stopped there).
  The change is now shown only 35 s after the station's last naming.
- Use the stop pattern itself to rule out locals that would have stopped.
- Passes of another line's platform at a complex (59 St's A/C/B/D one from the 2)
  rule out lines the rider isn't on.
- The 20 s after the last naming stays, since a cell can name the next station while the train is still stopping.
- Check whether the other passes with no feeds (14, several at 79 St at 15 to 42 mph) are missed stops.
- Houston St (Mon Oct 26, 11:36 am) should be a stop, the rider says;
  a false stop just before or after it may be what hid the Franklin St pass.
- Check the status showed each new line for these notes:
  - "switched to J" (Mon Nov 16, 1:53 pm, at 1:58:39 pm).
  - "transfer to 4" (Mon Nov 16, 2:57 pm, at 3:29:07 pm) and "switched to 2" (at 3:33:14 pm).
  - "reverse transfer, at platform" (Mon Nov 23, 2:47 pm, at 2:59:21 pm).
  - "at 3 platform" (Mon Nov 16, 2:57 pm, at 3:19:34 pm) and "at 7 platform" (Fri Nov 27, 6:20 pm, at 6:50:34 pm),
    labels for the transfers' platforms.
- Three rides began already on a train, so the line must be right from the start:
  "started on G already" (Fri Nov 27, 6:20 pm, at 6:20:45 pm),
  "already on B" (Fri Nov 27, 8:59 pm, at 8:59:51 pm),
  and "already on A" (Sat Nov 28, 5:08 pm, at 5:08:57 pm).
- While transferring on Mon Nov 16 (2:57 pm), the rider "paused a few times briefly to take pictures"
  (at 3:16:47 pm) and "also paused for a bit after getting out of the L exit since I didn't know where to transfer to the 3"
  (at 3:18:00 pm). Pauses in a walk must not read as a stop on a train or end the transfer.
