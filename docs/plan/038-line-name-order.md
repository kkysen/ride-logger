# Item 38: Line names in the MTA's order

**State:** done (`87e1b3c`, 2026-11-09).

The app showed "C/B" (Sun Nov 8, 2:40 pm, at 2:54 pm) and should show "B/C".
Names are now sorted with numbers first, ascending, then letters alphabetically,
then the S and the SIR, as at the end of the MTA's `route_sort_order`
(which otherwise groups letters by trunk line: A, C, E, B, D).
