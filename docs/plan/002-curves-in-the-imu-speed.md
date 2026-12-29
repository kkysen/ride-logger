# Item 2: Curves in the IMU's speed

**State:** done (`e76cc1b`).

## The problem

On curves underground, the centripetal acceleration leaked into the travel axis,
and the live speed climbed to the 55 mph cap without the train speeding up.

## The fix

While the phone is turning more slowly than 0.1 rad/s,
the yaw rate times the speed, sideways to the travel axis,
is taken out of the IMU's horizontal acceleration.
Faster turning is the rider turning the phone,
and applying it then ran a stop in a GNSS cut on `011209` to 35 mph.

## Results

Scored with the untracked scratch `crates/cli/examples/curves.rs`
(`just sweep curves`, results in `data/work/cmp/curves-*.txt`).

| Measure | Before | After |
|---|---|---|
| Seconds at 50 mph or more with no fix within 10 s | 1459 | 1083 |
| The same on `003357` | 58 | 38 |
| Its Jefferson St stretch | 45 s | 13 s |
| The same on `193658` | 63 | 48 |
| Pooled error in simulated 30 s GNSS cuts (RMS) | 5.9 mph | 5.9 mph |

Three rides got worse in those cuts:
`160303` from 3.6 to 7.4 mph, `155919` from 5.7 to 7.5, and `193658` from 4.0 to 4.6.

## What didn't work

- Holding the spread's axis while turning, alone or with this, made both scores worse.
- Applying the correction at any turn rate took the error on `011209` from 5.5 to 13.5 mph.
- Naming each stop's station by the lines its train turned out to be on (`leg_station`)
  changed no stop's station on `193658` or six other subway rides
  (14 St-Union Sq already reads the L),
  so it wasn't committed. The patch is in `data/work/cmp/leg-station.patch`.
