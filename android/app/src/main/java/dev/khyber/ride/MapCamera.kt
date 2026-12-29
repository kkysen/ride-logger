package dev.khyber.ride

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.tan

/** The world's width at zoom 0, in dp. */
private const val WORLD_DP = 512.0

/** The map's zoom for following the ride: a few blocks. */
internal const val FOLLOW_ZOOM = 15.0

private const val MAX_FIT_ZOOM = 17.0

/** Web Mercator, from 0 at the north edge to 1 at the south. */
private fun mercatorY(lat: Double): Double =
    0.5 - ln(tan(PI / 4 + Math.toRadians(lat.coerceIn(-85.051129, 85.051129)) / 2)) / (2 * PI)

private fun mercatorLat(y: Double): Double = Math.toDegrees(2 * atan(exp((0.5 - y) * 2 * PI)) - PI / 2)

/**
 * What the map is centered on, north up and flat.
 * Its projection is here, not asked of the native map, so taps, fitting, and following can be tested without one.
 */
internal data class MapCamera(val lat: Double, val lon: Double, val zoom: Double) {
    private val worldDp = WORLD_DP * 2.0.pow(zoom)
    private val y = mercatorY(lat)

    /** A round ground distance at the center latitude that fits the scale bar. */
    fun scale(imperial: Boolean): MapScale {
        val metresPerDp = 40_075_016.686 * cos(Math.toRadians(lat.coerceIn(-85.051129, 85.051129))) / worldDp
        val span = 98 * metresPerDp
        val unit = when {
            !imperial -> 1.0
            span < 1609.344 * 0.2 -> 0.3048
            else -> 1609.344
        }
        val decade = 10.0.pow(floor(log10(span / unit))) * unit
        val metres = when {
            5 * decade <= span -> 5 * decade
            2 * decade <= span -> 2 * decade
            else -> decade
        }
        return MapScale(metres, metres / metresPerDp)
    }

    /** Right of the center, in dp, in the nearest copy of the world. */
    fun rightDp(p: LiveTrack.Point): Double = (unwrapLon(p.lon, lon) - lon) / 360 * worldDp

    /** Below the center, in dp. */
    fun belowDp(p: LiveTrack.Point): Double = (mercatorY(p.lat) - y) * worldDp

    /** Whether a point is in the middle of a map this size, [part] of its width and height. */
    fun shows(p: LiveTrack.Point, widthDp: Double, heightDp: Double, part: Double = 1.0): Boolean =
        abs(rightDp(p)) <= widthDp / 2 * part && abs(belowDp(p)) <= heightDp / 2 * part
}

internal data class MapScale(val metres: Double, val widthDp: Double)

/** The closest view of a whole route on a map this size, with room around it. */
internal fun fitCamera(bounds: RouteBounds, widthDp: Double, heightDp: Double): MapCamera = with(bounds) {
    val inset = minOf(64.0, minOf(widthDp, heightDp) / 4)
    val across = if (east < west) east + 360 - west else east - west
    val top = mercatorY(north)
    val bottom = mercatorY(south)
    val scale = minOf((widthDp - 2 * inset) / (across / 360), (heightDp - 2 * inset) / (bottom - top)) / WORLD_DP
    // A single place has no size to fit.
    val zoom = if (across == 0.0 && bottom == top) FOLLOW_ZOOM else log2(scale).coerceIn(0.0, MAX_FIT_ZOOM)
    MapCamera(mercatorLat((top + bottom) / 2), unwrapLon(west + across / 2, 0.0), zoom)
}

/** What a tap at the center of [tapped] selects: a tap's dot, or else the nearest path's sample. */
internal fun selectionAt(
    tapped: MapCamera,
    paths: List<List<LiveTrack.Point>>,
    taps: List<Pair<TapMark, LiveTrack.Point>>,
): MapSelection? {
    var closest = 18.0
    var hit: MapSelection? = null
    for ((tap, p) in taps) {
        val distance = hypot(tapped.rightDp(p), tapped.belowDp(p))
        if (distance <= closest) {
            closest = distance
            hit = MapSelection(p, tap)
        }
    }
    if (hit != null) return hit
    val test = RouteHitTest(0.0, 0.0, 24.0)
    for (path in paths) {
        var lastLon = 0.0
        for ((i, p) in path.withIndex()) {
            val lon = unwrapLon(p.lon, tapped.lon)
            // A line that passes the far side of the world from the tap would seem to come back through it.
            test.visit(p, tapped.rightDp(p), tapped.belowDp(p), i == 0 || abs(lon - lastLon) > 180)
            lastLon = lon
        }
    }
    return test.result?.let { MapSelection(it) }
}

/** A finger this near (dp) the selected point takes hold of it. */
internal const val GRAB_DP = 32f

/** The sample to start dragging from, including for a time between samples picked on the graph. */
internal fun List<LiveTrack.Point>.indexOfPoint(p: LiveTrack.Point): Int? {
    val ns = p.elapsedRealtimeNs
    val i = firstIndexAtOrAfter(ns) { it.elapsedRealtimeNs }
    val b = getOrNull(i) ?: return null
    if (b == p) return i
    if (pointAt(ns) != p) return null
    return if (ns - this[i - 1].elapsedRealtimeNs < b.elapsedRealtimeNs - ns) i - 1 else i
}

/**
 * The point a selected one at [index] is dragged to by a finger at the center of [finger]: the nearest,
 * but only as far along the path as the finger could mean, so where a path crosses itself or comes back,
 * the point stays on its own pass.
 */
internal fun draggedAlong(path: List<LiveTrack.Point>, index: Int, finger: MapCamera): LiveTrack.Point {
    fun away(p: LiveTrack.Point) = hypot(finger.rightDp(p), finger.belowDp(p))
    var best = path[index]
    var nearest = away(best)
    val reach = nearest * 3 + 40
    for (step in listOf(-1, 1)) {
        var along = 0.0
        var i = index
        while (true) {
            val a = path[i]
            val b = path.getOrNull(i + step) ?: break
            val later = if (step > 0) b else a
            if (later.startsSegment) break
            along += hypot(finger.rightDp(b) - finger.rightDp(a), finger.belowDp(b) - finger.belowDp(a))
            if (along > reach) break
            i += step
            val d = away(b)
            if (d < nearest) {
                nearest = d
                best = b
            }
        }
    }
    return best
}
