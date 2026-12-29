1. Done (`69b80ca`, `d28d26e`, `44c806a`; scored with `crates/cli/examples/holds.rs`, `ec8afa9`, over the 11 rides
   with taps, `just sweep holds`, results in `data/work/cmp/holds-*.txt`): the live speed underground with nothing
   holding it. The main cause: on the L every stop's settling made a start surge about 1 s after the lurch, taken
   for a departure, which ended the live hold and dwell at once (standing at Bedford Av, 55 mph); surges within
   `DEPART_AFTER_STOP_S` of the lurch are now skipped, as `stop_records` already did. The quiet phone's zero is
   ungated without recent GNSS (it now holds the tunnel hold before 96 St at 0 to 4 mph; the phone is rarely still
   enough in hand to move the scores). Between trains (`transfer_s`) the live speed shows 0 without steps, else at
   most 3 m/s (display only, like the likely stop).
   Live speed under 2 mph through tapped dwells: 1623 of 3570 s (45%) to 2233 (63%); `193658` 95 to 261 of 442,
   `003357` 219 to 336 of 420. Over 6 mph from an "alighted" tap to the next "boarded": 3275 to 2742 of 11540 s;
   the rest is where no walk off was found (item 9). Shown stopped while moving between taps: 1942 to 2258 of
   9683 s, 187 of the rise the 14 St transfer on `003357` (the metric's span holds it) and the rest false stops
   now held longer. Still open: 73 of 107 tapped stops reach over 10 mph some second of their dwell
   (the hold only starts with the likely stop, about 5 s after the lurch, and ends on walking).
