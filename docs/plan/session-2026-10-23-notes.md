# Session of 2026-10-23 to 24: notes that belong to no item

This file holds what was written beside the numbered items of this session:
the app versions of the time, the rides pulled, and a limit on laptop memory.

## Laptop memory: never run replays over all sessions in parallel

**What happened (2026-10-24).**
Replays of every session were run in parallel,
and they crashed WSL.
On the longest sessions, each replay needs about 1.5 GB.

**What to do instead.**

- Run an example over every session with `just sweep <example>`.
  It runs one session at a time,
  and caps each one at 3 GB.
- Claude Code itself runs in a `systemd` slice capped at 8 GB
  (the `claude()` function in the dotfiles).

Item 14 later made replays smaller and faster,
and added `just score`, which runs 4 sessions at once, capped at 1200M each.

## App versions

### 0.1.9

It was installed on the phone on 2026-10-24 from `120d5ae`.
It held what the rider reported live on the 2026-10-23 rides, built the same night.

- Walking now ends the live hold at a likely stop (`5a8177c`).
  Underground, the app had read 0 mph while the rider walked after getting off.
- The "< v + sigma" bound is capped at the subway's 55 mph (`266c174`).
- `transfer m:ss` now shows from walking off a train until the rider is on another,
  instead of the stop's time (`4b3efcb`).
  It ends on a departure with no steps around it,
  or when a car has been heard as the rider's for 3 minutes.
  Trains at the platform are heard steadily too, for at most 70 s at Jackson Hts on `184134`.
- On `184134`, `transfer` was right at Grand Av, at Jackson Hts, and leaving at 34 St.
  It was briefly wrong at 90 St (walking along the car) and at 82 St (stepping out),
  and it was missed at 74 St, where the walk off isn't found at all.
- The graph shades each stop from the stop to the departure,
  darker while the doors open,
  and labels it with the station, the dwell, and the doors' time (`e2e870c`).
- Labels fit the room to the next stop, on two lines,
  else use a short name (`Jackson Hts`),
  else show nothing until zoomed in (`dac7bc4`).
- Pinching zooms time only (`e2e870c`).
- A strip across the top shows each leg's line, and walking (`ff0017b`, `6ad93e1`).
  It comes from `Fusion::timeline`, and each leg's line comes from all its stops.
- Speeds under 10 show one decimal (`6dce4e9`).
- Stairs, and elevators or escalators, are found from the barometer and the steps
  (`3c5a22c`, `crates/fusion/src/vertical.rs`),
  and shown in the status and the strip.
  Elevators and escalators are one kind, since the barometer can't tell them apart.
  It finds the home elevator and stairs.
  Up and down pairs after leaving 34 St on `184134`,
  and rides up or down at 2 to 3 am on `002914`, weren't checked.
- Past rides show their start and end with the date,
  and their length as h:mm:ss (`56d2a1e`).
  The end is the last sensor sample,
  because recompression and tap edits rewrite files and move their modification times.

### 0.1.10 to 0.1.14

0.1.14 was installed on 2026-10-24 from `88596dc`, with Rust core 0.1.14.

- From 0.1.12, past rides have a map and graph (item 14).
  0.1.11 fixed 0.1.10's crash on opening a long ride's graph (`851fbaf`).
- Replays became 8 times faster (`ae5a245`),
  and are cached until the Rust code changes (`dd63d1f`).
- 0.1.13 added the replay's progress bar.
- 0.1.14 added what items 3 and 12 did,
  and 0.1.12 what items 3 and 4 did.
- The Rust core's version is now the app version that last changed it (`just bump`, `6cb7b89`).

## Rides pulled on 2026-10-24

Seven sessions, `20261022-142111` to `20261024-003357`, were copied to `data/sessions/`,
and each file's size was checked against the phone.

- The L ride is likely `20261023-193658` (7:36 pm).
- The uptown 1 with the hold in a tunnel is `20261024-003357` (12:33 am).

The rider's reports on those rides became items 1 to 14.
The first notes on them are in [2026-10-21 item 7a](session-2026-10-21.md).

## The rider's notes from 0.1.30 (items 72 to 79)

Items 72 to 79 are the rider's notes from trying 0.1.30's graph and map on past rides (2026-12-28).
All of them are done.
Items 71 to 80 have been on the phone since 2026-12-28 (0.1.31),
and haven't been tried there yet.
