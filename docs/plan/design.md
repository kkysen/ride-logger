# Design

This is the original design of the app: what it records, how it stores it, and how it was meant to be analyzed.
Where a later item replaced part of it, a note says so.

## What the app is for

It records rides (train, bus, and so on) with the highest-fidelity sensor data possible,
mainly for analysis offline, with some light live analysis on the phone.
Offline results are the authoritative ones:
anything computed live can be computed again later, better,
with a smoother and more context.

Audio and video were left for later.
Audio is now recorded (items 25 and 67), and video is item 82.

Two facts shape the design:

- Many rides start in or just after tunnels,
  so nothing may depend on having a GNSS fix at the start.
- Network location (from cell and Wi-Fi) can't be trusted underground,
  because it can report the wrong station.

## Platform

- **A native Android app in Kotlin, not a web app.**
  A web app gets only fused, low-rate `Geolocation` (no raw GNSS, no Doppler),
  throttled `DeviceMotion`, and no barometer, cell, or Wi-Fi data,
  and it's killed when the screen locks.
- **Installed by sideloading**, with no Play Store review.
  Turn on developer mode and install without a cable over wireless debugging
  (`adb pair` and `adb connect`, Android 11 and later),
  or download the APK from a GitHub release. USB is only a fallback.
  Google is rolling out developer identity verification for sideloaded apps on certified devices.
  Installing to your own phone with `adb` or Android Studio stays possible;
  friends would need that, or a free hobbyist registration.
- **iPhone later.**
  The session format and fusion code are kept independent of the phone,
  so that an iOS logger is a thin Swift app.
  iOS has no raw GNSS and no cell or Wi-Fi scanning,
  so iPhone rides would be less accurate, and raw GNSS is optional in the pipeline.
  Installing there is free with an Apple ID (re-signed every 7 days),
  or a $99 a year developer account and TestFlight for friends.

## A Rust core

- The app shells for each platform stay thin (Kotlin on Android, Swift on iOS later):
  sensor callbacks, the screen, and the foreground service.
- A shared Rust crate holds heavy or reused algorithms,
  such as the live filter, rail-joint detection, and map-matching.
  It's built for Android with `cargo-ndk`,
  bound to Kotlin and Swift with `uniffi`,
  and to Python with `pyo3` and `maturin`,
  so that live and offline processing run exactly the same code.
- The logger itself stays in Kotlin,
  since it's mostly Android API calls and file appends,
  and crossing into Rust for every sensor sample would cost more than it saves.
- A `.proto` schema defines the session format, not a Rust library,
  so every language reads it directly.
- Anything that must be correct and identical everywhere is Rust from the start:
  the session reader, format checks, lossless round-trip tests,
  and the summary and report command line, exposed to Python.
- Python, on top of the Rust reader, is for exploring, plotting, and first drafts of algorithms.
  What proves itself is ported to Rust,
  and slow, long-running work (such as smoothing hours of IMU data) moves early.

## Phase 1: the logger app

This was the main focus.
It was built in steps, each one installable and usable on a real ride:

1. An end-to-end skeleton with every stage present but minimal:
   - an app in Kotlin and Jetpack Compose with a start and stop button,
     a foreground service with a wake lock, and one stream (the accelerometer);
   - a minimal `.proto` schema and a chunked `zstd` writer, one session directory per recording;
   - uploading finished sessions to OneDrive, with no cable;
   - a Rust crate that reads sessions, a command that prints each stream's rate and gaps,
     and a thin Python package to plot a stream;
   - a round-trip test that what's written decodes bit for bit, with build and tests run by one script.
2. Uncalibrated gyro and accelerometer, batched, with gap detection.
3. GNSS: raw measurements, the clock, navigation messages, status, and location fixes.
4. Barometer, magnetometer, light, proximity, and battery and temperature.
5. Cell information, service state, and Wi-Fi scans (only without GNSS).
6. Buttons for events (boarded, at station, alighted).
7. Verified recompression after the ride, export, and a fuller report per stream.

It runs as a foreground service with a wake lock, for hours with the screen off.
Everything uses one clock, `elapsedRealtimeNanos`,
and the GNSS clock is logged too, to map it to UTC.

### What is recorded

