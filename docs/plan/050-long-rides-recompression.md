50. Long rides' audio never recompressed (found 2026-11-15 on the rides pulled that day):
    post-ride recompression skips a stream over `MAX_STREAM_BYTES` (512 MiB, `crates/session/src/recompress.rs`)
    as "too large to check in memory", so every ride over about 25 min of 2-microphone float audio keeps the live `zstd -3` chunks,
    about 1,180 MB/h (Mon Nov 9, 12:50 pm and 4:16 pm; Sat Nov 14, 7:01 pm), against about 680 to 740 MB/h as 24-bit FLAC on the short ones.
    Every sample was exactly k/2^23 on all five rides, so FLAC applies. Fix: recompress and verify in a stream (chunk by chunk, or hashes),
    not the whole stream in memory, then rerun it on those rides. Also: Sat Nov 14's two channels look like one microphone twice
    (the second 1.04 times the first, the rest 28 dB down, correlation 0.99 even above 2 kHz), which the `Health` copy check misses
    since they aren't exact copies; Mon Nov 9's are two microphones (correlation about 0.8).
    Done on the PC (2026-11-15, not yet on the phone): recompression streams in bounded memory, streams of any size,
    with the same guarantee (replaced only once the new file decodes to the same SHA-256 of the chunks),
    and `.recompressed` names each stream's content SHA-256 (`recompress::content_sha256`), to check copies against.
    On a copy of Mon Nov 9, 4:16 pm (38:52): audio 764 to 483 MB (1,180 to 746 MB/h), the session 777 to 495 MB,
    in 2:41 at a peak of 177 MB; every stream's chunks byte for byte the same as the original's.
    SHA-256 runs at about 1.7 GB/s on the PC. Sensor columns stay whole-stream in memory,
    so they're limited to 64 MiB of content (about 80 min of `accel_uncal`, about 210 MB at peak); longer is plain zstd.
    Then: sensor columns are written in blocks of at most 32 MiB of content (each with its own value tables), so there is no limit
    and every stream gets columns; on a copy of Thu Oct 22, 12:29 am (the longest ride) the session went 256.6 to 225.6 MB
    (`accel_uncal` 26.7 to 13.6 MB, `gyro_uncal` 24.5 to 11.4 MB) at a peak of 181 MB, every stream's content SHA-256 the same.
    The content SHA-256 is now also in `session.pb` (`StreamInfo.content_sha256`), written by recompression when missing;
    a stream that differs from it is never replaced. Left: compute it while recording (the Android app does not yet).
    A session whose `.recompressed` marker names a stream as "too large to check in memory" needs recompression again
    (`ride_session::recompress::needs_recompression`, used by `RecompressWorker` and `UploadWorker` through `ffi`; not built on Android yet);
    only those streams are redone. On a copy of Mon Nov 9, 12:50 pm its audio went 759.5 to 485.8 MB in 1:49 at a peak of 138 MB.
    Still open: rerun it on the three long rides, timing on the phone, and the Sat Nov 14 one-microphone-twice check.
    On the phone in 0.1.26 (installed 2026-11-15, 1:02 pm, from `aba369f`).
    Recompression was queued only after a ride or from the hidden OneDrive buttons (no client ID), so 0.1.26 never ran it;
    0.1.27 (installed 2026-11-15, 1:07 pm, from `0ca5f69`) also queues it whenever the app opens (`6cf90af`).
    Left: OneDrive upload needs an app registration and its client ID (the rider's choice).
    Checked (2026-11-15): opening 0.1.27 redid the three long rides' audio on the phone in 10 min (1:12 to 1:22 pm), within one background job:
    Mon Nov 9, 12:50 pm 760 to 486 MB, 4:16 pm 764 to 483 MB, Sat Nov 14, 7:01 pm 960 to 557 MB (957 MB saved);
    each content SHA-256 the phone logged matches the one computed on the PC from the copies pulled that morning.
