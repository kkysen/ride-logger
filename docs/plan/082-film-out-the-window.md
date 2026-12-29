# Item 82: Short videos out the window, to calibrate the speed underground

**State:** being built (2026-12-29).

## What the rider asked (2026-12-29)

"would it be helpful if I also sometimes took videos out the window? [...]
I can't do it consistently since video takes up a ton of storage, uses a ton of battery,
and I can't use my phone for other stuff during it.
but I can take some videos for calibration".

And: "why is it the camera app? we can't take videos in our own app?"

## Why it would help

It gives ground truth underground between stations, where now there's only the track length and the taps.
The times that evenly spaced things pass (tunnel columns, lights, ties) give the speed's shape,
and its scale once the spacing is known, which can be measured on a leg of known length.
Station signs, platform ends, and signals give exact places and times,
and the exact moments of stopping and starting, better than a tap.

The app records no video now and has no way to import one; item 9's list had video only as a later idea.
It should be filmed in this app, not the camera app, so the frames are on the sensors' clock,
exposure and focus can be set, and the ride's audio goes on at full quality. The clip has no sound of its own.

## Not tested

Whether columns or lights can be made out in a dark tunnel through a reflecting window, with motion blur.
The first clip filmed here tells; film one before building anything to read them.

## To build

- A button that records a clip while the ride keeps recording, with each frame's time on the sensors' clock
  (Camera2's sensor timestamps; check the phone's timestamp source is `REALTIME`).
- Fixed short exposure, fixed focus, and optical and electronic stabilization off, if the phone allows.
- The clip kept in the ride's session, so it's copied off with it.
- Its size shown, and the rider able to stop it at any time.
- A small preview to aim by, and the camera's permission asked the first time it's used.
- Recording a clip must never stop the sensors or audio; if the camera fails, only the clip stops.

The clips are labels for calibration only, like the taps, never needed for the live speed.

## Which clips are worth most

A whole leg from one station's stop to the next one's, underground, with the phone held still against the window.
First where the speed is worst: legs whose distance is under half the track's length
(10% of 373 legs with GNSS hidden).
