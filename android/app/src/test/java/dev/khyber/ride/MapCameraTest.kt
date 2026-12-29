package dev.khyber.ride

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MapCameraTest {
    private fun point(ns: Long, lat: Double, lon: Double, starts: Boolean = false) =
        LiveTrack.Point(ns, ns / 1_000_000, lat, lon, null, null, null, null, starts)

    @Test
    fun theWholeRouteFitsWithRoomAroundIt() {
        val ends = listOf(point(1, 40.6, -74.1), point(2, 40.9, -73.8))
        val camera = fitCamera(routeBounds(listOf(ends))!!, 393.0, 700.0)
        for (p in ends) assertTrue(camera.shows(p, 393.0 - 127, 700.0 - 127))
        assertEquals(265.0 / 2, camera.rightDp(ends[1]), 0.5)
        assertEquals(-camera.belowDp(ends[0]), camera.belowDp(ends[1]), 1e-6)
    }

    @Test
    fun fittingAFlightOverTheDateLineIsCloseToBothEnds() {
        val ends = listOf(point(1, 35.0, 140.0), point(2, 37.0, -122.0))
        val camera = fitCamera(routeBounds(listOf(ends))!!, 400.0, 400.0)
        assertEquals(-171.0, camera.lon, 1e-9)
        for (p in ends) assertTrue(camera.shows(p, 400.0, 400.0))
    }

    @Test
    fun aSinglePlaceAndAShortWalkAreNotZoomedInAllTheWay() {
        assertEquals(MapCamera(40.0, -74.0, FOLLOW_ZOOM).zoom, fitCamera(RouteBounds(40.0, -74.0, 40.0, -74.0), 400.0, 400.0).zoom, 0.0)
        assertEquals(17.0, fitCamera(RouteBounds(40.00001, -74.0, 40.0, -74.0), 400.0, 400.0).zoom, 0.0)
    }

    @Test
    fun followingPansOnlyNearTheEdge() {
        val camera = MapCamera(40.0, -74.0, FOLLOW_ZOOM)
        val near = point(1, 40.0, -74.0 + 360 * 100 / (512.0 * 32768))
        assertEquals(100.0, camera.rightDp(near), 1e-6)
        assertTrue(camera.shows(near, 400.0, 400.0, 0.6))
        assertFalse(camera.shows(near, 300.0, 400.0, 0.6))
    }

    @Test
    fun aTapPrefersATapsDotThenTheNearestPath() {
        val path = listOf(point(1, 40.0, -74.0), point(2, 40.0, -73.99))
        val tap = TapMark(5, 5, "Boarded") to point(3, 40.0002, -73.995)
        val at = MapCamera(40.0, -73.994, FOLLOW_ZOOM)
        assertEquals(MapSelection(path[1]), selectionAt(at, listOf(path), emptyList()))
        assertEquals(MapSelection(tap.second, tap.first), selectionAt(MapCamera(40.0, -73.995, FOLLOW_ZOOM), listOf(path), listOf(tap)))
        assertNull(selectionAt(MapCamera(40.01, -73.995, FOLLOW_ZOOM), listOf(path), listOf(tap)))
    }

    @Test
    fun draggingStaysOnThePassTheFingerIsOn() {
        // East, then back west 30 m north of it.
        val out = List(50) { point(it + 1L, 40.0, -74.0 + it * 0.0002) }
        val back = List(50) { point(it + 51L, 40.0003, -73.9902 - it * 0.0002) }
        val path = out + back
        val zoom = 15.0
        fun drag(from: Int, lat: Double, lon: Double) = path.indexOfPoint(draggedAlong(path, from, MapCamera(lat, lon, zoom)))
        assertEquals(13, drag(10, 40.00005, -74.0 + 13 * 0.0002))
        // Nearer the way back by now, but the point came from the way out.
        assertEquals(13, drag(10, 40.0002, -74.0 + 13 * 0.0002))
        // Around the end, it goes over to the way back.
        assertEquals(52, drag(48, 40.0003, -73.9902 - 2 * 0.0002))
        assertEquals(10, drag(10, 40.0, -74.0 + 10 * 0.0002))
    }

    @Test
    fun draggingCannotJumpAcrossAMissingSectionInEitherDirection() {
        val path = List(6) { point(it.toLong(), 40.0, -74.0 + it * 0.0001, starts = it == 3) }
        fun drag(from: Int, to: Int) = draggedAlong(path, from, MapCamera(40.0, path[to].lon, FOLLOW_ZOOM))
        assertEquals(path[2], drag(1, 4))
        assertEquals(path[3], drag(4, 1))
        assertEquals(path[5], drag(3, 5))
    }

    @Test
    fun gapsAreNotTappableButALineOverTheDateLineIs() {
        val gap = listOf(point(1, 40.0, -74.0), point(2, 40.0, -73.99, starts = true))
        assertNull(selectionAt(MapCamera(40.0, -73.995, FOLLOW_ZOOM), listOf(gap), emptyList()))
        val crossing = listOf(point(1, 0.0, 179.99), point(2, 0.0, -179.99))
        assertEquals(MapSelection(crossing[1]), selectionAt(MapCamera(0.0, -179.995, 12.0), listOf(crossing), emptyList()))
        // On the far side of the world, the same line isn't under the tap.
        assertNull(selectionAt(MapCamera(0.0, 0.0, 12.0), listOf(crossing), emptyList()))
    }
}
