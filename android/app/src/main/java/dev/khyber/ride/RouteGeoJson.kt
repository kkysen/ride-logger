package dev.khyber.ride

/** Longitudes within half a turn of each other, so a line over the date line doesn't go around the world. */
internal fun unwrapLon(lon: Double, near: Double): Double = lon - 360.0 * Math.round((lon - near) / 360.0)

private fun hex(argb: Int) = "#%06x".format(argb and 0xffffff)

private fun StringBuilder.position(lon: Double, lat: Double) = append('[').append(lon).append(',').append(lat).append(']')

/** Features written straight to text: a long ride's path is too many points to build an object for each. */
private class Features {
    private val out = StringBuilder("""{"type":"FeatureCollection","features":[""")
    private var first = true

    fun add(geometry: String, coordinates: CharSequence, properties: String) {
        if (!first) out.append(',')
        first = false
        out.append("""{"type":"Feature","properties":{""").append(properties)
            .append("""},"geometry":{"type":"""").append(geometry).append("""","coordinates":""")
            .append(coordinates).append("}}")
    }

    fun finish(): String = out.append("]}").toString()
}

/** One line being drawn, its longitudes continuous. */
private class Line {
    private val coordinates = StringBuilder()
    private var count = 0
    private var lon = 0.0
    val isEmpty get() = count == 0

    fun add(p: LiveTrack.Point) {
        lon = if (isEmpty) p.lon else unwrapLon(p.lon, lon)
        coordinates.append(if (isEmpty) '[' else ',').position(lon, p.lat)
        count++
    }

    /** GeoJSON has no lines of one point. */
    fun finish(features: Features, properties: String) {
        if (count >= 2) features.add("LineString", coordinates.append(']'), properties)
        coordinates.clear()
        count = 0
    }
}

internal const val EMPTY_GEOJSON = """{"type":"FeatureCollection","features":[]}"""

/**
 * The lines to the points in `[from, to)`, each from the point before it, by `kind`:
 * the `casing` under each segment, the `speed` lines of one `color` each, and each `gap` between segments.
 */
internal fun routeGeoJson(points: List<LiveTrack.Point>, from: Int, to: Int, color: (Int) -> Int): String {
    val features = Features()
    val casing = Line()
    val speed = Line()
    var speedColor = 0
    fun endSpeed() = speed.finish(features, """"kind":"speed","color":"${hex(speedColor)}"""")
    fun endCasing() = casing.finish(features, """"kind":"casing"""")
    for (i in from..<to) {
        val p = points[i]
        val prev = points.getOrNull(i - 1)
        if (prev == null || p.startsSegment) {
            endSpeed()
            endCasing()
            if (prev != null) {
                Line().apply {
                    add(prev)
                    add(p)
                    finish(features, """"kind":"gap"""")
                }
            }
            casing.add(p)
            continue
        }
        if (casing.isEmpty) casing.add(prev)
        casing.add(p)
        val c = color(i)
        if (speed.isEmpty || c != speedColor) {
            endSpeed()
            speedColor = c
            speed.add(prev)
        }
        speed.add(p)
    }
    endSpeed()
    endCasing()
    return features.finish()
}

/** The GPS fixes alone, one line per segment, for when the path is the fused one. */
internal fun gpsGeoJson(fixes: List<LiveTrack.Point>): String {
    val features = Features()
    val line = Line()
    for (p in fixes) {
        if (p.startsSegment) line.finish(features, "")
        line.add(p)
    }
    line.finish(features, "")
    return features.finish()
}

/** The marks over the path, in drawing order. Android's default map pins can hide whole blocks at this scale. */
internal fun pinsGeoJson(
    start: LiveTrack.Point?,
    taps: List<LiveTrack.Point>,
    last: LiveTrack.Point?,
    selected: LiveTrack.Point?,
): String {
    val features = Features()
    fun dot(p: LiveTrack.Point, radius: Double, color: Int, opacity: Double = 1.0) = features.add(
        "Point", StringBuilder().position(p.lon, p.lat),
        """"radius":$radius,"color":"${hex(color)}","opacity":$opacity""",
    )
    start?.let {
        dot(it, 6.0, 0xffffff)
        dot(it, 4.0, 0x142f52)
    }
    for (p in taps) {
        dot(p, 5.5, 0xffffff)
        dot(p, 3.8, 0xc01857)
    }
    last?.let {
        dot(it, 15.0, 0x2264ee, 0.2)
        dot(it, 8.5, 0xffffff)
        dot(it, 6.0, 0x1462dc)
    }
    selected?.let {
        dot(it, 11.0, 0xffffff)
        dot(it, 9.0, 0x102947)
        dot(it, 5.0, 0xffffff)
    }
    return features.finish()
}

/** How many map sources a path is split over. */
internal const val ROUTE_CHUNKS = 4

/** Smoothing changes the last few minutes, so points this near the end stay in the last chunk. */
private const val CHANGING_POINTS = 512

/**
 * Where each chunk of a path of [size] points ends, and before them all, 0.
 * The map takes in a changed source whole, so the path near its end, which changes with every fix, is in a small one.
 * Each chunk before it is larger and changes that much more rarely,
 * so a ride of any length is a few sources, and a fix costs about the same all ride.
 */
internal fun routeChunkBounds(size: Int): IntArray {
    val settled = maxOf(0, size - CHANGING_POINTS)
    return intArrayOf(0, settled / 32768 * 32768, settled / 4096 * 4096, settled / 512 * 512, size)
}

/** Passes on the GeoJSON of only the chunks of a path that changed since the last call. */
internal class RouteChunks(private val send: (chunk: Int, geoJson: String) -> Unit) {
    private var bounds = IntArray(ROUTE_CHUNKS + 1)
    /** The color of the line to each point, since asking Rust for it costs more than the rest. */
    private var colors = IntArray(0)

    /** Draws [points], of which the first [same] are the same as last time, and drawn in the same colors. */
    fun sync(points: List<LiveTrack.Point>, same: Int, color: (LiveTrack.Point, LiveTrack.Point) -> Int) {
        if (colors.size < points.size) colors = colors.copyOf(maxOf(points.size, colors.size * 2))
        for (i in maxOf(same, 1)..<points.size) {
            if (!points[i].startsSegment) colors[i] = color(points[i - 1], points[i])
        }
        val next = routeChunkBounds(points.size)
        for (chunk in 0..<ROUTE_CHUNKS) {
            val from = next[chunk]
            val to = next[chunk + 1]
            val moved = from != bounds[chunk] || to != bounds[chunk + 1]
            val wasEmpty = bounds[chunk] == bounds[chunk + 1]
            if (from == to && wasEmpty) continue
            if (moved || to > same) send(chunk, routeGeoJson(points, from, to) { colors[it] })
        }
        bounds = next
    }
}

/** A path in legs as one list, and how much of it is the same after a change, by the legs that are the same lists. */
internal class FlatLegs {
    private var drawn = emptyList<List<LiveTrack.Point>>()
    val points = ArrayList<LiveTrack.Point>()

    /** Takes in [legs], returning how many points at the start are the same. */
    fun sync(legs: List<List<LiveTrack.Point>>): Int {
        var leg = 0
        var same = 0
        while (leg < minOf(legs.size, drawn.size) && legs[leg] === drawn[leg]) same += legs[leg++].size
        while (points.size > same) points.removeAt(points.size - 1)
        for (i in leg..<legs.size) points.addAll(legs[i])
        drawn = legs
        return same
    }
}
