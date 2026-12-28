package dev.khyber.ride

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteGeoJsonTest {
    private fun point(i: Int, lon: Double = i * 0.001, starts: Boolean = i == 0) =
        LiveTrack.Point(i * 1_000_000_000L, i * 1000L, 40.0, lon, null, null, null, null, starts)

    private fun features(geoJson: String, kind: String? = null): List<JsonObject> =
        JsonParser.parseString(geoJson).asJsonObject.getAsJsonArray("features").map { it.asJsonObject }
            .filter { kind == null || it.getAsJsonObject("properties").get("kind").asString == kind }

    private fun JsonObject.lons() =
        getAsJsonObject("geometry").getAsJsonArray("coordinates").map { it.asJsonArray[0].asDouble }

    @Test
    fun linesMeetWhereTheColorChangesAndGapsAreDrawnApart() {
        val points = List(6) { point(it, it.toDouble(), it == 0 || it == 4) }
        val geoJson = routeGeoJson(points, 0, 6) { if (it <= 2) 0xff112233.toInt() else 0xff000001.toInt() }
        assertEquals(listOf(listOf(0.0, 1.0, 2.0), listOf(2.0, 3.0), listOf(4.0, 5.0)), features(geoJson, "speed").map { it.lons() })
        assertEquals(
            listOf("#112233", "#000001", "#000001"),
            features(geoJson, "speed").map { it.getAsJsonObject("properties").get("color").asString },
        )
        assertEquals(listOf(listOf(0.0, 1.0, 2.0, 3.0), listOf(4.0, 5.0)), features(geoJson, "casing").map { it.lons() })
        assertEquals(listOf(listOf(3.0, 4.0)), features(geoJson, "gap").map { it.lons() })
    }

    @Test
    fun aLineOverTheDateLineGoesTheShortWay() {
        val points = listOf(point(0, 179.0), point(1, -179.0), point(2, -178.0))
        assertEquals(listOf(179.0, 181.0, 182.0), features(routeGeoJson(points, 0, 3) { 0 }, "speed").single().lons())
        assertEquals(listOf(179.0, 181.0, 182.0), features(gpsGeoJson(points)).single().lons())
    }

    @Test
    fun aSingleFixIsNoLine() {
        assertEquals(EMPTY_GEOJSON, routeGeoJson(listOf(point(0)), 0, 1) { 0 })
        assertEquals(EMPTY_GEOJSON, routeGeoJson(emptyList(), 0, 0) { 0 })
        assertEquals(EMPTY_GEOJSON, gpsGeoJson(listOf(point(0), point(1, starts = true))))
    }

    @Test
    fun chunksCoverThePathOnce() {
        for (size in listOf(0, 1, 511, 1024, 5000, 40_000, 100_000)) {
            val bounds = routeChunkBounds(size)
            assertEquals(ROUTE_CHUNKS + 1, bounds.size)
            assertEquals(0, bounds.first())
            assertEquals(size, bounds.last())
            assertEquals(bounds.sorted(), bounds.toList())
        }
    }

    /** What the map would show after every change is what drawing the whole path at once shows, and most fixes send little. */
    @Test
    fun aLongRideSendsOnlyWhatChanged() {
        val drawn = Array(ROUTE_CHUNKS) { EMPTY_GEOJSON }
        var sent = 0L
        var colored = 0
        val chunks = RouteChunks { chunk, geoJson ->
            drawn[chunk] = geoJson
            sent += geoJson.length
        }
        var points = PagedList.empty<LiveTrack.Point>()
        val color = { _: LiveTrack.Point, _: LiveTrack.Point -> colored++; 0 }
        val rides = 20_000
        for (i in 0..<rides step 10) {
            val next = points.replacingFrom(points.size, List(10) { point(i + it) })
            chunks.sync(next, next.commonPrefix(points), color)
            points = next
        }
        fun edges() = drawn.sumOf { d -> features(d, "speed").sumOf { it.lons().size - 1 } }
        assertEquals(rides - 1, edges())
        assertEquals(rides - 1, colored)
        val whole = routeGeoJson(points, 0, points.size) { 0 }.length
        assertTrue("$sent against $whole", sent / (rides / 10) < whole / 8)

        // Smoothing the last few minutes again redraws only the end.
        val before = drawn.toList()
        val smoothed = points.replacingFrom(rides - 300, points.subList(rides - 300, rides).map { it.copy(lat = 41.0) })
        chunks.sync(smoothed, smoothed.commonPrefix(points), color)
        assertEquals(before.dropLast(1), drawn.dropLast(1))
        assertTrue("41.0" in drawn.last())

        // A new recording leaves nothing of the last.
        chunks.sync(smoothed.subList(0, 3), 0, color)
        assertEquals(2, edges())
    }

    @Test
    fun onlyLegsFromTheFirstChangedOneAreTakenAgain() {
        val flat = FlatLegs()
        val a = listOf(point(0), point(1))
        val b = listOf(point(2, starts = true), point(3))
        assertEquals(0, flat.sync(listOf(a, b)))
        assertEquals(4, flat.sync(listOf(a, b, listOf(point(4, starts = true)))))
        assertEquals(2, flat.sync(listOf(a, listOf(point(5, starts = true)))))
        assertEquals(a + point(5, starts = true), flat.points)
        assertEquals(2, flat.sync(listOf(a)))
        assertEquals(a, flat.points)
    }

    @Test
    fun pinsAreDrawnWithTheSelectionOnTop() {
        val pins = features(pinsGeoJson(point(0), listOf(point(1)), point(2), point(3)))
        val lons = pins.map { it.getAsJsonObject("geometry").getAsJsonArray("coordinates")[0].asDouble }
        assertEquals(listOf(0.0, 0.0, 0.001, 0.001, 0.002, 0.002, 0.002, 0.003, 0.003, 0.003), lons)
        assertEquals(EMPTY_GEOJSON, pinsGeoJson(null, emptyList(), null, null))
    }
}
