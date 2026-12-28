package dev.khyber.ride

import android.content.Context
import android.location.Location
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import uniffi.ride_ffi.Estimate
import uniffi.ride_ffi.Fusion
import uniffi.ride_ffi.GnssStats
import uniffi.ride_ffi.RideStatus
import uniffi.ride_ffi.settleNs
import uniffi.ride_ffi.smoothEveryNs

/**
 * Runs the Rust fusion (`crates/fusion/src/fusion.rs`, the same code offline tools replay) on its own thread
 * during a recording: IMU, GPS fixes, raw GNSS, and navigation messages go in as Android delivers them,
 * and the live estimate, raw GNSS progress, and the smoothed recent track (re-run in Rust every [smoothEveryNs]) come out.
 * Recording doesn't depend on it: if the Rust library fails, [error] says why and there's no live speed.
 */
object LiveSpeed {
    private val _estimate = MutableStateFlow<Estimate?>(null)
    val estimate: StateFlow<Estimate?> = _estimate
    private val _gnss = MutableStateFlow<GnssStats?>(null)
    val gnss: StateFlow<GnssStats?> = _gnss
    private val _status = MutableStateFlow<RideStatus?>(null)
    val status: StateFlow<RideStatus?> = _status
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error

    @Volatile
    private var current: Recording? = null

    /** Also used by the rail and transit downloads, even if the live estimate failed. */
    val position: StateFlow<Pair<Double, Double>?>? get() = current?.position
    val lastPosition: Pair<Double, Double>? get() = position?.value

    @Synchronized
    internal fun start(context: Context, createFusion: () -> Fusion = ::Fusion) {
        if (current != null) return
        _error.value = null
        val recording = Recording(context.applicationContext)
        current = recording
        recording.start(createFusion)
    }

    @Synchronized
    fun stop() {
        val recording = current ?: return
        current = null
        clearReadings()
        recording.stop()
    }

    private fun clearReadings() {
        _estimate.value = null
        _gnss.value = null
        _status.value = null
    }

    /**
     * Every queued input and timer belongs to one recording.
     * A Rust call can finish after stop, even after the next start.
     * Only publishing its result takes the lock shared with start and stop.
     */
    private class Recording(context: Context) {
        private val thread = HandlerThread("live-speed").apply { start() }
        private val handler = Handler(thread.looper)
        private var fusion: Fusion? = null
        private val reminder = StayReminder(context)
        private var lateInputs = 0uL
        private var smoothMs = 0L
        private var smoothTakenMs = 0L

        val position = MutableStateFlow<Pair<Double, Double>?>(null)

        fun start(createFusion: () -> Fusion) {
            handler.post {
                safely {
                    val f = createFusion()
                    fusion = f
                    // The time of day determines which lines run.
                    f.onClock(SystemClock.elapsedRealtimeNanos(), System.currentTimeMillis())
                    smoothMs = smoothEveryNs() / 1_000_000
                    handler.post(::publish)
                    handler.postDelayed(::smooth, smoothMs)
                }
            }
        }

        fun stop() {
            handler.removeCallbacksAndMessages(null)
            // Close on the worker after any pending Rust call, even if that call failed.
            handler.post {
                close()
                thread.quit()
            }
            reminder.cancel()
        }

        private fun close() {
            Health.guard("stop live speed") { fusion?.close() }
            fusion = null
        }

        private inline fun ifCurrent(block: () -> Unit) = synchronized(LiveSpeed) {
            if (current === this) block()
        }

        private inline fun safely(block: () -> Unit) {
            if (current !== this || _error.value != null) return
            try {
                block()
            } catch (e: Throwable) {
                Log.e("RideLogger", "live speed failed", e)
                ifCurrent {
                    _error.value = "Live speed failed (recording still works):\n${Log.getStackTraceString(e)}"
                    clearReadings()
                }
                close()
            }
        }

        fun post(input: (Fusion) -> Unit) {
            if (current !== this || _error.value != null) return
            handler.post { safely { fusion?.let(input) } }
        }

        private fun publish(): Unit = safely {
            val f = fusion ?: return@safely
            val now = SystemClock.elapsedRealtimeNanos()
            val estimate = f.estimate(now)
            val gnss = f.gnssStats()
            val status = f.status()
            val late = f.lateInputs()
            ifCurrent {
                _estimate.value = estimate
                LiveSeries.addLive(now, estimate.speedMps, estimate.accelMps2)
                _gnss.value = gnss
                _status.value = status
                reminder.check(status.stayingS)
                // These went into the live forward pass out of time order, so live differs from a replay there.
                if (late > lateInputs) {
                    val ms = settleNs() / 1_000_000
                    Health.report("live speed", IllegalStateException("$late inputs so far arrived over $ms ms late"))
                }
                lateInputs = late
            }
            val watched = _estimate.subscriptionCount.value > 0
            handler.postDelayed(::publish, if (watched) PUBLISH_MS else UNWATCHED_PUBLISH_MS)
        }

