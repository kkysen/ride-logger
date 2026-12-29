61. "how does 191 St have gnss?" (Wed Dec 23, 5:33 pm, at 5:45:54 pm, on the 1). Looked into (2026-12-24): it doesn't; the phone was guessing.
    The last satellite measurements were at 5:44:31 pm, just past Dyckman St; from 5:44:34 pm none were used in a fix, and at 191 St none were heard.
    The phone kept giving `gps` fixes for 107 s more, until 5:46:20 pm, by dead reckoning:
    their accuracy grew by a steady 5 m a second, ±12 m to ±533 m, and the speed's from ±1.6 to ±27 m/s.
    They still slowed to 0 at 191 St and sped up as the train left, so they follow the phone's motion sensors (inferred; Android doesn't say).
    They stood about 135 m short of the station; Android's own (fused) location was within about 50 m there, at ±19 to 62 m.
    It's the longest such stretch on a moving train in any ride (`coasted.rs`, `satdump.rs`, scratch): the others last 10 to 51 s.
    Why this one lasted so long isn't known; entering the tunnel after 125 St on the same ride, the fixes stopped at once.
    They can be badly wrong: 65 to 71 mph under the East River
    (Sat Nov 7, 5:59 pm, at 6:11 pm; Mon Nov 9, 4:16 pm, at 4:27 pm).
    The app counted any `gps` fix as GNSS, so it showed "GNSS: live", and the status said above ground until 5:46:38 pm.
    The rider (2026-12-24): check for the growing error and the missing satellites; the phone's guess is fine as one part of the fusion,
    with its error accounted for like every sensor's.
    Done (`4138c3d`, in 0.1.29): `satellites.rs` tells such fixes, and they're weighed by their own error but aren't GNSS
    ("dead reckoned" among the sensors shown). That ride goes underground at 5:44:48 pm.
    Seconds the live speed is over a satellite fix by 10 mph, all sessions, all three fixes together: 160 to 156 of 58,775.
