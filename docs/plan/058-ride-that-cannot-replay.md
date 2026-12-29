58. A ride that can't be replayed (found 2026-12-23): Sun Nov 15, 2:08 pm fails with "incomplete deflate stream".
    Its downloaded orbit file (`orbits/BRDC00WRD_S_20263190000_01D_MN.rnx.gz`) is cut short, and `read_session_orbits` fails the whole replay on it.
    Done (`3cc3890`, on the phone in 0.1.28): a bad orbit file is reported and left out, and that ride replays.
    The app did keep partial downloads if they ended without an error; now each is checked to be whole before it replaces the last one.
    Left: that ride has no usable orbits, so none of its 2,154 raw GNSS epochs solve; `just orbits` can download the day's complete file.
