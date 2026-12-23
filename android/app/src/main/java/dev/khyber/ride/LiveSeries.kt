package dev.khyber.ride

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import uniffi.ride_ffi.LiveStop
import uniffi.ride_ffi.SmoothedSpeed
import uniffi.ride_ffi.StopsDelta
import uniffi.ride_ffi.TimelineDelta
import uniffi.ride_ffi.TimelineSegment

/**
 * The current recording's speed and acceleration over time, for the live graph, underground too
 * (the map only has GPS fixes): the smoothed values where smoothing has reached, else the live estimate.
 * Kept after a recording stops, like [LiveTrack], until the next one starts.
 */
object LiveSeries {
    data class Sample(val elapsedRealtimeNs: Long, val speedMps: Double, val accelMps2: Double)

    /** At most one live sample this often; smoothed ones come about once a second anyway. */
    private const val LIVE_EVERY_NS = 1_000_000_000L

    /** How many of [samples] are smoothed; the rest are live ones after them. */
    private var smoothed = 0
    private var lastLiveNs: Long? = null

    /** In time order: the smoothed values up to the latest one, then the live ones after it. */
    private val _samples = MutableStateFlow(PagedList.empty<Sample>())
    val samples: StateFlow<PagedList<Sample>> = _samples
    private val stopsCopy = SettledList<LiveStop>()
    private val timelineCopy = SettledList<TimelineSegment>()
    private val _stops = MutableStateFlow<List<LiveStop>>(emptyList())
    val stops: StateFlow<List<LiveStop>> = _stops
    private val _timeline = MutableStateFlow<List<TimelineSegment>>(emptyList())
    val timeline: StateFlow<List<TimelineSegment>> = _timeline

    @Synchronized
    fun reset() {
        smoothed = 0
        lastLiveNs = null
        stopsCopy.clear()
        timelineCopy.clear()
        _samples.value = PagedList.empty()
        _stops.value = emptyList()
        _timeline.value = emptyList()
    }

    @Synchronized
    fun addLive(elapsedRealtimeNs: Long, speedMps: Double, accelMps2: Double) {
        if (lastLiveNs?.let { elapsedRealtimeNs - it < LIVE_EVERY_NS } == true) return
        lastLiveNs = elapsedRealtimeNs
        val samples = _samples.value
        if (samples.isNotEmpty() && elapsedRealtimeNs <= samples.last().elapsedRealtimeNs) return
        _samples.value = samples + Sample(elapsedRealtimeNs, speedMps, accelMps2)
    }

    /** Puts in smoothed [values], in time order, replacing any at the same times; costs only the ride since the first. */
    @Synchronized
    fun applySmoothed(values: List<SmoothedSpeed>) {
        if (values.isEmpty()) return
        val samples = _samples.value
        val from = samples.subList(0, smoothed).firstIndexAtOrAfter(values.first().elapsedRealtimeNs) { it.elapsedRealtimeNs }
        val tail = ArrayList<Sample>(values.size + samples.size - from)
        var i = from
        for (v in values) {
            while (i < smoothed && samples[i].elapsedRealtimeNs < v.elapsedRealtimeNs) tail.add(samples[i++])
            if (i < smoothed && samples[i].elapsedRealtimeNs == v.elapsedRealtimeNs) i++
            tail.add(Sample(v.elapsedRealtimeNs, v.speedMps, v.accelMps2))
        }
        while (i < smoothed) tail.add(samples[i++])
        smoothed = from + tail.size
        while (i < samples.size && samples[i].elapsedRealtimeNs <= tail.last().elapsedRealtimeNs) i++
        while (i < samples.size) tail.add(samples[i++])
        _samples.value = samples.replacingFrom(from, tail)
    }

    /** Whether a screen is showing any of this now. */
    val watched: Boolean
        get() = _samples.subscriptionCount.value > 0 || _stops.subscriptionCount.value > 0 || _timeline.subscriptionCount.value > 0

    /** How many stops are settled in the copy here: what to ask `Fusion.stopsSince` from. */
    val stopsSettled: UInt
        @Synchronized get() = stopsCopy.settled

    /** How many timeline segments are settled in the copy here: what to ask `Fusion.timelineSince` from. */
    val timelineSettled: UInt
        @Synchronized get() = timelineCopy.settled

    @Synchronized
    fun applyStops(d: StopsDelta) {
        if (stopsCopy.apply(d.from, d.settled, d.items)) _stops.value = stopsCopy.snapshot()
    }

    @Synchronized
    fun applyTimeline(d: TimelineDelta) {
        if (timelineCopy.apply(d.from, d.settled, d.items)) _timeline.value = timelineCopy.snapshot()
    }
}
