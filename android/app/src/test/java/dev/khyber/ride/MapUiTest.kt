package dev.khyber.ride

import android.content.Context
import android.graphics.Bitmap
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import java.io.File
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w393dp-h852dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MapUiTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun fitAndInspectARouteWithoutTiles() {
        val clock = liveClock()
        ui.setContent {
            CompositionLocalProvider(LocalRouteMapFactory provides maps) {
                RideTheme {
                    RideViewer(Plot.Map, {}, {}, true, {}) {
                        TrackMapPanel(
                            points, live = false, clock,
                            gpsFixes = points,
                            taps = listOf(TapMark(60_000_000_000L, points[60].timeMs, "Boarded") to points[60]),
                        )
                    }
                }
            }
        }
        ui.onNodeWithContentDescription("Show the whole route").performClick()
        ui.runOnIdle {
            val density = ui.activity.resources.displayMetrics.density
            val fitted = maps.map!!.moved!!
            for (p in listOf(points.first(), points.last())) {
                assertTrue(fitted.shows(p, maps.map!!.view.width / density.toDouble(), maps.map!!.view.height / density.toDouble()))
            }
            assertEquals(maps.map!!.initial, fitted)
        }
        File("build/route.png").outputStream().use {
            ui.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        ui.onNodeWithContentDescription("Legend").performClick()
        ui.onNodeWithText("Acceleration").performClick()
        ui.onNodeWithText("Show GPS fixes").performClick()
        ui.onNodeWithText("Actual train tracks").performClick()
        ui.onNodeWithContentDescription("Close").performClick()
        ui.runOnIdle {
            assertTrue(maps.map!!.frame!!.byAccel)
            assertFalse(maps.map!!.frame!!.rails.tracks)
            assertEquals(points, maps.map!!.frame!!.gps)
        }
        ui.onNodeWithText("Acceleration").assertIsDisplayed()
        // A past ride's end is no more to see than any other point.
        ui.onNodeWithContentDescription("Details").assertDoesNotExist()
        ui.runOnIdle { maps.map!!.onSelect(MapSelection(points[70])) }
        ui.onNodeWithContentDescription("Details").performClick()
        ui.onAllNodesWithText("Selected point").assertCountEquals(1)
    }

    @Test
    fun aRefreshedReplayKeepsTheTimeAndMovesTheSelection() {
        val route = mutableStateOf(points)
        val time = mutableLongStateOf(NO_TIME)
        val clock = liveClock()
        ui.setContent {
            CompositionLocalProvider(LocalRouteMapFactory provides maps) {
                RideTheme { TrackMapPanel(route.value, false, clock, picked = time) }
            }
        }
        val map = ui.runOnIdle { maps.map!! }
        ui.runOnIdle { map.onSelect(MapSelection(points[60])) }
        val newPoint = points[60].copy(lat = 40.85, estimated = true)
        ui.runOnIdle {
            assertEquals(points[60], map.frame!!.selected?.point)
            route.value = points.replacingFrom(60, listOf(newPoint) + points.drop(61))
        }
        ui.runOnIdle {
            assertEquals(newPoint, map.frame!!.selected?.point)
            assertEquals(newPoint, map.panned)
            time.longValue = 53_500_000_000L
        }
        ui.onNodeWithText("No map location for this time").assertIsDisplayed()
        ui.runOnIdle {
            assertNull(map.frame!!.selected)
            assertEquals(53_500_000_000L, time.longValue)
        }
        ui.onNodeWithContentDescription("Clear selected time").performClick()
        ui.runOnIdle { assertEquals(NO_TIME, time.longValue) }
    }

    @Test
    fun compactSelectionStaysDraggableAfterClosingDetails() {
        val clock = liveClock()
        ui.setContent {
            CompositionLocalProvider(LocalRouteMapFactory provides maps) {
                RideTheme { TrackMapPanel(points, live = true, clock, compact = true) }
            }
        }
        val map = ui.runOnIdle { maps.map!! }
        ui.runOnIdle { map.onSelect(MapSelection(points[60])) }
        ui.onNodeWithText("Selected point").assertDoesNotExist()
        ui.onNodeWithContentDescription("Details").performClick()
        ui.onNodeWithText("Selected point").assertIsDisplayed()
        ui.onNodeWithText("Close").performClick()
        ui.runOnIdle {
            assertEquals(points[60], map.frame!!.selected?.point)
            map.onSelect(MapSelection(points[65]))
        }
        ui.onNodeWithText(clock.time(points[65].timeMs)).assertIsDisplayed()
        ui.onNodeWithContentDescription("Close point details").performClick()
        ui.runOnIdle { assertNull(map.frame!!.selected) }
    }

    @Test
    fun browsingBeforeTheFirstFixDoesNotInventAPositionOrStealTheCamera() {
        val fixes = mutableStateOf(PagedList.empty<LiveTrack.Point>())
        val clock = liveClock()
        ui.setContent {
            CompositionLocalProvider(LocalRouteMapFactory provides maps) {
                RideTheme { TrackMapPanel(fixes.value, live = true, clock) }
            }
        }
        ui.onNodeWithText("Browse the map while we wait for your first location.").assertIsDisplayed()
        ui.runOnIdle {
            val map = maps.map!!
            assertNull(map.frame!!.last)
            map.onDrag()
            fixes.value = points
        }
        ui.runOnIdle {
            assertFalse(maps.map!!.frame!!.follow)
            assertEquals(points.last(), maps.map!!.frame!!.last)
        }
        ui.onNodeWithContentDescription("Resume following").performClick()
        ui.runOnIdle { assertTrue(maps.map!!.frame!!.follow) }
    }

    @Test
    fun stationLabelsDrawWithLocalFontsAndHandleMissingRouteColors() {
        val label = StationLabel.fromIcon("station:7 Av\u001fE B D\u001f#0062CF #FF6319 #FF6319")!!
        assertEquals(3, label.badges.size)
        val plain = label.copy(colors = "")
        assertTrue(plain.badges.isEmpty())
        for (dark in listOf(false, true)) {
            assertTrue(label.bitmap(dark).height > plain.bitmap(dark).height)
        }
    }

    @Test
    fun aLiveMapFollowsUntilDraggedOrTapped() {
        val shown = mutableStateOf(true)
        val clock = liveClock()
        ui.setContent {
            CompositionLocalProvider(LocalRouteMapFactory provides maps) {
                RideTheme { if (shown.value) TrackMapPanel(points, live = true, clock) }
            }
        }
        val map = ui.runOnIdle { maps.map!! }
        ui.runOnIdle {
            assertEquals(MapCamera(points.last().lat, points.last().lon, FOLLOW_ZOOM), map.initial)
            assertTrue(map.frame!!.follow)
            map.onDrag()
        }
        ui.runOnIdle { assertFalse(map.frame!!.follow) }
        ui.onNodeWithContentDescription("Resume following").performClick()
        ui.runOnIdle {
            assertTrue(map.frame!!.follow)
            assertEquals(points.last(), map.panned)
            map.onSelect(MapSelection(points[70]))
        }
        ui.runOnIdle {
            assertFalse(map.frame!!.follow)
            assertEquals(points[70], map.frame!!.selected!!.point)
        }
        ui.onNodeWithContentDescription("Close point details").performClick()
        ui.runOnIdle {
            assertNull(map.frame!!.selected)
            assertFalse(map.released)
            shown.value = false
        }
        ui.runOnIdle { assertTrue(map.released) }
    }

    @Test
    fun aMapThatFailsLeavesTheRestOfTheScreen() {
        Health.reset()
        val clock = liveClock()
        ui.setContent {
            CompositionLocalProvider(LocalRouteMapFactory provides RouteMapFactory { _, _, _, _, _ -> throw UnsatisfiedLinkError("no map") }) {
                RideTheme { TrackMapPanel(points, live = true, clock) }
            }
        }
        ui.onNodeWithContentDescription("Details").assertIsDisplayed()
        ui.onNodeWithContentDescription("Resume following", useUnmergedTree = true).assertDoesNotExist()
        ui.runOnIdle { assertNotNull(Health.problems.value["map"]) }
        Health.reset()
    }

    private val points = PagedList.of(List(151) { i ->
        LiveTrack.Point(
            i * 1_000_000_000L, 1_700_000_000_000L + i * 1000, 40.75 + i * 0.00012, -73.98 + sin(i * 0.04) * 0.001 + i * 0.00006,
            10 + 10 * sin(i * 0.05), null, null, 4.0, i == 0 || i == 54,
            smoothedAccelMps2 = cosAcceleration(i),
        )
    })

    private val maps = FakeMaps()

    /** Stands in for the native map, which can't run here, and keeps what it's told. */
    private class FakeMaps : RouteMapFactory {
        var map: FakeMap? = null

        override fun create(
            context: Context, lifecycle: Lifecycle, dark: Boolean, camera: MapCamera,
            callbacks: MapCallbacks,
        ) = FakeMap(View(context), camera, callbacks).also { map = it }
    }

    private class FakeMap(
        override val view: View,
        val initial: MapCamera,
        val callbacks: MapCallbacks,
    ) : RouteMap {
        val onDrag get() = callbacks.onDrag
        val onSelect get() = callbacks.onSelect
        var frame: RouteFrame? = null
        var moved: MapCamera? = null
        var panned: LiveTrack.Point? = null
        var released = false

        override fun show(frame: RouteFrame) {
            this.frame = frame
        }

        override fun moveTo(camera: MapCamera) {
            moved = camera
        }

        override fun panTo(p: LiveTrack.Point) {
            panned = p
        }

        override fun zoomBy(levels: Double) = Unit

        override fun release() {
            released = true
        }
    }

    private fun cosAcceleration(i: Int) = kotlin.math.cos(i * 0.05) / 2
}
