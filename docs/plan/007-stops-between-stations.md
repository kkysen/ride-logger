7. Done (`d56a86b`): stops found between stations. A stop with no closing heard and the same registered cell
   as the stop before (the rider aboard) is `StopRecord::between_stations`: zero speed kept, no dwell, the live
   dwell not started there, labeled "between stations" on the graph. Against the "train stopped" taps
   (an "at station" tap is within 60 s before 15 found stops, none of them labeled):
   the same cell and no closing, 0 of 87 tapped stops and
   9 of 47 untapped (5 labeled); the same cell alone, 1 and 13; a station named by the cell, 79 of 87 and 39
   of 47, no cue; the same site (ID / 256), 73 of 87 tapped, shared by neighboring stations; the time since the
   stop before overlaps. Untapped stops include real ones the rider didn't tap, so the 47 aren't all false.
   Next: the time since the departure (Lorimer's was 20 s after it), once more taps check it.