- **Raw GNSS** (`GnssMeasurement`): pseudorange;
  pseudorange rate (Doppler, which gives velocity directly, to about 0.1 m/s);
  accumulated delta range (carrier phase, which gives relative movement to centimeters when the chip tracks it);
  and signal strength per satellite (C/N0).
  Also `GnssNavigationMessage`, `GnssStatus`, and `GnssClock`.
  The developer option "Force full GNSS measurements" must be on,
  to stop duty cycling:
  otherwise the chip powers down between fixes to save battery,
  which leaves gaps and resets the carrier phase.
- **Location fixes** from the GPS provider (with the accuracy of speed and bearing) and the fused provider.
  They're logged, but not trusted blindly.
- **IMU** at the highest rate (`HIGH_SAMPLING_RATE_SENSORS`, about 400 Hz):
  uncalibrated accelerometer, gyro, and magnetometer only, which include their bias estimates.
  The calibrated versions and the rotation vector can be derived, so they aren't stored.
- **Barometer**, for changes in height.
  1 hPa is about 8 m, and phone sensors resolve a few centimeters to about 1 m over minutes.
  Underground platforms 10 to 30 m deep are 1 to 4 hPa below street level,
  so each station's depth is a fingerprint.
  Pressure waves on entering and leaving a tunnel scale with the square of the speed,
  so they're strong on high-speed rail and weaker but often visible on subways,
  along with swings from trains pushing air through tunnels and station boxes.
  Weather drift (about 1 hPa an hour at worst), the car's ventilation, and opening doors confuse it.
- **Cell information** (`CellInfo`: cell IDs and signal strength) and **Wi-Fi scans** (BSSIDs and strength),
  recorded as raw fingerprints, never as a position.
  Our own map of station fingerprints is built from labeled past rides.
  Cell information is passive: `requestCellInfoUpdate` returns what the modem already sees,
  so it's polled every few seconds and costs little.
  `ServiceState` and `SignalStrength` changes are logged too,
  which measures how long reconnecting takes at each station.
  A normal app can't start a network search (`requestNetworkScan` needs carrier or system privileges),
  or turn airplane mode on and off.
- **Other cheap signals:** the light sensor (to detect tunnels), proximity (in a pocket),
  and battery and temperature.
  Steps can be derived from the accelerometer, so they aren't stored.
- **The event buttons:** "boarded", "at station X" (picked from nearby OpenStreetMap stations), and "alighted".
  They're cheap, and the most reliable ground truth underground.
- **Audio**, at first an optional switch, off by default.
  It was planned as mono 16 kHz FLAC, about 50 to 70 MB an hour,
  roughly doubling the session's size.
  Opus at about 24 kbps would be about 10 MB an hour but is lossy,
  which conflicts with never losing data, so FLAC if recorded at all.
  Audio picks up conversations nearby, so it stays on the device.
  Item 25 replaced this plan: rides now record two microphones at 48 kHz.

Each session is one directory with one file per stream.
Text compatible with GnssLogger (for Google's tools and RTKLIB) is made by an export tool, not stored.
Calibration is 10 to 30 s standing still at the start when possible (for IMU bias and gravity).

## Storage

The rule is to store only what can't be computed again later.

- **Stored:** uncalibrated IMU; raw GNSS, navigation messages, and clock;
  the chip's GPS fixes and fused fixes (both use inputs the app doesn't have, and are tiny);
  barometer; cell and Wi-Fi scans; light; proximity; battery and temperature; and the event buttons.
- **Not stored:** calibrated IMU, rotation vector, step detector, GnssLogger text,
  and anything the live filter computes.

### Encoding

- High-rate streams are written in chunks of a few seconds, column by column.
  Every encoding must be bit-exact: decoding returns the same `float` bits Android delivered.
- Values are XORed with the previous value's bits (Gorilla style) or byte-shuffled, then compressed.
  Timestamps are stored as the change in their differences, zigzagged, then compressed.
- Rounding to `Sensor.getResolution` is only ever an optimization.
  Phones often report the resolution wrong, and calibration moves values off clean steps,
  so a chunk is rounded only if every value comes back bit for bit.
- Low-rate streams are length-delimited protobuf messages, compressed per chunk.
- Chunks are compressed on the fly with `zstd` at a low level, one frame each.
  At about 30 KB/s this costs almost no CPU,
  needs no pass after the ride or disk space for uncompressed files,
  and a crash loses at most the current chunk.
  The cost is a somewhat worse ratio than one pass at a high level.