        private fun smooth(): Unit = safely {
            val f = fusion ?: return@safely
            val now = SystemClock.elapsedRealtime()
            // When the screen is off, keep up with Rust's window without redrawing every second.
            if (LiveTrack.watched || LiveSeries.watched || now - smoothTakenMs >= UNWATCHED_SMOOTH_MS) {
                smoothTakenMs = now
                val changes = f.smoothedChanges()
                val stops = f.stopsSince(LiveSeries.stopsSettled)
                val timeline = f.timelineSince(LiveSeries.timelineSettled)
                val track = f.trackPath()
                ifCurrent {
                    LiveTrack.applySmoothed(changes)
                    LiveSeries.applySmoothed(changes)
                    LiveSeries.applyStops(stops)
                    LiveSeries.applyTimeline(timeline)
                    LiveTrack.applyTrackPath(track)
                }
            }
            handler.postDelayed(::smooth, smoothMs)
        }
    }

    /** A batch of one sensor's samples, from its recorder's thread. Rust decides what to use. */
    fun onSensorSamples(type: Int, timestampsNs: List<Long>, valuesPerSample: Int, values: List<Float>) {
        current?.post { it.onSensorSamples(type, timestampsNs, valuesPerSample.toUInt(), values) }
    }

    /** GPS-provider fixes only: fused fixes may mix in network location, which can be wrong underground. */
    fun onGpsLocation(location: Location) {
        val recording = current ?: return
        val t = location.elapsedRealtimeNanos
        val lat = location.latitude
        val lon = location.longitude
        recording.position.value = lat to lon
        val altitude = if (location.hasAltitude()) location.altitude else null
        val accuracy = if (location.hasAccuracy()) location.accuracy.toDouble() else null
        val speed = if (location.hasSpeed()) location.speed.toDouble() else null
        val speedAccuracy = if (location.hasSpeedAccuracy()) location.speedAccuracyMetersPerSecond.toDouble() else null
        recording.post { it.onFix(t, lat, lon, altitude, accuracy, speed, speedAccuracy) }
    }

    /** An encoded `GnssMeasurementsEvent`, as recorded. */
    fun onGnssMeasurements(receivedNs: Long, encoded: ByteArray) {
        current?.post { it.onGnssMeasurements(receivedNs, encoded) }
    }

    /** An encoded `GnssNavigationMessage`, as recorded. */
    fun onNavigationMessage(encoded: ByteArray) {
        current?.post { it.onNavigationMessage(encoded) }
    }

    /** A Wi-Fi scan's SSIDs, at its recorded time: Rust tells from them when the phone is in the subway. */
    fun onWifiScan(tNs: Long, ssids: List<String>) {
        current?.post { it.onWifiScan(tNs, ssids) }
    }

    /** Android's own (fused) location, at its recorded time [tNs]: Rust names the station from it underground. */
    fun onNetworkFix(tNs: Long, location: Location) {
        val recording = current ?: return
        val lat = location.latitude
        val lon = location.longitude
        recording.position.value = lat to lon
        val accuracy = if (location.hasAccuracy()) location.accuracy.toDouble() else null
        recording.post { it.onNetworkFix(tNs, lat, lon, accuracy) }
    }

    /** A Bluetooth advertisement at its own time: Rust finds the rider's subway car from the cars' beacons. */
    fun onBle(tNs: Long, data: ByteArray, rssi: Int) {
        current?.post { it.onBle(tNs, data, rssi) }
    }

    /** A GTFS-realtime feed's response, at its recorded time: Rust finds the train's route from it. */
    fun onTransit(tNs: Long, requestUnixMs: Long, body: ByteArray) {
        current?.post { it.onTransit(tNs, requestUnixMs, body) }
    }

    /** The registered LTE cell, at its recorded time: Rust names the station from it. */
    fun onCell(tNs: Long, cellId: Long?) {
        current?.post { it.onCell(tNs, cellId) }
    }

    /** One microphone read (little-endian, 32-bit float if [pcmFloat] else 16-bit): Rust hears door cycles in it, which mean the train is standing. */
    fun onAudio(
        tNs: Long,
        sampleRateHz: Int,
        channels: Int,
        firstFrame: Long,
        pcm: ByteArray,
        pcmFloat: Boolean,
        timestampFrames: List<Long>,
        timestampNs: List<Long>,
    ) {
        current?.post {
            it.onAudio(tNs, sampleRateHz.toUInt(), channels.toUInt(), firstFrame, pcm, pcmFloat, timestampFrames, timestampNs)
        }
    }

    /** A downloaded orbit file ([OrbitFetcher]); a bad one is reported and live speed carries on without it. */
    fun addOrbitFile(path: String) {
        current?.post { f -> Health.guard("orbit file") { f.addOrbitFile(path) } }
    }

    /** Every orbit file already in a session's `orbits/`, e.g. after a restart. */
    fun addSessionOrbits(sessionDir: String) {
        current?.post { f -> Health.guard("session orbits") { f.addSessionOrbits(sessionDir) } }
    }

    private const val PUBLISH_MS = 500L

    /** With no screen showing it: as often as the graph keeps a live sample, and GPS fixes come. */
    private const val UNWATCHED_PUBLISH_MS = 1_000L

    /** Well within Rust's 10 minute window, since what leaves it isn't given again. */
    private const val UNWATCHED_SMOOTH_MS = 15_000L
}
