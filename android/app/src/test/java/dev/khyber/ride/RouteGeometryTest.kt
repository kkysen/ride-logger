package dev.khyber.ride

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RouteGeometryTest {
    private fun point(ns: Long, lat: Double = 0.0, lon: Double = 0.0, starts: Boolean = false) =
        LiveTrack.Point(ns, ns / 1_000_000, lat, lon, null, null, null, null, starts)

    @Test
    fun latestMayBeInAnEarlierUndergroundLeg() {
        val gps = point(5)
        val latest = point(10)
        val legs = listOf(listOf(point(1), latest), listOf(point(9)), emptyList())
        assertEquals(latest, latestPoint(listOf(gps), legs))
        assertEquals(gps, latestPoint(listOf(gps), listOf(emptyList())))
        assertNull(latestPoint(emptyList(), emptyList()))
    }

    @Test
    fun graphSelectionFollowsTheDrawnLineAndKeepsItsTime() {
        val a = point(0, 40.0, 179.99).copy(smoothedSpeedMps = 5.0, gpsSpeedMps = 4.8)
        val b = point(2_000_000_000, 40.04, -179.99).copy(smoothedSpeedMps = 9.0, estimated = true)
        val path = listOf(a, b)
        val p = path.pointAt(500_000_000)!!
        assertEquals(500_000_000L, p.elapsedRealtimeNs)
        assertEquals(500L, p.timeMs)
        assertEquals(40.01, p.lat, 1e-9)
        assertEquals(179.995, p.lon, 1e-9)
        assertEquals(6.0, p.speedMps!!, 1e-9)
        assertEquals(true, p.estimated)
        assertNull(p.gpsSpeedMps)
        assertEquals(0, path.indexOfPoint(p))
        assertEquals(1, path.indexOfPoint(path.pointAt(1_800_000_000)!!))
        assertNull(path.pointAt(-1))
        assertNull(path.pointAt(b.elapsedRealtimeNs + 1))
        val gap = listOf(a, b.copy(startsSegment = true))
        assertEquals(gap.last(), gap.pointAt(b.elapsedRealtimeNs))
        assertNull(gap.pointAt(500_000_000))
        assertNull(gap.indexOfPoint(p))
    }

    @Test
    fun fitIncludesEveryLegAndSingleFix() {
        val start = point(1, 40.2, -74.0)
        val end = point(2, 40.1, -73.0)
        assertEquals(RouteBounds(40.2, -73.0, 40.1, -74.0), routeBounds(listOf(listOf(start), listOf(end))))
        assertEquals(RouteBounds(40.2, -74.0, 40.2, -74.0), routeBounds(listOf(listOf(start))))
        assertNull(routeBounds(listOf(emptyList())))
    }

    @Test
    fun aDateLineCrossingFitsInTwoDegrees() {
        val points = listOf(point(1, 1.0, 179.0), point(2, -1.0, -179.0))
        assertEquals(RouteBounds(1.0, -179.0, -1.0, 179.0), routeBounds(listOf(points)))
    }

    @Test
    fun selectsTheNearestPathInsteadOfAlwaysPreferringGps() {
        val hit = RouteHitTest(16.0, 20.0, 25.0)
        hit.visit(point(1), 16.0, 7.0, true)
        hit.visit(point(2), 16.0, 21.0, true)
        assertEquals(point(2), hit.result)
    }

    @Test
    fun theVisibleLineBetweenSparseFixesIsTappable() {
        val hit = RouteHitTest(70.0, 2.0, 6.0)
        hit.visit(point(1), 0.0, 0.0, true)
        hit.visit(point(2), 100.0, 0.0, false)
        assertEquals(point(2), hit.result)
    }

    @Test
    fun gapsAndUnrelatedLegsAreNotPartOfTheRoute() {
        val hit = RouteHitTest(50.0, 0.0, 6.0)
        hit.visit(point(1), 0.0, 0.0, true)
        hit.visit(point(2, starts = true), 100.0, 0.0, false)
        hit.visit(point(3), 0.0, 0.0, true)
        assertNull(hit.result)
    }
}
