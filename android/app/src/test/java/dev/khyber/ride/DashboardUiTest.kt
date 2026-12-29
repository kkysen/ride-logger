package dev.khyber.ride

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import dev.khyber.ride.proto.ManualEvent.Kind
import java.io.File
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import uniffi.ride_ffi.Estimate
import uniffi.ride_ffi.RideStatus

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w393dp-h852dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DashboardUiTest {
    @get:Rule val ui = createComposeRule()
    private val received = mutableListOf<Pair<Kind, String>>()
    private val problems = mutableStateOf(0)
    private val speed = mutableStateOf(13.8)
    private val camera = mutableStateOf<CameraState?>(null)
    private val cameraAllowed = mutableStateOf(true)
    private val cameraTaps = mutableListOf<String>()

    private fun record(dark: Boolean = false) {
        LiveSeries.reset()
        for (i in 0..300) {
            val phase = (i % 112) / 95.0 * PI
            val speed = max(0.0, (14 + i % 3 * 0.3) * sin(phase) + 1.6 * sin(phase * 3))
            LiveSeries.addLive(1_000_000_000L * i, speed, cos(phase))
        }
        val session = RecorderService.State(true, "test", startedNs = SystemClock.elapsedRealtimeNanos() - 900_000_000_000)
        val status = RideStatus("subway", "Columbus Circle", listOf("1"), false, "1", null, 0.0, null, null, null, null, null)
        ui.setContent {
            RideTheme(dark) {
                Surface(color = MaterialTheme.colorScheme.background) {
                    var plot by remember { mutableStateOf(Plot.Graph) }
                    var audio by remember { mutableStateOf(false) }
                    var last by remember { mutableStateOf("train started at 5:20:12 pm") }
                    val estimate = Estimate(speed.value, 0.32, emptyList(), false, 0.5, emptyList(), -0.32, 8.1, null)
                    RideDashboard(
                        session.copy(audio = audio), estimate, status, false, problems.value, last, plot, { plot = it }, {}, { audio = it }, {}, {}, {}, {}, {},
                        onMark = { kind, text ->
                            received += kind to text
                            last = kindLabel(kind)
                            true
                        },
                        onCamera = { camera.value = CameraState(CameraPhase.Ready) },
                        camera = camera.value?.let { state ->
                            { modifier ->
                                CameraPanel(
                                    state, cameraAllowed.value,
                                    onAllow = { cameraTaps += "allow" }, onOpen = { cameraTaps += "open" },
                                    onStart = { cameraTaps += "start" }, onStop = { cameraTaps += "stop" },
                                    onExposure = { cameraTaps += it.name }, onClose = { camera.value = null }, modifier,
                                ) {
                                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.DarkGray, Color.Gray))))
                                }
                            }
                        },
                    )
                }
            }
        }
    }

    @Test
    fun audioTurnsOnAndOffWithoutMovingTheButtons() {
        record()
        val before = ui.onNodeWithText("Stop").getUnclippedBoundsInRoot()
        ui.onNodeWithContentDescription("Audio off").performClick()
        ui.onNodeWithContentDescription("Audio on").assertIsDisplayed()
        assertEquals(before, ui.onNodeWithText("Stop").getUnclippedBoundsInRoot())
        ui.onNodeWithContentDescription("Audio on").performClick()
        ui.onNodeWithContentDescription("Audio off").assertIsDisplayed()
    }

    @After
    fun clearSamples() {
        LiveSeries.reset()
    }

    private fun capture(name: String) {
        File("build/$name.png").outputStream().use {
            ui.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    private val buttons = listOf("Train stopped", "Train started", "Doors opening", "Doors closed")

    @Test
    fun controlsStayPutAcrossDataChangesAndViewSwitches() {
        record()
        capture("recording")
        val before = buttons.map { ui.onNodeWithText(it).assertIsDisplayed().getUnclippedBoundsInRoot() }
        ui.runOnIdle {
            problems.value = 2
            speed.value = 0.15
        }
        ui.onNodeWithText("Map").performClick()
        ui.onNodeWithText("2 problems").assertIsDisplayed()
        val after = buttons.map { ui.onNodeWithText(it).assertIsDisplayed().getUnclippedBoundsInRoot() }
        assertEquals(before, after)
        buttons.forEach { ui.onNodeWithText(it).performClick() }
        assertEquals(
            listOf(Kind.KIND_TRAIN_STOPPED, Kind.KIND_TRAIN_STARTED, Kind.KIND_DOORS_OPEN, Kind.KIND_DOORS_CLOSED),
            received.map { it.first },
        )
    }

    /** Whatever the camera does, the marks, the ride's Stop, and the camera's own buttons stay where they are. */
    private fun filmWithoutMovingTheButtons(name: String) {
        record()
        val marks = (buttons + "Stop").map { ui.onNodeWithText(it).getUnclippedBoundsInRoot() }
        ui.onNodeWithContentDescription("Film out the window").performClick()
        val button = ui.onNodeWithText("Film").assertIsDisplayed().getUnclippedBoundsInRoot()
        val close = ui.onNodeWithContentDescription("Close the camera").assertIsDisplayed().getUnclippedBoundsInRoot()
        ui.onNodeWithText("Film").performClick()
        val filming = CameraState(CameraPhase.Filming, seconds = 83.4, bytes = 208_000_000)
        for ((state, label) in listOf(
            filming to "Stop filming",
            filming.copy(phase = CameraPhase.Finishing) to "Film",
            filming.copy(phase = CameraPhase.Closed, notice = CameraNotice.Failed) to "Try again",
            filming.copy(phase = CameraPhase.Ready, notice = CameraNotice.LowStorage) to "Film",
        )) {
            ui.runOnIdle { camera.value = state }
            if (state == filming) capture(name)
            ui.onNodeWithContentDescription("Clip length 1:23, size 208 MB").assertIsDisplayed()
            val text = ui.onNodeWithText(label).assertIsDisplayed()
            assertEquals(button.top, text.getUnclippedBoundsInRoot().top)
            text.performClick()
            assertEquals(close, ui.onNodeWithContentDescription("Close the camera").getUnclippedBoundsInRoot())
            assertEquals(marks, (buttons + "Stop").map { ui.onNodeWithText(it).getUnclippedBoundsInRoot() })
        }
        // Finishing, the button does nothing.
        assertEquals(listOf("start", "stop", "open", "start"), cameraTaps)
        ui.onNodeWithContentDescription("Best in the dark, 1/125 second").performClick()
        assertEquals("Long", cameraTaps.last())
        ui.runOnIdle { cameraAllowed.value = false }
        ui.onNodeWithText("Allow").performClick()
        assertEquals("allow", cameraTaps.last())
        ui.onNodeWithContentDescription("Close the camera").performClick()
        ui.onNodeWithContentDescription("Film out the window").assertIsDisplayed()
    }

    @Test
    fun filmingMovesNoButtons() = filmWithoutMovingTheButtons("filming")

    @Test
    @Config(qualifiers = "w320dp-h568dp-xhdpi")
    fun filmingFitsAShortScreen() = filmWithoutMovingTheButtons("filming-short")

    @Test
    @Config(qualifiers = "w820dp-h360dp-land-mdpi")
    fun filmingFitsLandscape() = filmWithoutMovingTheButtons("filming-landscape")

    @Test
    @Config(qualifiers = "w320dp-h568dp-xhdpi")
    fun shortScreenKeepsAllMarksVisible() {
        record(dark = true)
        capture("short")
        (buttons + listOf("Boarded", "Alighted", "Add details", "Stop", "Average", "Acceleration")).forEach {
            ui.onNodeWithText(it).assertIsDisplayed()
        }
    }

    @Test
    @Config(qualifiers = "w820dp-h360dp-land-mdpi")
    fun landscapeKeepsSpeedAndMarksTogether() {
        record()
        capture("landscape")
        (buttons + listOf("Stop", "Average", "Acceleration")).forEach { ui.onNodeWithText(it).assertIsDisplayed() }
    }

    @Test
    fun stationNameSurvivesClosingTheSheetAndOnlyGoesToTheStation() {
        record()
        ui.onNodeWithText("Add details").performClick()
        ui.onNodeWithText("Station, car number, or note").performTextInput("125 St")
        ui.onNodeWithContentDescription("Close").performClick()
        ui.onNodeWithText("Doors opening").performClick()
        ui.onNodeWithText("Add details").performClick()
        ui.onNodeWithText("At station").performClick()
        assertEquals(listOf(Kind.KIND_DOORS_OPEN to "", Kind.KIND_AT_STATION to "125 St"), received)
    }
}
