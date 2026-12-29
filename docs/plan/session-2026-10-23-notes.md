## Session 2026-10-23 to 24: app changes, and what's open

App 0.1.9 (on the phone, installed 2026-10-24 from `120d5ae`), reported live by the rider on the 2026-10-23 rides
and built the same night:
- Walking ends the live hold at a likely stop (`5a8177c`): underground it read 0 mph walking after getting off.
- The "< v + sigma" bound is capped at the subway's 55 mph (`266c174`).
- `transfer m:ss` from walking off a train until on another, instead of the stop's time (`4b3efcb`).
  It ends on a departure with no steps around it, or a car heard as the rider's for 3 minutes
  (trains at the platform are heard steadily too, at most 70 s at Jackson Hts on `184134`).
  On `184134`: right at Grand Av, Jackson Hts, and leaving at 34 St; briefly wrong at 90 St (walking along the car)
  and 82 St (stepping out); missed at 74 St, where the walk off isn't found at all.
- The graph: each stop shaded from its stop to its departure, the doors' opening darker, labeled with the station,
  dwell, and doors' time (`e2e870c`); labels fit the room to the next stop, on two lines, else a short name
  (`Jackson Hts`), else none until zoomed (`dac7bc4`); pinch zooms time only (`e2e870c`);
  a strip across the top of each leg's line and walking (`ff0017b`, `6ad93e1`), from `Fusion::timeline`,
  each leg's line from all its stops.
- Speeds under 10 show a decimal (`6dce4e9`).
- Stairs, and elevators or escalators (one kind: the barometer can't tell them apart), from the barometer and
  the steps (`3c5a22c`, `crates/fusion/src/vertical.rs`), in the status and the strip. Finds the home elevator
  and stairs; unchecked: up and down pairs after leaving 34 St on `184134`, rides up or down at 2 to 3 am on `002914`.
- Past rides show start and end with the date, and the length as h:mm:ss (`56d2a1e`); the end is the last
  sensor sample, since the files' modification times move when recompression or tap edits rewrite them.

App 0.1.14 (on the phone, installed 2026-10-24 from `88596dc`, Rust core 0.1.14; 0.1.13 added the replay's progress bar, 0.1.14 items 3 and 12). From 0.1.12: past rides' map and graph
(item 14 below; 0.1.11 fixed 0.1.10's crash opening a long ride's graph, `851fbaf`), replays 8 times faster
(`ae5a245`) and cached until the Rust changes (`dd63d1f`), and items 3 and 4 below.
The Rust core's version is now the app version that last changed it (`just bump`, `6cb7b89`).

Sessions `20261022-142111` to `20261024-003357` (7) pulled to `data/sessions/` on 2026-10-24, each file's size
checked against the phone. The L ride is likely `20261023-193658` (7:36 pm), the uptown 1 with the tunnel hold
`20261024-003357` (12:33 am).

Open, from the rider's reports on those rides (details in item 7a of the 2026-10-21 section):
Laptop memory (2026-10-24): parallel replays over all sessions (about 1.5 GB each on the longest) crashed WSL.
`just sweep <example>` runs one over every session in turn, each capped at 3 GB,
and Claude Code runs in a `systemd` slice capped at 8 GB (`claude()` in the dotfiles).
Items 72 to 79 are the rider's notes from trying 0.1.30's graph and map on past rides (2026-12-28). All are done, and items 71 to 80 are on the phone since 2026-12-28 (0.1.31), not tried there yet.
