# Item 29: GTFS-RT version 2 feeds

**State:** done (`9ad588a`), not on the phone when written.

Version 1 lacked the 2's reroute past a fire
(Tue Oct 27, 10:04 pm, at 10:48 pm: express from 180 St to Gun Hill Rd).
The rider asked for version 2 (2026-11-08).

Version 2 is at `nyct-v2%2Fgtfs...`, with the same line groups,
from the MTA developer group's post (for daylight saving time ending 2026-11-01; version 1 retires in 2027).
Checked on 2026-11-08: all eight feeds answer with no key, header version 2.0.
Against version 1 on the wire it adds past stops (1629 stop updates against 1111 on the B, D, F, M),
stop sequences, `direction_id`, a vehicle descriptor (only the trip ID plus `_V`, with no car or train number),
`is_assigned` on every trip, and B Division delays as alerts;
some entity IDs end in `_`, and vehicles are mostly `IN_TRANSIT_TO` where version 1 said `STOPPED_AT`.

Fusion reads only trip IDs, routes, stop IDs, and times (`trips::trip_stops`),
so past stops only add times behind the train, and the raw responses are stored unchanged.
Compressed, the numbered lines' feed is 24 KB (version 1: 13 KB), well within the 5 s timeout.
