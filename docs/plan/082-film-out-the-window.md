82. Short videos out the window, to calibrate the speed underground (rider, 2026-12-29):
    "would it be helpful if I also sometimes took videos out the window? [...]
    I can't do it consistently since video takes up a ton of storage, uses a ton of battery,
    and I can't use my phone for other stuff during it.
    but I can take some videos for calibration".
    - Not set up now: the app records no video, and has no way to import one.
      Item 9 has video only as a later idea (visual odometry).
    - What it would give: ground truth underground between stations,
      where now there is only the track length between stops, and the taps.
      The times that evenly spaced things pass (tunnel columns, lights, ties) give the speed's shape,
      and its scale once the spacing is known;
      the spacing can be measured on a leg whose track length is known.
      Station signs, platform ends, and signals give exact places and times.
      It also gives the exact moments of stopping and starting, better than a tap.
    - Filmed in this app, not the camera app (rider, 2026-12-29: "why is it the camera app? we can't take videos in our own app?"):
      the frames are then on the sensors' clock, the exposure and focus can be set, and the ride's own audio goes on at full quality.
      The clip has no sound of its own.
    - Not tested: whether columns or lights can be made out in a dark tunnel through a reflecting window, with motion blur.
      The first clip filmed here tells; film one before building anything to read them.
    - To build: a button that records a clip while the ride keeps recording,
      with each frame's time on the same clock as the sensors
      (Camera2's sensor timestamps; check the phone's timestamp source is `REALTIME`, the elapsed-realtime clock).
      Fixed short exposure, fixed focus, and optical and electronic stabilization off, if the phone allows them.
      Kept in the ride's session, so it is copied off with it.
      Show the clip's size, and let the rider stop it at any time.
      Recording a clip must never stop the sensors or audio from recording.
    - The clips are labels for calibration only, like the taps: never needed for the live speed.
    - Which clips are worth most: a whole leg from one station's stop to the next one's stop, underground,
      phone held still against the window.
      First where the speed is worst: legs whose distance is under half of the track's length
      (10% of 373 legs with GNSS hidden).
      A small preview to aim by, and the camera's permission asked for the first time it's used, not before.
      If the camera fails, only the clip stops.
