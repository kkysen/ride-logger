# Item 50: Long rides' audio never recompressed

**State:** partly done. Fixed and on the phone (0.1.27).

## The problem

Recompression skipped any stream over `MAX_STREAM_BYTES` (512 MiB, `crates/session/src/recompress.rs`)
as "too large to check in memory".
So every ride over about 25 minutes of 2-microphone float audio kept the live `zstd -3` chunks,
about 1,180 MB an hour (against 680 to 740 as 24-bit FLAC).
Every sample on the five affected rides was exactly k/2^23, so FLAC applies.

## The fix

Recompression now works in a stream with bounded memory, for streams of any size,
with the same guarantee (replaced only once the new file decodes to the same SHA-256 of the chunks).
`.recompressed` names each stream's content SHA-256 (`recompress::content_sha256`).

- On a copy of Mon Nov 9, 4:16 pm: audio 764 to 483 MB (1,180 to 746 MB an hour), the session 777 to 495 MB,
  in 2:41 at a peak of 177 MB, with every chunk the same.
- SHA-256 runs at about 1.7 GB/s on the computer.
- Sensor columns are written in blocks of at most 32 MiB (each with its own value tables), so there's no limit
  and every stream gets columns.
  On a copy of Thu Oct 22, 12:29 am (the longest ride) the session went from 256.6 to 225.6 MB
  (`accel_uncal` 26.7 to 13.6, `gyro_uncal` 24.5 to 11.4) at a peak of 181 MB.
- The content SHA-256 is also in `session.pb` (`StreamInfo.content_sha256`), written by recompression when missing;
  a stream that differs from it is never replaced.
- A session whose marker says "too large to check in memory" needs recompressing again
  (`needs_recompression`, used by `RecompressWorker` and `UploadWorker`); only those streams are redone.
  On a copy of Mon Nov 9, 12:50 pm, audio went 759.5 to 485.8 MB in 1:49 at a peak of 138 MB.

## On the phone

0.1.26 (installed 2026-11-15, 1:02 pm, from `aba369f`) never ran it, since recompression was queued
only after a ride or from the hidden OneDrive buttons (there's no client ID).
0.1.27 (installed 1:07 pm, from `0ca5f69`) also queues it whenever the app opens (`6cf90af`).
Opening 0.1.27 redid the three long rides' audio within one background job (1:12 to 1:22 pm):

| Ride | Before | After |
|---|---|---|
| Mon Nov 9, 12:50 pm | 760 MB | 486 MB |
| Mon Nov 9, 4:16 pm | 764 MB | 483 MB |
| Sat Nov 14, 7:01 pm | 960 MB | 557 MB |

That saved 957 MB, and each content SHA-256 the phone logged matched the computer's from the copies pulled that morning.

## What's left

- The Android app doesn't compute the content SHA-256 while recording.
- Timing on the phone.
- A correlation check for Sat Nov 14's two channels, which are one microphone twice
  (correlation 0.99 even above 2 kHz; Mon Nov 9's are two, about 0.8). The `Health` copy check misses them.
- OneDrive upload needs an app registration and its client ID (the rider's choice).
