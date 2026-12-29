# Item 4: The cars and chimes shown

**State:** done (`fe726f0`, `b7011be`, `fbf5648`).

## The problem

The status showed car types that didn't fit the train:

- R62 on the L: the 1's chime was kept for 15 minutes, and the L's fleet wasn't listed in `car_models`,
  so the chime's family was shown as if it were a car model.
  This happened despite a steady car beacon, which R62s don't have.
- New technology train cars on the 1 at 96 St.
- A passing 2's chime taken for the rider's, at 14 St.

## The fix

- Chimes count only since boarding, and none between trains.
- The L's R143s and R160s were added.
- A chime that the line's fleet doesn't make is dropped.
- When only the family is known, the app says `R62-family chime`.

## Result

On `193658` and `003357`, the app shows new technology train cars on the L,
nothing at the 14 St transfer, and R62A cars at 96 St.
