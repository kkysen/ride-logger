# Item 42: Better lossless compression

**State:** partly done. Sensor columns and repacking are done on the computer.
The phone's repack, its timing, and the lossy copy are left.

## The goal

The rider asked for better compression (2026-11-09), all bit-exact lossless, benchmarked on real rides first.
Audio is 95% of a ride (Sun Nov 8, 2:40 pm: 312 of 328 MB).

## Sensor streams (done, `a31cb6a`; on the phone in 0.1.25, installed 2026-11-09 9:24 am from `f63ff3f`)

After a ride, recompression writes every sensor stream as a **rank table** plus `zstd -19`:
per axis, the ride's sorted distinct values once, then each sample as the difference of its rank in that table
(zigzag varint), with timestamps as the change in their differences.
It's lossless by construction and guesses no resolution
(`crates/session/src/sensor_columns.rs`, a skippable frame tagged `ride.sensor-columns.v1`).
A chunk is replaced only once it decodes to the original bytes; readers decode it transparently.
A stream that protobuf wouldn't re-encode identically, or with mixed sample shapes, stays plain `zstd`
(none seen yet; `proximity` stays plain since it isn't smaller).

On copies of Sun Nov 8, 2:40 pm and 9:29 pm (`data/work/columns-check/`), in MB:

| Stream | Before | After |
|---|---|---|
| Accelerometer | 8.74 and 6.03 | 4.11 and 2.88 |
| Gyro | 8.17 and 5.63 | 3.50 and 2.13 |
| Magnetometer | 2.40 and 1.64 | 0.73 and 0.49 |
| Pressure | 0.18 | 0.13 |
| Light | 0.08 | 0.05 |

`ride summary`, `ride csv` of each stream, and whole and live replays are identical to the originals'.

### Why the rank table, and not what was planned

Measured with the scratch `crates/session/examples/compbench.rs` (log `data/work/compbench.log`)
on Sun Nov 8, 2:40 pm, Sun Nov 8, 9:29 pm, and Sat Nov 7, 5:59 pm, single thread on the computer:

- The planned XOR and byte-shuffled values were worse than plain `zstd` (0.75 to 0.84 times on the accelerometer),
  because values sit on a grid shifted by calibration, and splitting bytes or XORing nearby floats breaks the ties.
  Plain per-axis integer differences of the bits gave 1.9 times.
- The rank table: accelerometer 9.6 to 4.5 MB an hour (2.1 times), gyro 8.9 to 3.6 (2.3 to 2.6 times),
  magnetometer 2.6 to 0.78 (3.3 times), pressure 1.4 times, light 1.5 times.
  It encodes at 25 to 45 MB/s (6 times faster than `zstd -19` on protobuf) and decodes at about 850 MB/s.
- `xz -6e` saves 4 to 7% more but decodes 4 times slower; `zstd -22` and `--long` change under 1%.
- The feeds (`transit`) compress well as one `zstd` frame (37 to 52 MB to about 0.8 MB, about 1 MB an hour).
  Patching each poll against the previous one is 10 to 13% worse, and a dictionary trained on another ride
  is 5 to 6 times worse. Kept as it is (`xz -6e` would save 13 to 16%).
- `radio`, `gnss`, and `location`: `zstd -22 --long` saves under 1% and `xz -6e` 6 to 9%,
  not worth a format change without a columnar layout per record type.
- In all, sensors go from 21.5 to 9 MB an hour, small beside audio (about 330 MB an hour).

Not tried: predicting the rank from the two samples before; timing on the phone.

## Audio codecs (measured 2026-11-15)

10 minutes from each of Mon Nov 9, 12:50 pm and 4:16 pm and Sat Nov 14, 7:01 pm,
and the whole of Mon Nov 9, 8:34 pm (scratch `audiobench.rs` exports, `data/work/audio-bench/bench.sh`,
log `logs/bench.tsv`). The versions were FLAC 1.4.3, WavPack 5.7.0, and MPEG-4 ALS reference RM23
(built without its binary-only adaptive LPC). Every decode's SHA-256 matched the stored samples. CPU times are single thread on the computer.

### Lossless, in MB an hour

| Codec | 4:16 pm (2 min) | 12:50 pm | Sat | 8:34 pm (whole) | Encoding speed |
|---|---|---|---|---|---|
| Today's live float `zstd -3` | 1,199 | 1,181 | 1,171 | 1,196 | about 200 times real time |
| `zstd -19` on floats | 1,129 | | | | 8 times |
| FLAC `-8` | 752 | 725 | 684 | 664 | 200 to 330 times (decodes 500 to 800) |
| WavPack `-hh` | 750 | 726 | 683 | 667 | 100 to 190 times |
| MPEG-4 ALS default | 751 | | | | |
| ALS `-7 -z3` (the best) | 742 | | | | 6 times (decodes 7) |

FLAC `-5` is 1% bigger and faster; `-8 -e -p` is 0.1% smaller at 7 times; `--lax -l 32 -e` 0.1% smaller at 3 times.
WavPack `-hhx3` is 0.1 to 0.6% smaller than `-hh` (14 to 21 times), and `-hhx6` 0.05% more (2 times).
ALS `-7` gives 750 (0.4 times).
OptimFROG wasn't measured: its site serves an expired self-signed certificate and it's closed source.

Every codec is within about 1% of the others.
What's left is noise at 15 to 17 bits a sample (665 to 750 MB an hour for two microphones), which no predictor removes.
Stereo decorrelation does nothing on two real microphones,
but 6% on Sat Nov 14's copied channel (FLAC 684 against 731 without mid-side).
Today's in-app FLAC (`flacenc` defaults, per chunk) is 682 MB an hour on 8:34 pm against 664 for `flac -8` on the whole ride: 2.6% to gain.

**Recommendation for the archive copy (OneDrive):** FLAC, kept per chunk inside protobuf,
with `flacenc` tuned toward `flac -8` (4096-frame blocks, LPC order up to 12, mid-side tried),
and the 512 MiB limit fixed by streaming (item 50, done).
That takes long rides from 1,180 to 665 to 750 MB an hour (37 to 44% smaller).
ALS saves 1.3% more at 30 to 50 times the CPU, with only the reference code (ISO license, no maintained library);
WavPack (BSD-3-Clause) saves 0.2 to 0.5% for 10 times the CPU.
FLAC is already on the phone in Rust (`flacenc` and `claxon`, Apache-2.0 and MIT), or libFLAC (BSD-3-Clause) through the NDK.
Phone CPU and battery weren't measured.

### Lossy, only for the phone's own copy after the lossless one is verified

Opus (`libopus` through FFmpeg, uncoupled: mapping family 255, so microphones stay separate),
on 8:34 pm, 4:16 pm, and Sat Nov 14 (`data/work/audio-bench/lossy.sh`, `logs/lossy.tsv`), per microphone:

| Bit rate | MB an hour |
|---|---|
| 12 kbps | 11 |
| 16 kbps | 12 to 13 |
| 24 kbps | 19 to 20 |
| 32 kbps | 25 to 27 |
| 48 kbps | 39 to 40 |
| 64 kbps | 52 to 53 |

AAC-LC at 64 kbps is 59 MB an hour. Opus encodes 50 to 75 times real time and is full band at every rate.
(Earlier, on Thu Nov 5, 10:06 pm, 16 kHz mono, 1:03:16: FLAC 80 MB, Opus 64 kbps 32 MB, 32 kbps 15 MB.)

Scored by what the app takes from audio, which is only the door detector
(`doors.rs`; `audiobench rebuild`, `crates/fusion/examples/audiocmp.rs`, `logs/doorscore.log`),
matching door cycles within 1 s on the three rides (of 39) and chimes within 0.5 s (of 43):

| Codec | Door cycles | Chimes |
|---|---|---|
| Opus 16 kbps | 26 | 32 |
| Opus 24 kbps | 33 | 38 |
| Opus 32 kbps | 33 | 40 |
| Opus 48 kbps | 34 | 41 |
| Opus 64 kbps | 36 | 42 |
| AAC 64 kbps | 34 | 41 |

Whole replays keep every stop at every rate, but door times change at 1 to 3 of 17 or 25 stops, even at 64 kbps
(`logs/lossyreplay.log`), because the detector's thresholds flip on small changes.
So no lossy rate gives the same replay, and replays after the swap must use stored analysis, not the lossy audio.

**Lossy recommendation, pending the rider listening** to the 20 s clips in `data/work/audio-bench/clips/`
(Mon Nov 9, 8:34 pm: the new technology train's chime at Grand Central, the R62 chime at 14 St-Union Sq, and moving):
Opus, uncoupled, 48 kbps a microphone (about 39 MB an hour, 19 times smaller than FLAC),
or 32 kbps (26 MB) if the clips sound the same.
On the phone, `libopus` (BSD-3-Clause) through the NDK or a Rust binding, with packets kept in our own chunks
with their timestamps; Android's own Opus encoder (Android 10+) is untested with uncoupled channels.

**Stored analysis (design only):** computed from the lossless audio before the swap, as a small derived stream:
the door detector's own values (per 0.1 s window, its 1 to 4 kHz level in dB; per 32 ms chime window,
the best prominence of each pitch family), its outputs, and a detector version.
Quantized to 0.1 dB it's 0.04 and 0.24 MB an hour (`featsize.py`, `xz`);
stored exactly, as identical replays need, 1 to 2 MB an hour.
Band edges and windows couldn't be changed later, so also store 1/3-octave band levels
(26 bands, 50 Hz to 16 kHz, 10 Hz): about 1 MB an hour.
Altogether at most 2 to 3 MB an hour, beside about 39 MB of Opus and 13 MB of sensors.

## Older rides repacked (2026-12-26)

The 84 rides on the laptop went from 11.1 to 7.8 GB with today's audio packing (item 57).
Every chunk was compared with the original by the app's reader.
The original files' SHA-256s, sizes, times, and markers are in `data/original-hashes-2026-12-26/`.
A better audio codec isn't worth building (at most 3% more).

## What's left

- Repack the phone's rides next time it's connected, in this order (rider, 2026-12-26):
  save the SHA-256 of every ride file on the phone to the laptop, pull the new rides, and only then install,
  since a version with the marker's `packing` line starts repacking when the app opens.
  The phone should repack them all by itself, in the foreground with a notification,
  because Android stops a background job after about 10 minutes.
  It's untried on the phone, so watch the first few rides, then check the repacked rides' hashes and contents
  against the laptop's.
- Phone CPU, battery, and timing for the codecs.
- The rider listens to the lossy clips.
- Already-recompressed rides get the sensor columns only by running `ride recompress` again.
