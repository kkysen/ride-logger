package dev.khyber.ride

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
