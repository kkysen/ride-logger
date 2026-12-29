# Item 36: Wrong car number and car model

**State:** unclear.
The car number is fixed (not on the phone when written).
The text records no fix for the wrong car model.

## The car number

"car number" was wrong (Tue Nov 3, 6:01 pm, at 6:14 pm);
the rider's tags were right: 5546 on the W (6:04 pm) and 5048 on the Q (6:19 pm).

The app showed the car beacon's ID as "car" (`Status::car`, `MainActivity.kt`), not the car's number:
at 6:14 pm it was `9a72` (39538), and it went between that and `9776` over the ride.
The app now calls it a beacon.

The tags can't tie beacons to cars yet (2026-12-26):
of about 60 cars tagged with a number, none was ridden on two rides, so no pair can be checked,
and an ID has no pattern the numbers follow.

## The car's model

"R142 2 train, not R62" (Mon Nov 16, 2:57 pm, at 3:34:39 pm):
the app said R62 on a 2 that was an R142 (car 6638).
