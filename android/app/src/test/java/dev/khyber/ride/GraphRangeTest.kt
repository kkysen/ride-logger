package dev.khyber.ride

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.ride_ffi.LiveStop

class GraphRangeTest {
    private val hour = 60 * MINUTE_NS
    private val second = 1_000_000_000L

    private fun sample(t: Int, v: Double) = LiveSeries.Sample(t * second, v, 0.0)

    @Test
    fun trailingAndInspectedWindowsHaveDifferentClocks() {
        val ride = GraphRange(hour, hour * 2)
        val current = ride.showing(5 * MINUTE_NS, null)
        val extended = ride.copy(end = ride.end + second)
        assertEquals(ride.end, current.end)
        assertEquals(current, extended.showing(current.span, current.end))
        assertEquals(extended.end, extended.showing(current.span, null).end)
        assertEquals(ride, ride.showing(Long.MAX_VALUE, null))
    }

    @Test
    fun gesturesKeepTheirAnchorAndCanPanBeyondAPreset() {
        val ride = GraphRange(hour, 2 * hour)
        val recent = ride.showing(5 * MINUTE_NS, null)
        val zoomed = recent.transform(ride, 0.75, 0.0, 2.0)
        assertEquals(recent.timeAt(0.75), zoomed.timeAt(0.75))
        val panned = recent.transform(ride, 0.5, 0.25, 1.0)
        assertEquals(recent.end - recent.span / 4, panned.end)
        assertEquals(ride.start, panned.transform(ride, 0.5, 1000.0, 1.0).start)
        assertEquals(ride.end, panned.transform(ride, 0.5, -1000.0, 1.0).end)
        assertEquals(30 * second, zoomed.transform(ride, 0.5, 0.0, 1000.0).span)
        val short = GraphRange(0, second)
        assertEquals(short, short.transform(short, 0.5, 0.0, 5.0))
    }

    @Test
    fun aTransferEndsTheObservedStopWhenTheRiderLeaves() {
        val stop = LiveStop(0, 140 * second, "96 St", true, 3 * second, 130 * second, 10 * second)
        val seen = GraphStop(stop, hour, false)
        assertEquals(10 * second, seen.until)
        assertEquals(3.0, seen.toOpen!!, 0.0)
        assertNull(seen.whole)
        assertNull(seen.toMove)
        assertNull(seen.open)
    }

    @Test
    fun anUnknownDepartureDoesNotObscureLaterStopsOrInventADoorClosing() {
        val stop = LiveStop(10 * second, null, "5 Av", true, 13 * second, null, null)
        val seen = GraphStop(stop, hour, false)
        assertEquals(13 * second, seen.until)
        assertNull(seen.whole)
        assertNull(seen.open)
        assertEquals(hour, GraphStop(stop, hour, true).until)
        val departed = GraphStop(stop.copy(departedNs = 35 * second), hour, false)
        assertEquals(25.0, departed.whole!!, 0.0)
        assertNull(departed.open)
        assertNull(departed.toMove)
    }

    @Test
    fun aGapSurvivesPixelReductionAndHasNoValueToInspect() {
        val samples = listOf(
            sample(0, 4.0), sample(1, 10.0), sample(2, 1.0), sample(3, 2.0),
            sample(15, 8.0), sample(16, Double.NaN), sample(17, 2.0),
        )
        val points = envelope(samples, { it.speedMps }, GraphRange(0, hour), 1)
        assertEquals(listOf(4.0, 10.0, 1.0, 2.0, 8.0, 2.0), points.map { it.value })
        assertEquals(listOf(0L, 15L, 17L), points.filter { it.startsLine }.map { it.ns / second })
        assertNull(samples.sampleNear(8 * second))
        assertEquals(samples[1], samples.sampleNear(second + second / 3))
        assertEquals(samples.subList(2, 5), GraphRange(2 * second, 15 * second).samplesIn(samples))
    }

    @Test
    fun cursorSnapsToNearbyTapsAndSamplesOnly() {
        val samples = listOf(sample(0, 5.0), sample(1, 5.0), sample(120, 6.0))
        val event = TapMark(2 * second, 2000, "Doors closed")
        val taps = listOf(event)
        assertEquals(event.ns, inspectTime(second, samples, taps, 2 * second))
        assertEquals(second, inspectTime(second + second / 3, samples, taps, second / 2))
        assertEquals(60 * second, inspectTime(60 * second, samples, taps, hour / 50))
    }

    @Test
    fun aLongRideKeepsItsPeaksAndEndpointsWithoutInventingGaps() {
        val samples = List(18_001) { sample(it, if (it == 5160) 60.0 else 1.0) }
        val points = envelope(samples, { it.speedMps }, GraphRange(0, hour * 5), 300)
        assertTrue(points.size <= 604)
        assertEquals(1, points.count { it.startsLine })
        assertEquals(0L, points.first().ns)
        assertEquals(hour * 5, points.last().ns)
        assertEquals(60.0, points.maxOf { it.value }, 0.0)
    }

    @Test
    fun brakingAndAccelerationShareAScaleAndZeroRemainsFinite() {
        val scale = graphScale(listOf(PlotPoint(0, -1.82, true)), signed = true, intervals = 4)
        assertEquals(2.0, scale.top, 0.0)
        assertEquals(0.5, scale.fraction(0.0), 0.0)
        assertEquals(1.0, scale.fraction(-1.25) + scale.fraction(1.25), 0.0)
        val speed = graphScale(emptyList(), signed = false, intervals = 4)
        assertEquals(1.0, speed.fraction(0.0), 0.0)
    }
}
