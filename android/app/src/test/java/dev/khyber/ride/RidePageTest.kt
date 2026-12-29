package dev.khyber.ride

import android.graphics.Bitmap
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import java.io.File
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import uniffi.ride_ffi.LiveStop
import uniffi.ride_ffi.ReplayPosition
import uniffi.ride_ffi.RideLine
import uniffi.ride_ffi.RidePeak
import uniffi.ride_ffi.RideReplay
import uniffi.ride_ffi.RideRun
import uniffi.ride_ffi.RideStats
import uniffi.ride_ffi.RideSummary
import uniffi.ride_ffi.TimelineSegment

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RidePageTest {
    @get:Rule val ui = createComposeRule()

    private val second = 1_000_000_000L
    private val names = listOf(
        "Queensboro Plaza", "Court Sq", "Hunters Point Av", "Vernon Blvd-Jackson Av", "Grand Central-42 St", "5 Av", "Times Sq-42 St",
    )

    /** Each stop 25 s, then 85 s to the next. */
    private val stops = names.mapIndexed { i, name ->
        val at = i * 110L
        LiveStop(at * second, (at + 25) * second, name, true, (at + 4) * second, (at + 19) * second, null)
    }
    private val samples = (0..690).map { s ->
        val t = max(0, s % 110 - 25) / 85.0 * PI
        LiveSeries.Sample(s * second, 18 * sin(t), if (t > 0) 0.7 * cos(t) else 0.0)
    }
    private val stats = RideStats(
        seconds = 690.0, distanceM = 5840.0, movingS = 450.0, stillS = 180.0, footS = 40.0, waitingS = 20.0, unknownS = 0.0,
        averageMps = 8.1, movingMps = 11.4, top = RidePeak(18.0, 67 * second),
        maybeFaster = true, speedingUp = RidePeak(1.2, 26 * second), fromStop = RidePeak(1.2, 26 * second),
        braking = RidePeak(1.1, 100 * second), to30Mph = RidePeak(15.8, 25 * second), to50Kmh = RidePeak(16.4, 25 * second),
        stops = 7u, averageDwellS = 25.0, longestDwell = RidePeak(31.0, 110 * second), toOpenS = 4.0, openS = 15.0, toMoveS = 6.0,
        runs = stops.zipWithNext { a, b -> RideRun(a.station!!, b.station!!, a.departedNs!!, b.stoppedNs, 970.0, 11.4, RidePeak(18.0, 67 * second)) },
    )
    private val summary = RideSummary(
        isSubway = true, isTrain = false, isVehicle = false, isWalk = false,
        lines = listOf(RideLine("7", 0x9a38a1u), RideLine("Q", 0xf6bc26u)), from = "Queensboro Plaza", to = "Times Sq-42 St",
        changes = 1u, changedAt = listOf("5 Av"), stops = 6u, seconds = 690.0, distanceM = 5840.0,
    )
    private val replay = RideReplay(
        emptyList(), emptyList(), stops, emptyList(), "", 0,
        (0..690).map { ReplayPosition(it * second, 40.7, -73.9, 5.0, 10.0, 0.0, true, it * 10.0) }, emptyList(), stats, summary,
    )

    private fun save(name: String) = File("build/$name.png").outputStream().use {
        ui.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
    }

    @Test
    fun aStatGoesToItsTime() {
        val clock = liveClock()
        val picked = mutableLongStateOf(NO_TIME)
        ui.setContent {
            RideTheme {
                RideViewer(
                    Plot.Graph, {}, {}, false, {}, date = "Thu Oct 22, 2026, 6:18:02 pm to 6:29:32 pm", summary = summary,
                    footer = { RideStatsPanel(stats) { picked.longValue = it } },
                ) {
                    SpeedGraphPanel(
                        samples, stops, listOf(TimelineSegment(0, 690 * second, "7", false, true, 0x9a38a1u)),
                        1_700_000_000_000, clock, picked = picked, whereabouts = replay::whereabouts,
                    )
                }
            }
        }
        save("ride-graph")
        ui.onNodeWithText("Distance").performClick()
        ui.onNodeWithText("Hardest braking").performScrollTo().performClick()
        ui.runOnIdle { assertEquals(100 * second, picked.longValue) }
        save("ride-graph-picked")
        ui.onNodeWithContentDescription("Clear selected time").performClick()
        ui.runOnIdle { assertEquals(NO_TIME, picked.longValue) }
        ui.onNodeWithText("5m").performClick()
        ui.runOnIdle { picked.longValue = 560 * second }
        for (part in listOf(
            "Total stop, 0:25", "Train stopping to doors opening, 0:04",
            "Doors open, 0:15", "Doors closing to train moving, 0:06",
        )) {
            ui.onNodeWithContentDescription(part).assertIsDisplayed()
        }
        save("ride-graph-stop")
        ui.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress)).performTouchInput {
            val stop = center + Offset(100f, 0f)
            pinch(stop - Offset(50f, 0f), stop - Offset(300f, 0f), stop + Offset(50f, 0f), stop + Offset(300f, 0f))
        }
        save("ride-graph-doors")
    }

    @Test
    @Config(qualifiers = "w320dp-h568dp-xhdpi")
    fun aNarrowScreenShowsEveryPartOfASelectedStop() {
        val clock = liveClock()
        val picked = mutableLongStateOf(340 * second)
        ui.setContent {
            RideTheme {
                RideViewer(
                    Plot.Graph, {}, {}, false, {}, date = "Thu Oct 22, 2026, 6:18:02 pm to 6:29:32 pm",
                    footer = { RideStatsPanel(stats) { picked.longValue = it } },
                ) {
                    SpeedGraphPanel(samples, stops, emptyList(), 1_700_000_000_000, clock, picked = picked)
                }
            }
        }
        ui.onNodeWithText("Vernon Blvd-Jackson Av").assertIsDisplayed()
        ui.onNodeWithContentDescription("Doors closing to train moving, 0:06").assertIsDisplayed()
        ui.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress)).assertIsDisplayed()
        save("ride-graph-narrow")
    }

    @Test
    fun allTheStats() {
        ui.setContent { RideTheme { androidx.compose.material3.Surface { androidx.compose.foundation.layout.Column { RideStatsContent(stats) {} } } } }
        save("ride-stats")
    }

    @Test
    fun placesBetweenStations() {
        assertEquals("250 m after Queensboro Plaza, 600 m before Court Sq", replay.whereabouts(50 * second))
        assertEquals("255 m after Queensboro Plaza, 595 m before Court Sq", replay.whereabouts(50 * second + second / 2))
        val gap = replay.copy(positions = replay.positions.filterNot { it.elapsedRealtimeNs in 45 * second..55 * second })
        assertNull(gap.whereabouts(50 * second))
        assertNull(replay.copy(positions = replay.positions.drop(40)).whereabouts(50 * second))
        assertNull(replay.whereabouts(10 * second))
    }
}
