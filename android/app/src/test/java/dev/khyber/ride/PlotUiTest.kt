package dev.khyber.ride

import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import java.io.File
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import uniffi.ride_ffi.LiveStop
import uniffi.ride_ffi.TimelineSegment

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PlotUiTest {
    @get:Rule val ui = createComposeRule()

    @Test
    fun draggingInspectsTheWholeRideAndPansAShorterWindow() {
        val samples = List(601) { LiveSeries.Sample(it * 1_000_000_000L, 5.0, 0.0) }
        val clock = liveClock()
        ui.setContent {
            RideTheme { SpeedGraphPanel(samples, emptyList(), emptyList(), 1_700_000_000_000, clock) }
        }
        fun drag() {
            ui.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress)).performTouchInput {
                swipe(Offset(center.x * 0.5f, center.y), Offset(center.x * 1.5f, center.y), 320)
            }
        }
        drag()
        ui.onNodeWithContentDescription("Clear selected time").performClick()
        ui.onNodeWithText("5m").performClick().assertIsSelected()
        drag()
        ui.onNodeWithText("5m").assertIsNotSelected()
        // Picking a range is the way back from any zoom or pan.
        ui.onNodeWithText("5m").performClick().assertIsSelected()
    }

    @Test
    fun switchGraphAndMapAndToggleTaps() {
        val samples = (0..480).map { s ->
            val t = (s % 105) / 85.0 * PI
            LiveSeries.Sample(s * 1_000_000_000L, max(0.0, 19 * sin(t)), if (t <= PI) 0.7 * cos(t) else 0.0)
        }
        val clock = liveClock()
        ui.setContent {
            RideTheme {
                var plot by remember { mutableStateOf(Plot.Graph) }
                var taps by remember { mutableStateOf(false) }
                RideViewer(plot, { plot = it }, {}, taps, { taps = !taps }) {
                    when (plot) {
                        Plot.Graph -> SpeedGraphPanel(
                            samples,
                            listOf(LiveStop(85_000_000_000, 105_000_000_000, "14 St", true, 88_000_000_000, 103_000_000_000, null)),
                            listOf(TimelineSegment(0, 480_000_000_000, "7", false, true, 0x9a38a1u)),
                            1_700_000_000_000, clock,
                            taps = if (taps) listOf(TapMark(88_000_000_000, 1_700_000_088_000, "Doors opening")) else emptyList(),
                        )
                        Plot.Map -> TrackMapPanel(PagedList.empty(), false, clock)
                    }
                }
            }
        }
        ui.onNodeWithText("Graph").assertIsSelected()
        ui.onNodeWithContentDescription("Show taps").performClick()
        ui.onNodeWithContentDescription("Hide taps").assertExists()
        File("build/graph.png").outputStream().use {
            ui.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        ui.onNodeWithText("Map").performClick().assertIsSelected()
        ui.onNodeWithText("No route for this ride").assertExists()
    }
}
