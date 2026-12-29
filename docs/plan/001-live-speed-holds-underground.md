# Item 1: The live speed underground when nothing holds it

**State:** partly done.

## The problem

Underground, with no GNSS, the live speed could run far off while the train stood.
On the L, every stop's settling made a surge about 1 s after the lurch.
It was taken for a departure, which ended the live hold and dwell at once,
so the app read 55 mph while standing at Bedford Av.

## What fixed it (`69b80ca`, `d28d26e`, `44c806a`)

- Surges within `DEPART_AFTER_STOP_S` of the lurch are now skipped, as `stop_records` already did.
- The quiet phone's zero is no longer gated when there's no recent GNSS.
  It now holds the tunnel hold before 96 St at 0 to 4 mph.
  (The phone is rarely still enough in a hand for this to move the scores.)
- Between trains (`transfer_s`), the live speed shows 0 without steps,
  and at most 3 m/s with them (on screen only, like the likely stop).

## Results

Scored by `crates/cli/examples/holds.rs` (`ec8afa9`) over the 11 rides with taps
(`just sweep holds`, results in `data/work/cmp/holds-*.txt`):

| Measure | Before | After |
|---|---|---|
| Seconds under 2 mph during tapped dwells, of 3570 | 1623 (45%) | 2233 (63%) |
| The same on `193658`, of 442 | 95 | 261 |
| The same on `003357`, of 420 | 219 | 336 |
| Seconds over 6 mph from an "alighted" tap to the next "boarded", of 11540 | 3275 | 2742 |
| Seconds shown stopped while moving between taps, of 9683 | 1942 | 2258 |

The remaining time over 6 mph is where no walk off was found (item 9).
Of the rise in "stopped while moving", 187 s is the 14 St transfer on `003357`
(the measure's span includes it),
and the rest is false stops now held longer.

## What's left

73 of 107 tapped stops still reach over 10 mph at some second of their dwell,
because the hold starts only with the likely stop, about 5 s after the lurch,
and ends on walking.
