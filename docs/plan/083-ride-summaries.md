# Item 83: A summary of each ride

**State:** done (`da22259`), on the phone (0.1.32), not tried there yet. Item 86 has the lines and changes that come out wrong.

The rider (2026-12-29): "can we also give a summary to each ride based on what I rode in it?", "and use route bullets".

For example "1 → 2 from 103 St to Chambers St", then "Changed at 96 St · 5 stops · 21 min".
It shows under the date in past rides and at the top of a ride's page; the date and time stay its name.
It's worked out in Rust from the stops and lines, not by AI, and what isn't known is left out.

## What was built

`crates/fusion/src/summary.rs` works it out from the stops, the timeline, and the stations the radio named.
The minutes run from boarding to the last station, since the row already has the recording's length.
The past rides list makes missing summaries in the background: one ride at a time, none longer than an hour,
and none started while recording.
That background work hasn't been tried on a phone, and has no test of its own.

About 30 rides were compared with their taps, and 8 are wrong (item 86).
