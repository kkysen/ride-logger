52. Live speed wrong, from notes on the rides pulled 2026-12-10 (the jumps are item 18's and 43's):
    - Jumps to 53 to 55 mph at a departure: "immediately after starting on the E after a long stop, it said < 55 mph. that's impossible"
      (Mon Nov 16, 1:53 pm, at 1:56:44 pm);
      "jumped to 53 mph immediately after the train started moving. again, I had waited in the station for a few minutes before the train arrived,
      just like the other time" (Mon Nov 16, 2:57 pm, at 3:01:52 pm);
      "going maybe 10 mph but it says 53 mph" (Sun Nov 15, 2:08 pm, at 2:17:51 pm, on the 1 through 79 St downtown on the express track).
      The first two follow a long wait (a few minutes) in the station: check what the estimator holds across the wait
      (the bias, the hold) and why the start reads the bound.
      Done (2026-12-26, `273968a`, `19c1a35`), not on the phone: the IMU's speed ran off over the wait; now the rider was on foot.
      Replayed live with GNSS hidden: 18 to 24 mph on the E, 20 to 32 mph on the way to DeKalb Av (smoothed 17 to 31),
      and 4 to 11 mph on the 1 (smoothed 0 to 4).
    - Too slow against the train's own speedometer: "16-20 mph per gnss but train speedometer says 24-25 mph very consistent"
      (Fri Nov 27, 8:59 pm, at 9:09:27 pm, on the B). Check the fixes' speeds and the fused speed there.
    - Labels of true speed on the same B ride: "at 49 mph between stations, very steady" (at 9:02:22 pm)
      and "entered station at 40 mph" (at 9:02:38 pm); compare with the app's speed.
      Compared (2026-12-26, replayed, GNSS hidden): smoothed 41 to 44 mph where the rider read 49, and 19 to 22 where they read 24 to 25,
      so the speedometer reads about 14% more both times. The leg to W 4 St comes out at its track's length, and GNSS read 16 to 20,
      so likely it's the speedometer that's high, not the app that's low. Check on another train.
      The live speed there still drifts: 52 to 30 mph over 50 s of steady running.