Item 42 measured and built the post-ride encoding;
it found that XOR and byte-shuffle do worse than what replaced them.

### Recompression and deletion

After the ride (or while charging), each stream is rewritten as one file at a high `zstd` level.
Data is never deleted before its replacement is verified:

1. write the new file and `fsync` it,
2. decode it completely,
3. compare every record with the original chunks (or a hash of the decoded records),
4. only then delete the chunks.

Any failure keeps the chunks and flags the session.
A session is deleted from the phone only after the copy off it has been verified the same way.

Before freezing the format, `zstd`, `lz4`, and special codecs were to be compared on real rides.
The `.proto` schema versions the format.

The rough size was 80 to 100 MB an hour before encoding,
an estimated 20 to 40 MB an hour after,
and about 1 GB a month at an hour a day.

### Getting files off the phone

- The app uploads finished sessions to cloud storage behind a small interface
  (upload a file with resume, get the remote hash), so providers can be swapped.
- The first backend is OneDrive through Microsoft Graph:
  MSAL sign-in, the `Files.ReadWrite.AppFolder` scope so it only touches its own folder,
  and upload sessions for large files. It needs a free Azure app registration.
  Google Drive or an S3-style store can be added later.
- Uploads run in the background through `WorkManager`, on unmetered Wi-Fi by default, retried until done.
- The phone deletes a session only after every file's remote hash (`quickXorHash` on OneDrive)
  matches one computed on the phone.
- The computer pulls from OneDrive, or from its synced folder.

## Battery

- The main costs are GNSS with duty cycling off, and waking the CPU for every 400 Hz sample.
- Sensor batching (`maxReportLatencyUs` of a few seconds) lets the hardware buffer samples
  while the CPU sleeps. It's likely the biggest single saving, and loses nothing:
  the same samples and timestamps arrive later.
  Its one risk is the buffer overflowing, so the delay is kept well under
  `Sensor.getFifoMaxEventCount` divided by the rate (the buffer is often shared between sensors),
  gaps are detected from the timestamps,
  and any gap shortens the delay automatically.
  Data is written in chunks, never sample by sample.
- Android throttles Wi-Fi scans (4 per 2 minutes in the foreground),
  so scans were to run only while GNSS is lost, preferably when stopped,
  since a stop underground is almost always a station.
  The throttling was later turned off (2026-10-21 item 1).
- **Finding stations live:** a stop (little IMU movement for several seconds) near a station on the line;
  underground, a stop, its dwell, and the distance since the last known station pick the candidate.
  The final decision is made offline.
- **Stations an express passes:** predicted from the estimated position along the track,
  so that a Wi-Fi scan fires just before the pass, in a window that widens as the position gets less certain.
  Passing a station box confirms it:
  a pressure step from the wider space, the light brightening,
  a burst of new Wi-Fi networks, and switches in the gyro just outside many stations.
  Each pass is a position fix offline, weaker than a stop.
- The screen is off while recording; the live display is opt-in.
- The expected use was a few percent an hour,
  to be measured with `dumpsys batterystats` on real rides, with the battery recorded in the session.

## Phase 2: light live analysis

A forward-only filter on the phone, using the IMU to predict,
GNSS velocity and position to correct,
and zero-velocity updates when stopped.
It shows the speed, the distance along the track, and the current or next station.
Its results are logged, but offline processing overwrites them.
Item 64 replaced the underground part of this filter.

## Phase 3: offline fusion

Prototypes are in Python on the Rust reader, and proven parts move to Rust.

1. **GNSS:** our own position solution from raw measurements,
   or RTKLIB with a nearby CORS base station (free RINEX) for accuracy under a meter;
   Doppler velocity; and time-differenced carrier phase where available.
2. **Smoother:** a filter run forward and then backward, or a factor graph.
   The backward pass is what solves starting in a tunnel:
   the first good fix after coming out is carried back through the tunnel.
3. **Vehicle limits:** estimate how the phone sits in the vehicle,
   then assume it doesn't move sideways or up and down,
   and assert zero velocity at stops found from a still IMU, which resets the drift.
