78. Done, on the phone: a ride's page (`26cef5f`, `97d0bef`):
    its date and times at the top; top speed, average, distance, and stops at the bottom, which open all the stats; touching one goes to its time.
    Peaks count only where the speed is sure to 1 m/s, and say when a less sure one was higher. Nearly every subway ride's best start is then 2.4 to 2.8 mph/s.
    Left out: time underground, how late the train was, and stats for the ride being recorded.
    - "once I open the graph/map, I can't see what date it was on anymore and start and end time": show them.
    - "not sure why the speed and accel at the end of the ride is so important as to display it at the bottom, esp. vs many other more important stats":
      show the stats there instead, and a point's speed and acceleration only once it's selected.
    - "graph and map don't seem to highlight useful summary stats, like max speed, avg speed, avg speed while moving, time spend still, stops, etc.
      anything else you can think of too. initial full accel, max sustained braking".
    - Claude's ideas for more, not the rider's: distance, total time, and time underground;
      each leg's top speed, average speed, and time, and the fastest leg;
      average and longest dwell, split as in item 76; time from 0 to 30 mph; how late the train was and the time it gained or lost, with a live feed;
      and a tap on a stat going to that moment.
    - Computed in Rust, once for live and past rides. Peaks only from speeds good enough to trust: say so where they aren't, as underground.
