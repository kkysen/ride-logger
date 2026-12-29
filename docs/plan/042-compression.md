42. Better compression (rider, 2026-11-09), all bit-exact lossless, benchmarked on real rides first:
    - Audio is 95% of a ride (Sun Nov 8, 2:40 pm: 312 of 328 MB). First stop storing copied and silent channels (item 25),
      then compare FLAC at its highest settings, WavPack (`-hhx6`), MPEG-4 ALS and OptimFROG on the 2-microphone audio;
      stereo decorrelation should help most, since the microphones hear the same train.
    - Sensor streams are still protobuf plus `zstd` (accel 1.58M samples in 8.7 MB, 5.5 bytes a sample):
      the columnar encoding planned above (XOR or byte-shuffle values, delta-of-delta timestamps) was never built.
      Try it, and `zstd --long` with a trained dictionary, and `xz`, on accel, gyro, mag and `radio` and `transit`.
    - The feeds (`transit`) repeat almost everything poll to poll: store each poll as a diff to the previous one.
    - Measure the phone's CPU and battery for each, since recompression runs there.
    Non-audio measured (2026-11-09, scratch `crates/session/examples/compbench.rs`, log `data/work/compbench.log`)
    on Sun Nov 8, 2:40 pm, Sun Nov 8, 9:29 pm and Sat Nov 7, 5:59 pm;
    every candidate decoded back to the stored chunks byte for byte. Speeds are on the PC, single thread.
    - The planned XOR and byte-shuffle values lose: worse than today (0.75x to 0.84x on accel).
      Values sit on a calibration-shifted grid (about 10k distinct values per axis a ride, but almost none exactly `k` times the step),
      so splitting bytes breaks what ties the low bytes to the high ones, and XOR of nearby floats isn't small.
      Plain per-axis integer differences of the bits help (1.9x), but the winner is a value table:
      per axis, the ride's sorted distinct values once (a few KB), then each sample as the difference of its rank in that table,
      zigzag varint; timestamps delta of delta, zigzag varint (5% under plain deltas). Lossless by construction, no resolution guess.
    - Rank table plus `zstd -19`: accel 9.6 to 4.5 MB/h (2.1x), gyro 8.9 to 3.6 (2.3x to 2.6x), mag 2.6 to 0.78 (3.3x),
      pressure 1.4x, light 1.5x; encodes at 25 to 45 MB/s, 6 times faster than today's `zstd -19` on protobuf, decodes at ~850 MB/s.
      `xz -6e` on top saves 4% to 7% more but decodes 4 times slower; `zstd -22` and `--long` change nothing (under 1%).
    - `transit`: one `zstd` frame over the whole stream already uses earlier polls (37 to 52 MB to ~0.8 MB, about 1 MB/h).
      Each poll as a `zstd` patch to the previous one from its URL is 10% to 13% worse,
      and polls compressed alone with a dictionary trained on another ride are 5 to 6 times worse. Keep it; `xz -6e` saves 13% to 16% (0.13 MB/h).
    - `radio`, `gnss`, `location`: `zstd -22 --long` under 1%, `xz -6e` 6% to 9%; not worth a format change without a columnar layout per record type.
    - Recommendation: in post-ride recompression, write accel, gyro, mag, pressure and light as the rank table encoding plus `zstd -19`
      (one table per stream per ride, so only post-ride; the live chunks stay as they are), verified as now before deleting the chunks.
      Saves about 12.5 MB/h (sensors 21.5 to 9 MB/h; all non-audio 25.5 to 13 MB/h), small next to audio (~330 MB/h).
      Not yet tried: predicting the rank from the two samples before; timing on the phone itself.
    Sensor columns done (2026-11-09, `a31cb6a`): post-ride recompression writes every sensor stream as the rank table plus `zstd -19`
    (`crates/session/src/sensor_columns.rs`, a skippable frame tagged `ride.sensor-columns.v1` then the columns),
    replaced only once it decodes to the original chunks byte for byte; readers decode it transparently, live chunks and old files read as before.
    A stream protobuf wouldn't re-encode identically, or with mixed sample shapes, stays plain `zstd` (none seen yet; `proximity` stays plain as it's not smaller).
    On copies of Sun Nov 8, 2:40 pm and 9:29 pm (`data/work/columns-check/`): accel 8.74 to 4.11 MB and 6.03 to 2.88, gyro 8.17 to 3.50 and 5.63 to 2.13,
    mag 2.40 to 0.73 and 1.64 to 0.49, pressure 0.18 to 0.13, light 0.08 to 0.05, as benchmarked;
    `ride summary`, `ride csv` of each stream, and whole and live replays are identical to the originals'.
    On the phone in 0.1.25 (installed 2026-11-09, 9:24 am, from `f63ff3f`). Left: phone timing; already-recompressed rides get it only by running `ride recompress` again.
    Audio codecs measured (2026-11-15) on the rides of Nov 9 and Nov 14 (item 25's checks; scratch `audiobench.rs` exports, `data/work/audio-bench/bench.sh`,
    log `data/work/audio-bench/logs/bench.tsv`): 10 min from each of Mon Nov 9, 12:50 pm and 4:16 pm and Sat Nov 14, 7:01 pm,
    2 min of 4:16 pm for the slow settings, and the whole of Mon Nov 9, 8:34 pm.
    Every decode hashed (SHA-256 of the f32 samples) against the stored samples: all bit for bit, no mismatch.
    CPU time, single thread, on the PC; FLAC 1.4.3, WavPack 5.7.0, MPEG-4 ALS reference RM23 (built without its binary-only adaptive LPC).
    - Lossless (MB/h; Mon Nov 9, 4:16 pm 2 min / 12:50 pm 10 min / Sat 10 min / 8:34 pm whole):
      today's live float `zstd -3` 1,199 / 1,181 / 1,171 / 1,196 (encode about 200x realtime); `zstd -19` on the floats 1,129 (8x).
      FLAC `-8` 752 / 725 / 684 / 664 (encode 200x to 330x, decode 500x to 800x); `-5` 1% bigger and faster;
      `-8 -e -p` 0.1% smaller at 7x; `--lax -l 32 -e` 0.1% at 3x.
      WavPack `-hh` 750 / 726 / 683 / 667 (100x to 190x, decodes 100x to 190x); `-hhx3` 0.1% to 0.6% smaller than `-hh` (14x to 21x); `-hhx6` 0.05% more on the 2 min (2x);
      float mode the same as integer. ALS default 751; `-7` 750 (0.4x, decodes 5x); `-7 -z3` (RLS-LMS) 742, the best, 1.3% under FLAC `-8` (6x, decodes 7x).
      OptimFROG not measured: its site serves an expired self-signed certificate, and it's closed source, so it wasn't downloaded or run.
    - Every codec is within about 1% of every other: what's left is noise at 15 to 17 bits a sample (665 to 750 MB/h for two microphones), which no predictor removes.
      Stereo decorrelation does nothing on two real microphones (FLAC without mid-side 0.01% bigger, WavPack `-j0` the same),
      but 6% on Sat Nov 14's copied channel (FLAC 684 against 731 without mid-side).
      Today's in-app FLAC (`flacenc` defaults, per chunk) is 682 MB/h on Mon Nov 9, 8:34 pm against 664 for `flac -8` on the whole ride: 2.6% to gain.
    - Lossless recommendation (the archive copy, OneDrive): FLAC, kept as today's per-chunk FLAC inside the protobuf chunks,
      with `flacenc` tuned toward `flac -8` (4096-frame blocks, LPC order up to 12, mid-side tried) and the 512 MiB limit fixed by streaming (item 50).
      That's 1,180 to about 665 to 750 MB/h on long rides (37% to 44% smaller). ALS saves 1.3% more at 30 to 50 times the CPU, with only the reference code
      (ISO reference software license, no maintained library; FFmpeg decodes only a subset); WavPack (BSD-3-Clause, C, via the NDK) saves 0.2% to 0.5% for 10x the CPU.
      FLAC is already on the phone in Rust (`flacenc` encodes, `claxon` decodes, Apache-2.0/MIT), or libFLAC (BSD-3-Clause) via the NDK.
      Not measured: phone CPU and battery.
    - Lossy side measurement (not storage of the archive; for the phone's own copy after the lossless one is verified on OneDrive),
      Opus (`libopus` via FFmpeg, `-application audio`, uncoupled: mapping family 255, checked as 2 streams, 0 coupled),
      on the whole of Mon Nov 9, 8:34 pm and 4:16 pm and Sat Nov 14, 7:01 pm (`data/work/audio-bench/lossy.sh`, `logs/lossy.tsv`):
      per microphone 12 kbps 11 MB/h, 16 kbps 12 to 13, 24 kbps 19 to 20, 32 kbps 25 to 27, 48 kbps 39 to 40, 64 kbps 52 to 53;
      AAC-LC (FFmpeg's encoder) 64 kbps a microphone 59 MB/h. Opus encodes 50x to 75x realtime, decodes 115x to 165x; full band (to 20 kHz) at every rate.
    - Scored by what the app takes from audio, which is only the door detector (`crates/fusion/src/doors.rs`: door cycles for the stops' doors,
      and the confirmed chime's pitch family for the car type). A session rebuilt from the lossless samples replays identically (the control);
      with decoded lossy samples (`audiobench rebuild`, `crates/fusion/examples/audiocmp.rs`, `data/work/audio-bench/logs/doorscore.log`),
      cycles matched within 1 s on the three rides: Opus 16 kbps 26 of 39, 24 33, 32 33, 48 34, 64 36, AAC 64 34;
      chimes (within 0.5 s, same family) 32 / 38 / 40 / 41 / 42 / 41 of 43. Whole replays keep every stop at every rate, but door times change
      at 1 to 3 of 17 or 25 stops even at 64 kbps (`logs/lossyreplay.log`). The detector's thresholds make it flip on small changes,
      so no lossy rate gives the same replay: replays after the swap must use stored analysis, not the lossy audio.
      Clips to listen to, 20 s each (Mon Nov 9, 8:34 pm, the NTT chime at Grand Central, the R62 chime at 14 St-Union Sq, and moving),
      lossless FLAC and each rate: `data/work/audio-bench/clips/`.
    - Lossy recommendation (pending the rider's listening): Opus, uncoupled, 48 kbps a microphone, about 39 MB/h (19 times under FLAC);
      32 kbps (26 MB/h) if the clips sound the same. On the phone: libopus (BSD-3-Clause) via the NDK or a Rust binding, packets kept in our own chunks
      with their timestamps; Android's own Opus encoder (Android 10+) is untested with uncoupled channels.
    - Stored analysis (design only), computed from the lossless audio before the swap, as a small derived stream in the session:
      the door detector's own intermediate values, exactly as it computes them, so a replay feeds them to the detector in place of audio and gets the lossless result:
      per 0.1 s level window its time and 1 to 4 kHz level (dB), and per 32 ms chime window its time and the best prominence of each pitch family (2 values);
      plus its outputs (door cycles, confirmed chimes and family) and a detector version, to tell when it changed.
      Quantized to 0.1 dB and delta coded, that's 0.04 MB/h for the level and 0.24 MB/h for the prominences (`featsize.py`, `xz`);
      stored exactly, as needed for identical replays (the detector's 64-bit values, or 32-bit if the detector rounds to that live too), 1 to 2 MB/h before compression. Thresholds (steps, prominence, durations) can be retuned on it, band edges and windows can't,
      so also store 1/3-octave band levels (26 bands, 50 Hz to 16 kHz, 10 Hz) for later detectors: about 1 MB/h at 0.1 dB.
      Altogether at most 2 to 3 MB/h, beside about 39 MB/h of Opus and 13 MB/h of sensors.
    - Older rides repacked (2026-12-26): the 84 on the laptop, 11.1 to 7.8 GB, with today's audio packing.
      Every chunk was compared with the original's by the app's reader. The original files' SHA-256s, sizes, times, and markers
      are in `data/original-hashes-2026-12-26/`. A better audio codec isn't worth building: at most 3% more.
    - The same on the phone, next time it's connected (rider, 2026-12-26), in this order:
      save the SHA-256 of every ride file on the phone to the laptop, pull the new rides, and only then install,
      as a version with the marker's `packing` line starts repacking as soon as the app is opened.
      It should repack them all by itself (rider, 2026-12-26), in the foreground with a notification, as Android stops
      a background job after about 10 minutes. Not tried on the phone yet: watch the first few rides there.
      Then check the repacked rides' hashes and contents against the laptop's.
