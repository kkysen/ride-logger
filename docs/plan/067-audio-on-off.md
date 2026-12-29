# Item 67: Turning audio on and off during a recording

**State:** waiting on the rider to check it on the phone.

The rider asked (Thu Dec 24, 1:42 pm): "we should be able to turn audio on and off in the middle of a recording".
They had to stop and start again to change it, so the Amtrak trip is two rides, with no audio in the second.

**Built** (`e40a6ad`, and `99b2c1a` for the doors): a button at the top of the recording screen,
and the switch in settings.
Time without audio is a gap in the ride's one audio stream.
It can only be turned on with the app open, which the rider expects.
On the phone since 2026-12-28 (0.1.30).

**To check there:** off and on again mid-ride; on for the first time mid-ride;
and Android's microphone indicator going out.
