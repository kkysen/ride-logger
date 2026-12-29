# Item 21: Wrong lines and stations in the status

**State:** partly done, not on the phone when written (most work from 2026-11-08 and 2026-12-26).

## The problem

The status named lines that don't serve the station, and wrong stations. From notes:

- "6 train doesn't go anywhere near Astoria Blvd" (Sat Nov 7, 2:29 pm).
- "E at 59th but the E doesn't go there" (Sat Oct 31, 4:58 pm).
- 103 St on the 3, which doesn't stop there (Thu Oct 29, 11:07 pm).
- 14 St while at 18 St, corrected later (Thu Oct 29, 1:23 am).

The rule is that a line must serve the station it's named at.

## What was fixed

**Lines that don't stop at the station** (2026-11-08):

- A route that doesn't stop at the station's complex (`stations::serves`) isn't named,
  and the riding lines narrow to those that do (`be81507`).
- A stop since the last door cycle names the station, not the door cycle's (`169868d`).
- Replayed with `skip_still`: no route at Astoria Blvd until the N matches,
  none at 59 St (R211 cars are named), none at 103 St,
  and 18 St from 1:25:38 am instead of 1:26:08 am.

**Stale lines** (2026-11-08):

- The 7 on Tue Nov 3 was matched at Queensboro Plaza, named at its 7 platform
  (the MTA lists the 7 and N/W platforms at one spot), with the W's stops no longer in the feeds.
  Platforms at one spot now count as one, and only a line serving every stop's complex matches (`83660f7`).
  The riding lines narrow by complex, so that stop doesn't start them over as the 7 (`018956c`).
- Replayed: the W at Queensboro Plaza, then no route to Times Sq instead of the 7;
  the N, not the 7, there on Sat Nov 7, 5:59 pm; no 6 at 125 St on the bus (Sat Nov 7, 2:29 pm);
  Sat Oct 31, 4:58 pm names the C for the A from 125 St (R211 cars either way);
  Thu Oct 29 (1:23 am, 4:29 pm, 11:07 pm) and Fri Oct 23, 7:36 pm are unchanged.
- **Tried and dropped:** no route after walking since its newest stop (2 step windows, as `walked`):
  steps in the car dropped the right 3 for minutes on Thu Oct 29, 11:07 pm.

**A or C on Sat Oct 31, 4:58 pm** (`41c2dd4`): it was the A, from the recorded live feed.
That weekend the A ran local below 59 St (track A2), then express from 59 St to 125 St (A4),
and the C ran only from 59 St north.
The A's trip `097250_A..N` lists 42 St-Port Authority, 50 St, 59 St, 125 St, and 145 St
within a minute or two of the rider's stops (left 42 St 5:12:28 pm, 125 St 5:24:28 pm);
the C left 59 St at 5:12:52 pm, before the rider got there.
The status had dropped the A because the MTA lists 50 St for the C and E only,
so the E stopping there won ("says E at 59th").
A trip the feeds list at a stop's own platform now counts as serving it.
Replayed: the A from 50 St on to 168 St, but for one C at 125 St (5:25:59 pm);
no change on Thu Oct 29, 4:29 pm, Tue Nov 3, 6:01 pm, or Sat Nov 7.

**No line from Queensboro Plaza to Times Sq on Tue Nov 3** (`1d4f5bf`): the W is now kept.
The cell names those stops a station early (Broadway at 30 Av, Queensboro Plaza at 39 Av),
and once the feeds settled the W's Queensboro Plaza at 6:12:10 pm,
1:27 after the stop named there, nothing matched the newest stop or the stops after.
A trip matched at each older stop is now kept while no newer stop rules it out
(a platform its line doesn't stop at, or a stop before it reached only after the rider left),
and never from the newer stops' times alone.
Replayed: the W from Broadway through Queensboro Plaza, Lexington Av/59 St, 5 Av/59 St, and 57 St-7 Av,
but for 10 s walking blips (6:12:43, 6:13:33, 6:19:03 pm), and still the W at Times Sq on the Q (item 22).

**The N or W lost from Queensboro Plaza on** (2026-12-26;
Mon Nov 9, 4:16 pm, Tue Nov 3, 6:01 pm, and Sat Nov 7, 5:59 pm):
the radio names Queens Plaza there, 300 m off, where neither stops, which ruled the trip out.
A station named within 400 m of a stop while the train is there no longer does.
Over all 75 rides (`data/work/i64/statuses.sh`), the route shown stops at every station of the train
for 58.9% of the time riding (57.3% before), none is shown for 32.1%,
and a wrong one for 9.0% (some of it real, such as the A running local).

**The 6 shown for 11:30 on a 5** (2026-12-26, Tue Oct 27, 10:04 pm):
it was matched at 125 St alone, then kept through five stops with no cell.
After two such stops, a route from a single named stop isn't shown.
The share of wrong routes fell to 8.3% (from 9.0%).

**The M60 bus taken for the subway** (2026-12-26;
Tue Nov 3, 1:47 pm, Sat Nov 7, 2:29 pm, Mon Nov 9, 12:50 pm):
a station's Wi-Fi reaches the street, so each stop and light near an entrance on 125 St was "subway".
After a good fix while moving off open track, that Wi-Fi now counts only once good fixes stop for 4 s.
Stations also stop flickering while walking by. The route is right for 59.1% of the time riding (58.8% before).
It's worse on Mon Nov 9, 4:16 pm: 59 St entered fast is noticed 10 s later, and the 1 is shown 3:30 later.

## What's left

- The station itself can be wrong, from the cell at speed
  (103 St on the 3; the rider was on the 3, and once the 1 is matched there).
- A route stale from before a walk (the 6) still needs the station to show.
- The 3 is kept after the walk across 96 St to the 1 (Thu Oct 29, 11:19 pm) until 103 St is named.
- The bus still counts as a subway at Astoria Blvd, by the elevated N and W (within 60 m of its track).
- `just test-rust` failed on the untracked `crates/cli/examples/entrance_export.rs` (no `no_live_smoothing`);
  item 15 later fixed `just test-rust`.
