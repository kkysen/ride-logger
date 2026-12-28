package dev.khyber.ride

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToLong

internal const val MINUTE_NS = 60_000_000_000L

// Live and smoothed samples normally come about once a second.
// Leave a break after five missed seconds instead of drawing an invented ramp across the gap.
private const val GAP_NS = 5_000_000_000L

/** A visible interval in elapsed realtime, independent of the display's time zone. */
internal data class GraphRange(val start: Long, val end: Long) {
    val span get() = end - start

    fun fraction(ns: Long) = (ns - start).toDouble() / span

    fun timeAt(fraction: Double) = start + (span * fraction.coerceIn(0.0, 1.0)).roundToLong()

    /** Keep a panned or inspected interval still as new samples arrive. Null follows the newest sample. */
    fun showing(duration: Long, through: Long?): GraphRange {
        val length = duration.coerceIn(1, span)
        val until = (through ?: end).coerceIn(start + length, end)
        return GraphRange(until - length, until)
    }

    /** Pinching around [anchor] preserves its time. A drag to the right reveals earlier samples. */
    fun transform(ride: GraphRange, anchor: Double, pan: Double, zoom: Double): GraphRange {
        val length = (span / zoom).roundToLong().coerceIn(minOf(MINUTE_NS / 2, ride.span), ride.span)
        val center = anchor.coerceIn(0.0, 1.0)
        return ride.showing(length, timeAt(center) + ((1 - center - pan) * length).roundToLong())
    }

    fun samplesIn(samples: List<LiveSeries.Sample>): List<LiveSeries.Sample> =
        samples.subList(
            samples.firstIndexAtOrAfter(start) { it.elapsedRealtimeNs },
            samples.firstIndexAtOrAfter(end + 1) { it.elapsedRealtimeNs },
        )
}

/** Don't report the speed at one end of a gap as if it were measured in the middle. */
internal fun List<LiveSeries.Sample>.sampleNear(ns: Long): LiveSeries.Sample? {
    val index = firstIndexAtOrAfter(ns) { it.elapsedRealtimeNs }
    val before = getOrNull(index - 1)
    val after = getOrNull(index)
    val nearest = when {
        before == null -> after
        after == null -> before
        ns - before.elapsedRealtimeNs <= after.elapsedRealtimeNs - ns -> before
        else -> after
    }
    return nearest?.takeIf { abs(it.elapsedRealtimeNs - ns) <= GAP_NS / 2 }
}

/** A distant tap on an hours-long graph must not pull the cursor minutes away from the finger. */
internal fun inspectTime(
    ns: Long,
    samples: List<LiveSeries.Sample>,
    taps: List<TapMark>,
    snapNs: Long,
): Long {
    val tap = taps.minByOrNull { abs(it.ns - ns) }
    if (tap != null && abs(tap.ns - ns) <= minOf(snapNs, GAP_NS)) return tap.ns
    return samples.sampleNear(ns)?.elapsedRealtimeNs ?: ns
}

internal data class PlotPoint(val ns: Long, val value: Double, val startsLine: Boolean)

/**
 * Retain both extrema of each pixel column in time order, and the endpoints of each continuous line.
 * Detect gaps before reducing the samples. A pixel in a long ride can itself cover many seconds.
 */
internal fun envelope(
    samples: List<LiveSeries.Sample>,
    value: (LiveSeries.Sample) -> Double,
    range: GraphRange,
    columns: Int,
): List<PlotPoint> {
    val out = ArrayList<PlotPoint>()
    var first = -1
    var last = -1
    var low = -1
    var high = -1
    var column = -1
    var written = -1
    fun append(i: Int) {
        if (i <= written) return
        val sample = samples[i]
        out.add(PlotPoint(sample.elapsedRealtimeNs, value(sample), i == first))
        written = i
    }
    fun flush() {
        append(minOf(low, high))
        append(maxOf(low, high))
    }
    fun finish() {
        flush()
        append(last)
        first = -1
    }
    for (i in samples.indices) {
        val sample = samples[i]
        val v = value(sample)
        if (!v.isFinite()) {
            finish()
            continue
        }
        val t = sample.elapsedRealtimeNs
        if (first >= 0 && t - samples[last].elapsedRealtimeNs > GAP_NS) finish()
        val px = (range.fraction(t) * columns).toInt()
        if (first < 0 || column != px) {
            if (first < 0) {
                first = i
                append(i)
            } else {
                flush()
            }
            low = i
            high = i
            column = px
        } else {
            if (v < value(samples[low])) low = i
            if (v > value(samples[high])) high = i
        }
        last = i
    }
    finish()
    return out
}

/** Whole multiples of 1, 2, or 5 times a power of ten. Braking and acceleration use the same scale. */
internal data class GraphScale(val step: Double, val steps: Int, val signed: Boolean) {
    val bottom = if (signed) -steps else 0
    val top = steps * step
    fun fraction(value: Double) = if (signed) (1 - value / top) / 2 else 1 - value / top
}

internal fun graphScale(points: List<PlotPoint>, signed: Boolean, intervals: Int): GraphScale {
    val extent = (points.maxOfOrNull { abs(it.value) } ?: 0.0).coerceAtLeast(if (signed) 0.5 else 1.0)
    val raw = extent / (if (signed) intervals / 2 else intervals).coerceAtLeast(1)
    val p = 10.0.pow(floor(log10(raw)))
    val step = when {
        raw <= p -> p
        raw <= p * 2 -> p * 2
        raw <= p * 5 -> p * 5
        else -> p * 10
    }
    return GraphScale(step, ceil(extent / step).toInt(), signed)
}
