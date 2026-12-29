# Item 81: Speed jumps where one estimate takes over from another

**State:** partly done (`af323b1`, `2a87d10`; on the phone in 0.1.32). 73 jumps are left on 88 rides, from 112.

## The problem

Without GNSS, the speed jumps where one estimate takes over from another: 4 large ones on the 88 rides.

| Jump (m/s) | Ride |
|---|---|
| 31.5 to 1.7 | Mon Oct 26, 11:10 am |
| 24.6 to 38.2 | Thu Dec 24, 1:37 pm (Amtrak) |
| 11.8 to 3.9 | Fri Oct 23, 1:12 am |
| 12.5 to 19.0, as GNSS ends | Sun Dec 20, 3:07 am |

It's likely where `overlay_strapped` starts or stops being used, not checked.

## What's been done

The first was the other estimate drifting to 110 mph on foot; `af323b1` fixes it.
Amtrak's only happens without the map's railroads (item 65).

The largest cause was a switch between the two estimates (43 of 111 jumps).
Any GPS fix counted as GPS nearby, even one with no speed or one 3 m/s unsure,
so the speed switched for a second to an estimate that had drifted.
Now a GPS speed counts by how sure it is, and the difference fades over 3 s (`2a87d10`).
A single limit on how sure it must be didn't help: it only moved the switches (111 to 127 jumps).

## What's left

| Cause | Before | Still there |
|---|---|---|
| A switch between the two estimates | 43 | 8 |
| The estimate that follows GPS, near GPS | 53 | 42 |
| Within the inertial speed | 7 | 7 |
| `hold_to_track` | 5 | 5 |
| Within the estimate that follows GPS, away from it | 2 | 2 |
| `bound_gaps` | 1 | 0 |

The fix also added 7 smaller or shifted ones, so these don't add up to 73.
Of those near GPS, 13 are real hard braking on Sat Nov 28, 11:50 pm.
Most of the rest are GPS speeds that contradict each other from one second to the next.

- Look first at Thu Oct 29, 11:37 am, where one jump grew from 0.3 to 4.3 m/s to 0.3 to 8.8 m/s (at 1605814 s since boot):
  `bound_gaps` scales the speed to almost 0 right up to a fix, and the inertial speed after it is high.
- On Amtrak, Thu Dec 24, 1:42 pm went from 4 to 6: the inertial speed is 24 m/s off there.

Scripts and results are in `data/work/ui-20261229/jumps/`.
