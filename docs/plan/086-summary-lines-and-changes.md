# Item 86: Wrong lines and changes in the ride summaries

**State:** not started. Found on 2026-12-29, when about 30 summaries (item 83) were compared with their taps.

The summaries say what the app believes, so each of these is a line, change, or station found wrong before that.

| Ride | What's wrong |
|---|---|
| Sat Oct 24, 10:04 pm | An express from Times Sq to 96 St, stopping only at 72 St, is called a 1 (car 6956) |
| Fri Oct 30, 4:00 pm | The same (car 6785) |
| Thu Oct 29, 5:20 pm | The A from 59 St to W 4 St is called a C |
| Sat Oct 24, 12:33 am | A change at Lorimer St that didn't happen, so it shows the L twice |
| Thu Oct 29, 4:29 pm | The change at 96 St is missed |
| Sat Oct 31, 1:11 pm | The change is put at 50 St, though the radio named Times Sq before the rider got off |
| Thu Dec 24, 3:13 pm | The airport's AirTrain is called a subway ride |
| Tue Oct 20, 6:41 pm | Only the 7 shows, because the later trains' lines aren't known, and it says 3 changes because the Grand Av stop has no station |

One more, found on the way: on Thu Oct 22, 6:18 pm, a train is listed at Delancey St-Essex St
while the rider was still walking down the stairs into the station.

`crates/cli/examples/summaries.rs` prints every ride's summary, and with `STOPS=1` the stops behind it.
