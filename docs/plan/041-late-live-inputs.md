# Item 41: Live inputs arriving late

**State:** waiting on the rider to choose a fix for the car beacons. The fused fixes are fixed.

## The problem

Both of Sun Nov 8's rides reported "inputs arrived over 1500 ms late" from the start:
356 times in the first 21:45 of Sun Nov 8, 9:29 pm, and 344 on Sat Nov 7, 5:59 pm.

## What's late (found 2026-11-09, scratch `lateness` example)

Two streams, a few at a time. No sensor or audio stalls.

- **Fused fixes:** their own time is when Android computed them, sometimes cached (up to 30 s old),
  120 to 186 a ride over 1.5 s. In effect a false alarm, since they only name stations.
  Fixed in `c3f38c5`: live and replay feed them at their recorded time, like Wi-Fi scans and cells.
- **Subway car beacons:** really late, from Bluetooth's 2 s report delay (`BleRecorder.kt`) plus scanning,
  a median 1.7 s and up to 5.5 s behind (409 of 766 over 1.5 s on Sun Nov 8, 9:29 pm).
  They reach the speed (`on_car_accel`), so live applies them out of order and differs from a replay there.

## The choice for the car beacons

Either set `SETTLE_NS` to 6 s (every settled output 4.5 s later live,
and `estimate` steps 4 times the pending inputs every 500 ms, so measure that first),
or use a shorter report delay (more wakeups; it helps only if batching, not the scan's duty cycle, is most of the delay).
