57. Speed, energy, and audio storage (rider, 2026-12-23: "massively optimizing the code", "optimize for energy usage somewhat",
    "optimize storage better, especially for the huge audio files").
    Done (2026-12-23, `4157626` to `132dcde`), on the phone in 0.1.28 (installed 2026-12-24):
    - A past ride's replay (Mon Nov 16, 1:53 pm, 45:00): 15.7 s to 4.8 s, with identical results.
    - The same ride live: 116.6 s to 28.8 s. The live smoothing stops going back once it stops changing,
      so its speeds differ a little from before (0.0085 m/s on average); every other output is identical.
      Past rides give identical results on all 35 rides since Nov 1 that replay (item 58 has the one that does not).
      Checked against smoothing the whole window at each of the first 1,863 ticks, 3 differed by over 0.05 m/s, all at the window's far edge.
    - Nothing grows with the ride: each twentieth of two long rides (2:40 and 3:14) costs no more than the ones before for the same kind of riding.
      The app's live map, graph, and top speed did (each update copied the whole ride); `PagedList` fixed them.
    - Energy: less work for live speed while no screen shows it. Battery not measured: needs a ride on the phone.
    - Audio: finished rides are packed by undoing the microphones' automatic gain exactly (`mic_gain.rs`, `audio_codec.rs`), lossless and hash-checked:
      543 MB to 408 MB for that ride, 0.80 of FLAC over a fifteenth of the chunks of every session (0.73 for 24-bit stereo).
    Left:
    - Rides already stored as FLAC stay so until `ride recompress` runs on them again; the rider's call.
      Needs the app updated first, since older builds can't read packed audio.
    - While recording, audio is still written with `zstd -3` (about 1,180 MB/h) and packed after the ride.
    - A smaller lossy copy on the phone still waits on the rider's listening (item 42's clips).
    - Live smoothing is most of the live cost: up to 34 ms a second of ride on the PC (Thu Oct 22, `20261022-002914`).
