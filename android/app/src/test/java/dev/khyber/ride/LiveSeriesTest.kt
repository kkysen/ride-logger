package dev.khyber.ride

import org.junit.Assert.assertEquals
import org.junit.Test
import uniffi.ride_ffi.SmoothedSpeed

class LiveSeriesTest {
    private fun live(tS: Double, v: Double) = LiveSeries.addLive((tS * 1e9).toLong(), v, 0.0)
    private fun smoothed(vararg values: Pair<Double, Double>) =
        LiveSeries.applySmoothed(values.map { (t, v) -> SmoothedSpeed((t * 1e9).toLong(), v, 0.1, 0.0) })
    private val shown get() = LiveSeries.samples.value.map { it.elapsedRealtimeNs / 1e9 to it.speedMps }

    @Test
    fun smoothedReplaceLiveUpToTheLatestOne() {
        LiveSeries.reset()
        live(1.0, 1.0)
        live(1.5, 9.0) // too soon after the last
        live(2.0, 2.0)
        live(3.0, 3.0)
        smoothed(1.2 to 5.0, 2.2 to 6.0)
        assertEquals(listOf(1.2 to 5.0, 2.2 to 6.0, 3.0 to 3.0), shown)
        live(4.0, 4.0)
        // Changed, new between, and new after; one not given again stays.
        smoothed(1.7 to 5.5, 3.5 to 7.0)
        assertEquals(listOf(1.2 to 5.0, 1.7 to 5.5, 2.2 to 6.0, 3.5 to 7.0, 4.0 to 4.0), shown)
        smoothed(2.2 to 6.5)
        assertEquals(listOf(1.2 to 5.0, 1.7 to 5.5, 2.2 to 6.5, 3.5 to 7.0, 4.0 to 4.0), shown)
        // Late: behind what smoothing has reached.
        smoothed(5.0 to 8.0)
        live(5.0, 1.0)
        assertEquals(5.0 to 8.0, shown.last())
    }
}