4. **Matching to the track:** the OpenStreetMap track network (`railway=*`)
   reduces a train to one dimension, its position along the track. Buses use the roads.
   A hidden Markov model over the network picks stations from the distance between them,
   dwell times, the barometer, our own Wi-Fi and cell fingerprints, and the taps.
   Network location is only a weak hint, rejected when it's an outlier,
   so a misconfigured station cell can't outvote the rest.
   OpenStreetMap and OpenRailwayMap geometry is only roughly accurate (worse underground),
   so which tracks connect and the order of stations are trusted far more than coordinates.
   Repeated rides refine our own track map, fitting curvature from the gyro, length from the speed,
   and station positions across all rides of a line.
   Item 8 built the path along the track from the MTA's shapes,
   and item 65 takes tracks outside New York from OpenStreetMap.
5. **Rail joints:** jolts that repeat at the speed divided by the rail length (often 12.5 to 25 m)
   give a speed without GNSS.
   The accelerometer at 400 Hz is free and measures the car's jolt directly,
   but it's damped in a pocket or hand.
   Audio catches the higher clack and depends less on how the phone is held, but hears everything else.
   Continuously welded rail has no joints, though switches and expansion joints still give landmarks.
6. **Curves and switches**, all derived from what's stored.
   With the phone's orientation in the car known (from straight track),
   speed `v`, yaw rate `w`, and accelerations `a_lat` and `a_vert` in the car's frame give:
   - centripetal acceleration `v*w`, and radius `v/w`, checked against the map;
   - the car's roll `phi = atan2(v*w, g) - atan2(a_lat, a_vert)`;
   - the track's cant, about the gauge (roughly 1500 mm between rail centers) times `sin(phi)`;
   - the unbalanced lateral acceleration, or cant deficiency, which is what's felt in the car.

   The car body leans outward on its suspension in proportion to the unbalanced acceleration,
   which biases the cant.
   Separate them with repeat rides through one curve at different speeds
   (cant is fixed, deficiency grows with `v^2`),
   or by stopping on a curve, where `phi` is pure cant plus a tiny lean.
   Speeds through a given curve are often similar, so a fit for one curve is ill-conditioned.
   So fit all curves together: one roll coefficient per train type and one cant per curve.
   Speed changes within a pass add leverage.
   Switches show as short S-shaped turns and sideways jerks;
   record which route was taken and at what speed.
   The aim is a database per curve of radius, cant, speeds, and deficiency.
7. **Doors**, checked only while stopped:
   a small pressure step when the car's pressurized air meets the platform;
   in audio, the chime, the door motors, and the change in ventilation noise;
   and a small sway as passengers board.
   This gives the dwell's start and end, and tells a station stop from a signal hold.
8. **Mode classification** (later): from vibration spectra, then audio.
9. **Video** (later): visual odometry as a velocity input;
   localizing from images only for often repeated routes.

## Future: flights

- The same logger, in airplane mode. GNSS only receives and usually keeps working,
  but needs a window seat, with a weak signal and gaps.
  Airliner speed and altitude are within consumer GNSS limits (about 1900 km/h and 18 km).
- The barometer measures cabin pressure (equal to about 1800 to 2400 m), not the aircraft's altitude.
  It shows the climb, descent, and pressurization; GNSS gives the real altitude.
- The motion model is different: free movement in three dimensions, with sideslip,
  no track, and zero velocity only on the ground.
  Runway and taxiway maps are a weak guide at takeoff and landing.
- Turns are coordinated, so the curve math gives the bank angle with near-zero deficiency;
  flag uncoordinated turns and turbulence.
- Ground truth: ADS-B tracks (OpenSky Network, ADS-B Exchange) give the aircraft's own position, altitude, and speed
  about every second. Check each source's terms for historical data.
- Flights are long, so use a power bank, or lower sensor rates if needed.

## Verification

- **Logger:** a report of each stream's rate and gaps, and an hour with the screen off with no dropouts.
- **GNSS:** Doppler speed agrees with speed from position under open sky, and the noise when stationary.
- **Fusion:** remove GNSS from good data and compare against the held-out truth;
  compare station-to-station distances with the map;
  and check that stations are right on rides that start underground.
- **Stops, dwells, and doors:** the rules were tuned and scored on the same 9 rides and about 28 tapped stops,
  some from a single example (the stop 6 s before walking off, from 96 St).
  Score the next few tapped rides as a held-out check before retuning on them,
  and before trusting dwell and door times in any analysis.
