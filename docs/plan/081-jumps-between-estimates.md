81. The speed jumps where one estimate takes over from another without GNSS: 4 large ones on the 88 rides.
    31.5 to 1.7 m/s (Mon Oct 26, 11:10 am), 24.6 to 38.2 (Thu Dec 24, 1:37 pm, on Amtrak), 11.8 to 3.9 (Fri Oct 23, 1:12 am),
    and 12.5 to 19.0 as GNSS ends (Sun Dec 20, 3:07 am). Likely where `overlay_strapped` starts or stops being used, not checked.
    - The first was the other estimate drifting to 110 mph on foot. Fixed (`b039e92`, not on the phone).
      Amtrak's only comes without the map's railroads (item 65).
    - The rest, about 112 jumps over 2.5 m/s in a second on 88 rides, are being looked into (2026-12-29).
