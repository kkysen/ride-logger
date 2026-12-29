71. Done, on the phone (`dd4862e`, `eac098d`): check that listing fewer stops on the NYC rides isn't a regression
    (rider, 2026-12-28: "make sure this isn't a regression, but not rn").
    Since `5dae609`, no stop is listed while GNSS has the train moving fast: 836 stops instead of 895 on 75 NYC rides,
    and 487 of the 518 tapped ones found instead of 488 (item 65).
    The taps don't settle it: not every stop is tapped, so a real one could be among those gone and not show in that count.
    - On 2026-12-28 we reviewed the NYC rides whose stops changed (21 of 75 rides, 62 old stops and 3 new ones unmatched within 15 s).
      The raw review is in `data/work/ui-20261228/stops/`.
      One real stop at Gun Hill Rd was lost
      (a GNSS stand 26 m away, then walking, 374 s after the last detected departure, past the 300 s search),
      the Junction Blvd arrival is 22 s late (door audio is 3 s after the old arrival),
      and an extra Broadway stop 221 m away looks false.
      The train or bus was moving at the other 60 times, though four nearby bus dwells are still uncertain.
    - All three are fixed. Doors heard at speed, and the phone lying still on smooth track, were taken for the train standing;
      now neither counts while GNSS is sure the train moves. A stop missed after a leg over 5 min is found if GNSS had the rider riding.
    - 488 of the 518 tapped stops are found, as before `5dae609`, with 821 listed. The four bus dwells weren't settled.
    - Tools: `data/work/rail/final.sh` and `tapcheck.py`, with the outputs from before in `data/work/rail/shown/*-old.txt`: keep those.
      The `*-final.txt` there are from the variant that was dropped (835 stops), so run it again first.
