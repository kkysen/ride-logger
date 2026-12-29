# Item 23: Graph, map, and replay with taps

**State:** done (`4affdf5`, `a27cacf`, `e1d4f91`), not on the phone when written.

From notes on Mon Oct 26, 8:08 pm:

- The graph's time axis shows round 12-hour New York times, as many as fit (`clock_ticks`).
- The live map pins each tap where the rider was (`positions_at`),
  underground once its leg is drawn.
- A replayed ride has a "Taps" button that shows its taps as pins on the map and lines on the graph,
  labeled where there's room.
  The replay's buttons are on their own row with fixed widths, so none moves.
- The tap lists show 12-hour times too.

Item 51 later made times use the ride's own time zone.
