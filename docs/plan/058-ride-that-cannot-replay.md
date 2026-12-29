# Item 58: A ride that couldn't be replayed

**State:** partly done (`3cc3890`, on the phone in 0.1.28).

Sun Nov 15, 2:08 pm failed with "incomplete deflate stream" (found 2026-12-23).
Its downloaded orbit file (`orbits/BRDC00WRD_S_20263190000_01D_MN.rnx.gz`) is cut short,
and `read_session_orbits` failed the whole replay on it.
The app kept partial downloads if they ended without an error.

**Fixed:** a bad orbit file is reported and left out, so the ride replays,
and each download is now checked to be whole before it replaces the last one.

**Left:** that ride has no usable orbits, so none of its 2,154 raw GNSS epochs solve.
`just orbits` can download the day's complete file.
