# Item 72: The path underground

**State:** done, on the phone (0.1.31), not tried there yet.

The rider: "once underground, the map shows the path going wild, not following the track".

The path itself was wrong on most rides:
over 60 m from any track for 5058 of 70977 s in the subway without GNSS, with 974 jumps.
It followed the track only between two stops with known stations, and was dead reckoned elsewhere.

**Fix** (`crates/fusion/src/path.rs`): every stretch without GNSS goes along the track between the places known around it,
over two lines if a change of trains was missed,
or in a straight line where no track joins them.
Now 256 s are off the track, with 78 jumps over 40 m/s.
The filter had also rejected good fixes when its direction was off: 126 accurate ones over 50 m from the path, now 6.

It still depends on the stations being right: a stop left out in turn is a median 12 to 531 m off on four rides, as before.

Tools: `data/work/i72/run.sh <name>`, then `score.py <name>` and `fixes.py <name>`.
