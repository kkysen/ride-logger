package dev.khyber.ride

import android.location.Location
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import android.os.SystemClock
import uniffi.ride_ffi.SmoothedSpeed
import uniffi.ride_ffi.TrackPath
import uniffi.ride_ffi.trackMaxGapNs

/**
 * The current recording's GPS path, for the live map.
 *
 * Only GPS-provider fixes, as in `crates/session/src/track.rs`: fused fixes can be network positions,
 * which can be the wrong station underground.
 * Kept after a recording stops, so the map still shows it, until the next one starts.
 */
object LiveTrack {
    data class Point(
        val elapsedRealtimeNs: Long,
        val timeMs: Long,
        val lat: Double,
        val lon: Double,
        /**
         * The live estimate fusing IMU, GNSS, and stops, if there is one; what the map is colored by.
         * Never the raw GPS speed, which can spike.
         */
        val fusedSpeedMps: Double?,
        val gpsSpeedMps: Double?,
        val gpsSpeedAccuracyMps: Double?,
        val accuracyM: Double?,
        /** True if this fix starts a new segment after a gap (a tunnel), so no line is drawn to it. */
        val startsSegment: Boolean,
        /** The smoothed speed (forward and backward passes over recent input), once smoothing has reached it. */
        val smoothedSpeedMps: Double? = null,
        /** The live fused acceleration along the direction of travel, and the smoothed one, as for speed. */
        val fusedAccelMps2: Double? = null,
        val smoothedAccelMps2: Double? = null,
        /** A past ride's place worked out with no GPS near it, along the track if on a train. */
        val estimated: Boolean = false,
    ) {
        /** What the map is colored by: smoothed if there is one, else live. */
        val speedMps: Double? get() = smoothedSpeedMps ?: fusedSpeedMps
        val accelMps2: Double? get() = smoothedAccelMps2 ?: fusedAccelMps2
    }

    private val _points = MutableStateFlow(PagedList.empty<Point>())
    val points: StateFlow<PagedList<Point>> = _points

    /**
     * The path underground: each leg between stations placed along the subway track, from Rust
     * (`Fusion::recent_track_path`, as a past ride's map joins it); each leg's first point starts a segment.
     */
    private val _underground = MutableStateFlow<List<List<Point>>>(emptyList())
    /** Each leg's points; a leg that didn't change is the same list as before, so drawing can skip it. */
    val underground: StateFlow<List<List<Point>>> = _underground
    /** Each leg's start, and its points. */
    private var legs = emptyList<Pair<Long, List<Point>>>()

    /** Whether a screen is showing any of this now. */
    val watched: Boolean
        get() = _points.subscriptionCount.value > 0 || _underground.subscriptionCount.value > 0

    @Synchronized
    fun reset() {
        _points.value = PagedList.empty()
        legs = emptyList()
        _underground.value = emptyList()
    }

    /**
     * Replaces the legs Rust gives again (by their start) and drops the others in the smoothing window;
     * a leg that ended before it never changes again.
     */
    @Synchronized
    fun applyTrackPath(path: TrackPath) {
        // The wall clock, for the map's times: fusion's are on the `elapsedRealtimeNanos` clock.
        val offsetMs = System.currentTimeMillis() - SystemClock.elapsedRealtimeNanos() / 1_000_000
        val given = path.legs.mapTo(HashSet()) { it.fromNs }
        val kept = legs.filter { it.first < path.from && it.first !in given }
        val fresh = path.legs.map { leg ->
            leg.fromNs to leg.points.mapIndexed { i, p ->
                Point(
                    p.elapsedRealtimeNs, offsetMs + p.elapsedRealtimeNs / 1_000_000, p.lat, p.lon,
                    fusedSpeedMps = null, gpsSpeedMps = null, gpsSpeedAccuracyMps = null, accuracyM = null,
                    startsSegment = i == 0, smoothedSpeedMps = p.speedMps, smoothedAccelMps2 = p.accelMps2,
                )
            }
        }
        // A leg given again with the same points keeps its old list, so the map sees it unchanged.
        val before = legs.associate { it.first to it.second }
        val updated = (kept + fresh.map { (t, p) -> t to (before[t]?.takeIf { it == p } ?: p) }).sortedBy { it.first }
        if (updated.size == legs.size && updated.indices.all { updated[it].second === legs[it].second }) return
        legs = updated
        _underground.value = updated.map { it.second }
    }

    /** Called from the GPS listener; never throws, so the map can't break recording. */
    fun onGpsLocation(location: Location) {
        try {
            add(
                location.elapsedRealtimeNanos,
                location.time,
                location.latitude,
                location.longitude,
                LiveSpeed.estimate.value?.speedMps,
                LiveSpeed.estimate.value?.accelMps2,
                if (location.hasSpeed()) location.speed.toDouble() else null,
                if (location.hasSpeedAccuracy()) location.speedAccuracyMetersPerSecond.toDouble() else null,
                if (location.hasAccuracy()) location.accuracy.toDouble() else null,
            )
        } catch (e: Throwable) {
            Health.report("live track", e)
        }
    }

    /**
     * Replaces recent points' speeds and accelerations with smoothed ones at the same fix times.
     * Smoothing covers only the recent window, so only the points from its start are looked at
     * (fixes are added in time order).
     */
    @Synchronized
    fun applySmoothed(smoothed: List<SmoothedSpeed>) {
        if (smoothed.isEmpty()) return
        val byTime = smoothed.associateBy { it.elapsedRealtimeNs }
        val points = _points.value
        val first = smoothed.minOf { it.elapsedRealtimeNs }
        val from = points.firstIndexAtOrAfter(first) { it.elapsedRealtimeNs }
        val recent = points.subList(from, points.size)
        val updated = recent.map { p ->
            val s = byTime[p.elapsedRealtimeNs]
            if (s == null || (s.speedMps == p.smoothedSpeedMps && s.accelMps2 == p.smoothedAccelMps2)) p
            else p.copy(smoothedSpeedMps = s.speedMps, smoothedAccelMps2 = s.accelMps2)
        }
        val same = updated.indices.firstOrNull { updated[it] !== recent[it] } ?: return
        _points.value = points.replacingFrom(from + same, updated.subList(same, updated.size))
    }

    @Synchronized
    fun add(
        elapsedRealtimeNs: Long,
        timeMs: Long,
        lat: Double,
        lon: Double,
        fusedSpeedMps: Double?,
        fusedAccelMps2: Double?,
        gpsSpeedMps: Double?,
        gpsSpeedAccuracyMps: Double?,
        accuracyM: Double?,
    ) {
        val points = _points.value
        val last = points.lastOrNull()
        if (last != null && elapsedRealtimeNs <= last.elapsedRealtimeNs) return
        val startsSegment = last == null || elapsedRealtimeNs - last.elapsedRealtimeNs > maxGapNs
        _points.value = points + Point(
            elapsedRealtimeNs, timeMs, lat, lon, fusedSpeedMps, gpsSpeedMps, gpsSpeedAccuracyMps, accuracyM, startsSegment,
            fusedAccelMps2 = fusedAccelMps2,
        )
    }

    /** From `crates/session/src/track.rs`, the same rule as `ride map`. */
    internal val maxGapNs by lazy { trackMaxGapNs() }
}
