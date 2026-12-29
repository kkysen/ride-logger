# Item 81: Speed jumps where one estimate takes over from another

**State:** partly done (`af323b1`, not on the phone). Being looked into (2026-12-29).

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

## What's left

The rest, about 112 jumps over 2.5 m/s in a second on 88 rides.
