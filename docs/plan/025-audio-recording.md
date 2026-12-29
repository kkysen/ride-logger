25. Audio. Recording now takes every microphone at its native rate (`4ec4350`, `6000ec9`), untested on the phone:
    check a ride has 48 kHz, 3 channels, no sameness or missing-channel `Health` reports, and the microphone info.
    Checked (2026-11-09) on 0.1.18's two rides (Sun Nov 8, 2:40 pm; Sun Nov 8, 9:29 pm): 48 kHz, 4 channels by index,
    measured 48000.00 Hz, no discontinuities, but only one microphone's sound.
    Channel 1 is an exact copy of channel 0 in 226 of 228 10 s windows (Sun Nov 8, 9:29 pm), channels 2 and 3 are all zeros;
    channel 0 is -25 dBFS median, little clipping, real content up to 16 kHz.
    The source fell back to `VOICE_RECOGNITION` (no `UNPROCESSED` on this phone), which is likely mono;
    the session lists the microphones `bottom` and `back`.
    The `Health` check reported only the copy, in the first 10 s: also report silent channels, and check over the whole ride.
    Next, untested: try `CAMCORDER` or `MIC` with `CHANNEL_IN_STEREO` (bottom and back), or index masks on those sources,
    then drop channels that are copies or silent rather than storing them (FLAC hides it, but it's not more data).
    The rider (2026-11-09) finds the 48 kHz recordings "massively better than before".
    0.1.19's `MicProbe` (`adb shell am start -n dev.khyber.ride/.MainActivity --ez probe_mics true`, about 7 min)
    tries 7 sources x default/bottom/back x 7 layouts x 16-bit/float into `mic-probe.tsv`.
    First run (`data/work/mic-probe/`): only the first 7 rows have sound, the rest silent once the app left the screen
    (Android silences a background app's microphone), so rerun with the app open.
    So far `DEFAULT` with index masks of 2 to 4 channels gives the bottom and back microphones as 2 distinct channels,
    a 3rd or 4th silent. The phone's audio policy lists 2 built-in microphones (`bottom`, `back`; a "2 Mic" device),
    channel masks up to 4 (0x60000c: left, right, top left, top right), and 24-bit (`PCM_8_24`) at 48 kHz: try float capture for 24 bits.
    Second run (0.1.21, in a foreground service, `data/work/mic-probe/mic-probe-2.tsv`), all 294 opened, none refused:
    - `VOICE_RECOGNITION` (what rides use now) and `VOICE_COMMUNICATION` are one microphone, the bottom:
      every 2-channel layout gives an exact copy, and only the bottom is active. So every ride so far is mono.
    - Both microphones active and 2 different channels: `DEFAULT`, `MIC` and `CAMCORDER`, by index mask (2 channels) or stereo,
      on the default or bottom input (asking for the back one often gives two equal channels).
      `CAMCORDER` most reliably (about -36 and -14 dBFS: bottom and back differ a lot).
    - `UNPROCESSED` opens although the phone says it isn't supported, but only the bottom is active,
      its second channel 40 dB quieter (not the back microphone), and mono near full scale (-2 dBFS): suspect.
    - A 3rd or 4th channel is always silent or a copy. Float opens everywhere; whether it carries 24 bits is unchecked.
    Left: levels alone can't tell a second microphone from a processed copy of the first; next probe, after asking:
    correlation between channels, peaks and clipping, and a few seconds of each candidate saved to listen to.
    Then record with the best (likely `CAMCORDER` or `MIC`, 2 channels, float), only after the rider hears it.
    Third run (0.1.22, 3 s clips, stopped by the rider after 27 of 72; `data/work/mic-probe/clips-3/`):
    asking for the bottom or back input gives one microphone twice (correlation 0.98 to 1.00 at lag 0);
    only the default input with 2 channels by index gives 2 microphones (`DEFAULT` 0.85, `MIC` 0.41, `CAMCORDER` 0.08,
    best at lags of 1 to 41 samples, under the 0.4 ms the 12 cm between them takes).
    Float by index carries more than 16 bits; float by stereo mask doesn't. So: default input, index mask 2, float.
    Left: which of `DEFAULT`, `MIC`, `CAMCORDER` (the rider listens to the 3 clips), and which channel is which.
    Fourth run (0.1.23, rider talking, `data/work/mic-probe/clips-4/`): all three give 2 microphones,
    the second channel consistently 10 to 13 samples later (0.2 to 0.3 ms) and 5 to 9 dB louder.
    In float the second channel reached full scale (1.0) with `MIC` and `CAMCORDER`, not with `DEFAULT` (peak 0.61).
    Done, on the phone (0.1.24, installed 2026-11-09 overnight; `1777c94`, `b055932`, `b7c41ff`, `f344f75`), untested on a ride:
    rides record `DEFAULT` on the default input (the rider heard little difference between the three), 2 channels, float
    (`pcm_f32le`; 16-bit only if refused); recompression makes 24-bit FLAC only when every sample is exactly k/2^23,
    else keeps the floats under `zstd`. Check on the first ride: 2 different channels, no `Health` copy/silence report,
    and whether the chunks became FLAC (if not, the floats aren't plain 24-bit and storage is about 2x).
    Installed in 0.1.23 (`54c1e3c`): the probe's notification has a Stop button, and `probe_clips` is only those 6 tries (about 25 s).
    Then benchmark lossless codecs on it (FLAC, WavPack, MPEG-4 ALS, OptimFROG),
    and try lossless on OneDrive with Opus on the phone, dropped on the phone only after the upload is verified.
    Opus, measured on Thu Nov 5, 10:06 pm (16 kHz mono, 1:03:16): FLAC 80 MB, Opus 64 kbps 32 MB, 32 kbps 15 MB.
    Estimated for 48 kHz and 3 microphones: FLAC 550 to 700 MB an hour, Opus at 48 kbps a microphone about 65 MB.
    Uncoupled channels (mapping family 255), so the microphones stay separate; check announcements and chimes survive.
    Find car 2239's train, the only one with the 1's new automated announcements.
    First rides checked (2026-11-15, 0.1.25; scratch `crates/session/examples/audiobench.rs`, `check`; log `data/work/audio-bench/logs/check.log`):
    Mon Nov 9, 12:50 pm (38:47), 4:16 pm (38:52), 5:46 pm (4:05), 8:34 pm (18:31), and Sat Nov 14, 7:01 pm (48:42).
    - All five: 48 kHz, 2 channels, `DEFAULT` on the bottom input, index mask 0x3, float, nothing refused, no frame discontinuities,
      no `Health` copy or silence report (the only `Health` sources were `live speed` and one `orbit download`).
    - The floats are plain 24-bit: every sample of every ride is exactly k/2^23 (in [-1, 1), no negative zeros, nothing non-finite),
      and the low bits are all used (half the samples have bit 2^-23 set, a quarter 2^-22 lowest, and so on): no coarser or finer grid.
      Full scale (-1 or (2^23 - 1)/2^23) is reached a few hundred times a ride on the long Monday rides.
    - FLAC: the two short rides' chunks all became FLAC (Mon Nov 9, 5:46 pm 738 MB/h, 8:34 pm 682 MB/h);
      the three long ones didn't, though every chunk fits: post-ride recompression skipped them as "too large to check in memory"
      (item 50), so they're the live `zstd -3`, about 1,180 MB/h.
    - Mon Nov 9: two microphones. Per 10 s window, channel levels within 0.1 dB of each other (median -19 to -24 dBFS),
      correlation median 0.8 at the best lag (median lag 0 to 8 samples, 10th to 90th percentile -13 to +17),
      down to 0.3 in 1 s windows, and about 0 above 2 kHz.
    - Sat Nov 14, 7:01 pm: one microphone twice. Correlation 0.99 or more in every window, at lag 0, even above 2 kHz;
      the second channel is 1.04 times the first plus a residual 28 dB down, and only it reaches full scale (222 times, the first once).
      Not exact copies, so the `Health` check missed it; it needs a correlation test (above 2 kHz), not equality. Why that ride differs is unknown (same app, source and mask).
