package dev.khyber.ride

import android.content.Context
import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.util.Range
import android.util.Size
import android.view.Surface
import androidx.test.core.app.ApplicationProvider
import dev.khyber.ride.proto.BatteryStatus
import java.io.File
import java.security.MessageDigest
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowCameraCharacteristics
import org.robolectric.shadows.ShadowSystemClock
import org.robolectric.shadows.StreamConfigurationMapBuilder

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ClipTest {
    @get:Rule val folder = TemporaryFolder()

    @Before
    fun reset() = Health.reset()

    private fun finish(file: ClipFile): ClipFile.Written {
        var written: ClipFile.Written? = null
        val done = CountDownLatch(1)
        file.finish {
            written = it
            done.countDown()
        }
        assertTrue(done.await(10, TimeUnit.SECONDS))
        return checkNotNull(written)
    }

    @Test
    fun aFullDiskEndsTheFileAndIsReportedOnce() {
        val failures = mutableListOf<Throwable>()
        val file = ClipFile(File("/dev/full"), freeBytes = { Long.MAX_VALUE }, onLowStorage = {}, onFailure = { failures += it })
        // Offsets go on as if it were all there: readers leave out frames past the end of the file.
        assertEquals(listOf(0L, 4L, 8L), List(3) { file.append(ByteArray(4)) })
        assertEquals(0L, finish(file).bytes)
        assertEquals(1, failures.size)
    }

    @Test
    fun lowStorageIsNoticedWhileFilming() {
        var low = 0
        var free = ClipFile.RESERVED_BYTES
        val target = folder.newFile()
        val file = ClipFile(target, freeBytes = { free }, onLowStorage = { low++ }, onFailure = { throw it })
        ShadowSystemClock.advanceBy(Duration.ofMillis(ClipFile.SYNC_MS))
        file.append(byteArrayOf(1))
        file.append(byteArrayOf(2))
        val written = finish(file)
        assertEquals(0, low)
        assertArrayEquals(byteArrayOf(1, 2), target.readBytes())
        assertArrayEquals(MessageDigest.getInstance("SHA-256").digest(byteArrayOf(1, 2)), written.sha256)

        free--
        val next = ClipFile(folder.newFile(), freeBytes = { free }, onLowStorage = { low++ }, onFailure = { throw it })
        ShadowSystemClock.advanceBy(Duration.ofMillis(ClipFile.SYNC_MS))
        next.append(byteArrayOf(1))
        finish(next)
        assertEquals(1, low)
    }

    @Test
    fun isoSettlesFromBothSidesAndStaysInRange() {
        val range = Range(50, 3200)
        // A picture whose light is proportional to the ISO, as shown with a gamma of 2.2.
        fun settle(start: Int, light: Double): List<Int> = generateSequence(start) { iso ->
            nextIso(iso, Math.pow((iso * light).coerceAtMost(1.0), 1 / 2.2), range)
        }.take(12).toList()
        val dark = settle(50, 0.0002)
        val bright = settle(3200, 0.0002)
        assertEquals(dark.last(), dark[dark.size - 2])
        assertEquals(bright.last(), bright[bright.size - 2])
        assertTrue("$dark $bright", dark.last() in 500..1100 && bright.last() in 500..1100)
        assertEquals(3200, settle(1600, 0.0).last())
        assertEquals(50, settle(1600, 1.0).last())
    }

    private fun waitFor(what: String, done: () -> Boolean) {
        val until = System.nanoTime() + 10_000_000_000
        while (!done()) {
            assertTrue("timed out waiting for $what", System.nanoTime() < until)
            shadowOf(android.os.Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
    }

    /** The ride's own recording goes on, and takes records, after the camera failed; the camera then still shuts down. */
    @Test
    fun aFailedCameraStopsOnlyItself() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val state = MutableStateFlow(CameraState())
        val events = RecordStreamRecorder("events", folder.root)
        Health.events = events
        try {
            var streams = 0
            val camera = RideCamera(context, folder.root, state) {
                streams++
                error("no stream")
            }
            // No camera on this phone.
            camera.open(Surface(SurfaceTexture(0)), 0)
            waitFor("the failure") { state.value.notice == CameraNotice.Failed && state.value.phase == CameraPhase.Closed }
            assertNotNull(Health.problems.value[RideCamera.SOURCE])
            camera.startClip()
            camera.stopClip()
            camera.close()
            assertNotNull(events.add { battery = BatteryStatus.getDefaultInstance() })
            camera.shutdown()
            assertEquals(CameraPhase.Closed, state.value.phase)
            // It never opened, so no clip was started and the session has no empty stream.
            assertEquals(0, streams)
            assertNull(folder.root.listFiles().orEmpty().firstOrNull { it.name.startsWith("clip-") })
        } finally {
            Health.events = null
            events.stop()
        }
        assertEquals(2L, events.recordCount)
    }

    /** The camera shows its preview, then no encoder works: the camera closes, can be opened again, and shuts down. */
    @Test
    fun aClipThatCannotStartClosesTheCamera() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val info = ShadowCameraCharacteristics.newCameraCharacteristics()
        shadowOf(info).apply {
            set(CameraCharacteristics.LENS_FACING, CameraMetadata.LENS_FACING_BACK)
            set(
                CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP,
                StreamConfigurationMapBuilder.newBuilder().addOutputSize(ImageFormat.PRIVATE, Size(1920, 1080)).build(),
            )
        }
        shadowOf(context.getSystemService(CameraManager::class.java)).addCamera("0", info)
        val state = MutableStateFlow(CameraState())
        val stream = RecordStreamRecorder(RideCamera.SOURCE, folder.root)
        val camera = RideCamera(context, folder.root, state) { stream }
        val surface = Surface(SurfaceTexture(0))
        repeat(2) {
            camera.open(surface, 0)
            waitFor("the preview") { state.value.phase == CameraPhase.Ready }
            assertNull(state.value.notice)
            camera.startClip()
            waitFor("the failure") { state.value.notice == CameraNotice.Failed && state.value.phase == CameraPhase.Closed }
        }
        camera.open(surface, 0)
        camera.shutdown()
        assertEquals(CameraPhase.Closed, state.value.phase)
        stream.stop()
    }
}
