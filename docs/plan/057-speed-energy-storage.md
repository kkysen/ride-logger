# Item 57: Speed, energy, and audio storage

**State:** partly done (`4157626` to `132dcde`), on the phone in 0.1.28 (installed 2026-12-24).

## What the rider asked (2026-12-23)

"massively optimizing the code", "optimize for energy usage somewhat",
and "optimize storage better, especially for the huge audio files".

## Results

| What | Before | After |
|---|---|---|
| Replaying a past ride (Mon Nov 16, 1:53 pm, 45:00) | 15.7 s | 4.8 s, identical results |
| The same ride live | 116.6 s | 28.8 s |
| That ride's audio | 543 MB | 408 MB |

- Live smoothing now stops going back once it stops changing,
  so its speeds differ a little (0.0085 m/s on average); everything else is identical.
  All 35 rides since Nov 1 that replay give identical results (item 58 has the one that doesn't).
  Against smoothing the whole window at the first 1,863 ticks, 3 differed by over 0.05 m/s, all at the window's far edge.
- Nothing grows with the ride: each twentieth of two long rides (2:40 and 3:14 hours) costs no more than the ones before.
  The app's live map, graph, and top speed did (each update copied the whole ride); `PagedList` fixed them.
- Less work for live speed while no screen shows it (for energy).
- Finished rides' audio is packed by undoing the microphones' automatic gain exactly (`mic_gain.rs`, `audio_codec.rs`),
  lossless and hash-checked: 0.80 of FLAC over a fifteenth of the chunks of every session (0.73 for 24-bit stereo).

## What's left

- Battery use wasn't measured; it needs a ride on the phone.
- Rides already stored as FLAC stay so until `ride recompress` runs again (the rider's call).
  The app must be updated first, since older builds can't read packed audio.
- While recording, audio is still written with `zstd -3` (about 1,180 MB an hour) and packed afterwards.
- A smaller lossy copy on the phone still waits on the rider listening (item 42's clips).
- Live smoothing is most of the live cost: up to 34 ms a second of ride on the computer (Thu Oct 22, `20261022-002914`).
