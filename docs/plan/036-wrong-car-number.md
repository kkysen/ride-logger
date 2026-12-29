36. Wrong car number shown (Tue Nov 3, 6:01 pm, at 6:14 pm): the app's car number was wrong;
    the rider's tags are right: 5546 on the W (6:04 pm) and 5048 on the Q (6:19 pm).
    Why (checked 2026-11-08): the app shows the car beacon's ID as "car" (`Status::car`, `MainActivity.kt`),
    not the car's number: at 6:14 pm it was `9a72` (39538), and it went between that and `9776` over the ride.
    The tags can't tie beacons to cars yet (2026-12-26): of about 60 cars tagged with a number, none was ridden on two rides,
    so no pair can be checked, and an ID has no pattern the numbers follow.
    Fixed, not on the phone: the app calls it a beacon, not a car.
    Also the car's model: "R142 2 train, not R62" (Mon Nov 16, 2:57 pm, at 3:34:39 pm): the app said R62 on a 2 that was an R142 (car 6638).
