package dev.khyber.ride

import android.location.Location
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import uniffi.ride_ffi.Fusion
import uniffi.ride_ffi.NoHandle

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LiveSpeedTest {
    private class Failure(private val beforeFailure: () -> Unit = {}) : Fusion(NoHandle) {
        val closed = CountDownLatch(1)

        override fun onClock(tNs: Long, unixMs: Long) {
            beforeFailure()
            error("failed to set clock")
        }

        override fun close() {
            super.close()
            closed.countDown()
        }
    }

    @After
    fun cleanup() {
        LiveSpeed.stop()
        LiveSeries.reset()
    }

    @Test
    fun failureClosesFusionButKeepsThePositionForRailDownloadsUntilStop() {
        val failed = Failure()
        LiveSpeed.start(RuntimeEnvironment.getApplication()) { failed }
        assertTrue(failed.closed.await(5, TimeUnit.SECONDS))
        assertTrue(LiveSpeed.error.value.orEmpty().contains("failed to set clock"))
        LiveSpeed.onGpsLocation(
            Location("gps").apply {
                latitude = 40.0
                longitude = -74.0
            },
        )
        assertEquals(40.0 to -74.0, LiveSpeed.lastPosition)
        LiveSpeed.stop()
        assertNull(LiveSpeed.lastPosition)
        startNextRide()
    }

    @Test
    fun lateFailureCannotDisableTheNextRide() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val old = Failure {
            entered.countDown()
            check(release.await(10, TimeUnit.SECONDS))
        }
        LiveSpeed.start(RuntimeEnvironment.getApplication()) { old }
        try {
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            LiveSpeed.stop()
            startNextRide()
        } finally {
            release.countDown()
        }
        assertTrue(old.closed.await(5, TimeUnit.SECONDS))
        assertNull(LiveSpeed.error.value)
        assertTrue(LiveSpeed.estimate.value != null)
    }

    private fun startNextRide() {
        LiveSpeed.start(RuntimeEnvironment.getApplication())
        assertNull(LiveSpeed.error.value)
        runBlocking { withTimeout(5_000) { LiveSpeed.estimate.filterNotNull().first() } }
    }
}
