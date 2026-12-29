# Item 82: Short videos out the window, to calibrate the speed underground

**State:** built (`0443549`, `c34345d`), on the phone (0.1.32), not tried there yet. No real camera has run it.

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

## What was built

A camera button above the plot opens a preview in the plot's place, with one button to start and stop a clip.
It films 1080p at 60 frames a second in H.265 at 20 Mbps (about 150 MB a minute, not measured), or what the phone has instead,
with the focus at infinity, stabilization off, and an exposure of 1/500, 1/250, or 1/125 s.
A clip is `clip-<n>.h265` in the ride's folder, a raw stream that plays up to where a crash cut it off.
Each frame's time, exposure, ISO, and rolling shutter are in the `camera` stream; `ride summary` lists the clips.
A failure, low storage (under 2 GB), leaving the screen, or the ride's end stops only the clip.

## What the first clip has to show

- Whether the phone gives 60 frames a second, a fixed exposure, and `REALTIME` timestamps.
- Whether every frame matches its capture record: `ride summary` doesn't say how many don't.
- Whether the preview is upright, and the ISO follows the light.
- Whether the sensors and audio go on without gaps while filming.
- Whether each way of ending a clip saves it.

The clips are labels for calibration only, like the taps, never needed for the live speed.

## Which clips are worth most

A whole leg from one station's stop to the next one's, underground, with the phone held still against the window.
First where the speed is worst: legs whose distance is under half the track's length
(10% of 373 legs with GNSS hidden).
