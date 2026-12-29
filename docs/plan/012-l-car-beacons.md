# Item 12: The L's car beacons

**State:** done (`1ff3f9d`).

The beacons heard on the L are the same family as on other lines
(header, UUID, the 100 byte, 1 m power `c5`, and 1 g at rest),
under company ID `0x02fd`, not Apple's.
So they aren't Piper's beacons, and `BleRecorder.kt` no longer calls them that.
