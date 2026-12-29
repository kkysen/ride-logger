# Item 37: Lines from service patterns

**State:** partly done (`77ac818`, 2026-11-09).

## The problem

The note said it was the A, "since it's running local this weekend, not B/C; also B never runs weekends"
(Sun Nov 8, 2:40 pm, at 2:52 pm).
Lines not running then should be ruled out (the B on weekends and late nights),
using the feeds' or the schedule's local and express runs.

## What was done

A station's lines are now those the feeds list at its platform then,
plus its listed lines that run by the schedule (`data/service_hours.csv`, from the static GTFS)
and that the feeds don't list elsewhere instead.
A route the feeds list at the complex is no longer dropped at a station the MTA doesn't list it for.

Replayed with `skip_still`: route A from 110 St on, at every station
(before, only between stations, with "B/C" at them);
the lines there are "A/C/D", as the feeds listed a D too.
Over all 62 sessions, statuses with a route went from 619 to 649.
The line changes checked are part-time lines ruled out
(no 3 in Brooklyn or B and C late at night, no W and Z on weekends) or the late-night 2 local on the 1.

## What's left

Without feeds, the schedule only rules lines out;
it doesn't add a line running local off its pattern (as the A did here).
