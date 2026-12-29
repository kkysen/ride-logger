# Item 25: Audio from every microphone

**State:** partly done. On the phone since 0.1.24 (installed overnight 2026-11-09).

## What's recorded now

Two different microphones, 48 kHz, 2 channels, float (`pcm_f32le`; 16-bit only if refused),
from Android's `DEFAULT` source on the default input, with channel index mask 2.
Commits `1777c94`, `b055932`, `b7c41ff`, `f344f75`.
(Recording took every microphone at its native rate from `4ec4350` and `6000ec9`.)
Recompression makes 24-bit FLAC only when every sample is exactly k/2^23,
and otherwise keeps the floats under `zstd`.
The rider (2026-11-09) finds the 48 kHz recordings "massively better than before".

## Why this took several tries

On 0.1.18's two rides (Sun Nov 8, 2:40 pm and 9:29 pm), the files had 48 kHz and 4 channels,
but only one microphone's sound:
channel 1 copied channel 0 in 226 of 228 10 s windows, and channels 2 and 3 were all zeros.
The source had fallen back to `VOICE_RECOGNITION` (this phone has no `UNPROCESSED` support),
which is mono. So every ride up to then is mono.
The session listed the microphones `bottom` and `back`.
The `Health` check reported only the copy, in the first 10 s;
it should also report silent channels, over the whole ride.

`MicProbe` in 0.1.19
(`adb shell am start -n dev.khyber.ride/.MainActivity --ez probe_mics true`, about 7 minutes)
tried 7 sources, the default, bottom, and back inputs, 7 layouts, and 16-bit and float, into `mic-probe.tsv`; `probe_clips` is the 6 tries that save clips (about 25 s).
The phone calls its built-in microphones a "2 Mic" device.

| Probe | What it showed |
|---|---|
| 1 (`data/work/mic-probe/`) | Only the first 7 rows had sound, since Android silences a background app's microphone. `DEFAULT` with index masks of 2 to 4 channels gave the bottom and back microphones as 2 channels |
| 2, in a foreground service (0.1.21, `mic-probe-2.tsv`), all 294 opened | `VOICE_RECOGNITION` and `VOICE_COMMUNICATION` are the bottom microphone only. `DEFAULT`, `MIC`, and `CAMCORDER` can give both (`CAMCORDER` most reliably, about -36 and -14 dBFS). `UNPROCESSED` opens with only the bottom active, at -2 dBFS: suspect. A 3rd or 4th channel is always silent or a copy. Float opens everywhere |
| 3 (0.1.22, 3 s clips, stopped by the rider after 27 of 72; `clips-3/`) | Asking for bottom or back gives one microphone twice (correlation 0.98 to 1.00 at lag 0). Only the default input with 2 channels by index gives 2 microphones (`DEFAULT` 0.85, `MIC` 0.41, `CAMCORDER` 0.08). Float by index carries more than 16 bits; float by stereo mask doesn't |
| 4 (0.1.23, rider talking, `clips-4/`) | All three give 2 microphones; the second channel is 10 to 13 samples later (0.2 to 0.3 ms) and 5 to 9 dB louder. In float it reached full scale with `MIC` and `CAMCORDER`, not `DEFAULT` (peak 0.61) |

The rider heard little difference between the three, so `DEFAULT` was chosen.
0.1.23 (`54c1e3c`) added a Stop button to the probe's notification.
The phone's audio policy lists 2 built-in microphones, channel masks up to 4 (0x60000c: left, right,
top left, top right), and 24-bit (`PCM_8_24`) at 48 kHz.

## First rides checked (2026-11-15, 0.1.25)

Scratch `crates/session/examples/audiobench.rs` (`check`), log `data/work/audio-bench/logs/check.log`.
Rides: Mon Nov 9, 12:50 pm (38:47), 4:16 pm (38:52), 5:46 pm (4:05), 8:34 pm (18:31), and Sat Nov 14, 7:01 pm (48:42).

- All five: 48 kHz, 2 channels, float, nothing refused, no frame discontinuities,
  and no `Health` copy or silence report.
- Every sample is exactly k/2^23, with the low bits all used, so they're plain 24-bit.
  Full scale is reached a few hundred times a ride on the long Monday rides.
- The two short rides' chunks all became FLAC (738 and 682 MB an hour);
  the three long ones didn't, because recompression skipped them as "too large to check in memory" (item 50),
  so they stayed at about 1,180 MB an hour.
- Mon Nov 9 has two real microphones: levels within 0.1 dB, correlation median 0.8, about 0 above 2 kHz.
- **Sat Nov 14 is one microphone twice:** correlation 0.99 or more in every window at lag 0,
  even above 2 kHz. The second channel is 1.04 times the first plus a residual 28 dB down.
  They aren't exact copies, so the `Health` check missed it; it needs a correlation test above 2 kHz.
  Why that ride differs is unknown.

## What's left

- A correlation check for two channels that are one microphone (item 50).
- Lossless codec choice and the phone's own lossy copy are decided in item 42:
  FLAC for the archive, and Opus pending the rider listening.
- Find car 2239's train, the only one with the 1's new automated announcements.
