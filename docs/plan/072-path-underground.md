72. Done, on the phone: the path underground: "once underground, the map shows the path going wild, not following the track".
    - The path itself was wrong, on most rides: over 60 m from any track for 5058 of 70977 s in the subway without GNSS, with 974 jumps.
      It followed the track only between two stops whose stations were known, and was dead reckoned everywhere else.
    - Now every stretch without GNSS goes along the track between the places known around it (`crates/fusion/src/path.rs`),
      over two lines if a change of trains was missed, or in a straight line where no track joins them: 256 s off the track, and 78 jumps over 40 m/s.
    - The filter also rejected good fixes when its direction was off: 126 accurate ones over 50 m from the path, and now 6.
    - The path still depends on the stations being right. A stop left out in turn is a median 12 to 531 m off on four rides, the same as before.
    - Tools: `data/work/i72/run.sh <name>`, then `score.py <name>` and `fixes.py <name>`.
