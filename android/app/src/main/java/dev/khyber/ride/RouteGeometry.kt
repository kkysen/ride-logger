package dev.khyber.ride

/** The track can advance underground while the GPS path stands still. */
internal fun latestPoint(points: List<LiveTrack.Point>, legs: List<List<LiveTrack.Point>>): LiveTrack.Point? {
    var last = points.lastOrNull()
    for (leg in legs) {
        val end = leg.lastOrNull() ?: continue
        if (last == null || last.elapsedRealtimeNs < end.elapsedRealtimeNs) last = end
    }
    return last
}

/** The smallest longitude interval including all fixes may cross 180°, especially on a flight. */
internal data class RouteBounds(val north: Double, val east: Double, val south: Double, val west: Double)

internal fun routeBounds(paths: List<List<LiveTrack.Point>>): RouteBounds? {
    val lons = DoubleArray(paths.sumOf { it.size })
    if (lons.isEmpty()) return null
    var north = -90.0
    var south = 90.0
    var i = 0
    for (path in paths) for (p in path) {
        north = maxOf(north, p.lat)
        south = minOf(south, p.lat)
        lons[i++] = p.lon
    }
    lons.sort()
    var west = lons.first()
    var east = lons.last()
    var gap = west + 360.0 - east
    for (j in 1 until lons.size) {
        val here = lons[j] - lons[j - 1]
        if (here > gap) {
            gap = here
            west = lons[j]
            east = lons[j - 1]
        }
    }
    return RouteBounds(north, east, south, west)
}

/**
 * Hits the visible stroke between sparse fixes, returning the closer real sample for its measurements.
 * Reuse one search for all the GPS and underground paths so their distances compete on equal terms.
 */
internal class RouteHitTest(private val x: Double, private val y: Double, radius: Double) {
    private var best = radius * radius
    private var lastX = 0.0
    private var lastY = 0.0
    private var last: LiveTrack.Point? = null
    var result: LiveTrack.Point? = null
        private set

    fun visit(p: LiveTrack.Point, px: Double, py: Double, first: Boolean) {
        val prev = last
        val dx = px - lastX
        val dy = py - lastY
        val length2 = dx * dx + dy * dy
        val t = if (first || prev == null || p.startsSegment || length2 == 0.0) 1.0 else {
            (((x - lastX) * dx + (y - lastY) * dy) / length2).coerceIn(0.0, 1.0)
        }
        val ex = x - (lastX + t * dx)
        val ey = y - (lastY + t * dy)
        val d2 = ex * ex + ey * ey
        if (d2 <= best) {
            best = d2
            result = if (t < 0.5) prev else p
        }
        lastX = px
        lastY = py
        last = p
    }
}
