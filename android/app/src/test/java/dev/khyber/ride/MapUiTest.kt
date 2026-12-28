package dev.khyber.ride

import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.core.view.descendants
import java.io.File
import kotlin.math.sin
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.osmdroid.views.MapView
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w393dp-h852dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MapUiTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun fitAndInspectARouteWithoutTiles() {
        val activity = ui.activity
        shadowOf(activity.getSystemService(ConnectivityManager::class.java)).setActiveNetworkInfo(null)
        val points = PagedList.of(List(151) { i ->
            LiveTrack.Point(
                i * 1_000_000_000L, 1_700_000_000_000L + i * 1000, 40.75 + i * 0.00012, -73.98 + sin(i * 0.04) * 0.001 + i * 0.00006,
                10 + 10 * sin(i * 0.05), null, null, 4.0, i == 0 || i == 54,
                smoothedAccelMps2 = cosAcceleration(i),
            )
        })
        val clock = liveClock()
        ui.setContent {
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
        ui.onNodeWithContentDescription("Show the whole route").performClick()
        ui.runOnIdle {
            val root = activity.findViewById<ViewGroup>(android.R.id.content)
            val map = root.descendants.filterIsInstance<MapView>().single()
            assertTrue(map.boundingBox.contains(points.first().lat, points.first().lon))
            assertTrue(map.boundingBox.contains(points.last().lat, points.last().lon))
        }
        File("build/route.png").outputStream().use {
            ui.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        ui.onNodeWithContentDescription("Legend").performClick()
        ui.onNodeWithText("Acceleration").performClick()
        ui.onNodeWithText("Show GPS fixes").performClick()
        ui.onNodeWithContentDescription("Close").performClick()
        ui.onNodeWithText("Acceleration").assertIsDisplayed()
        ui.onNodeWithContentDescription("Details").performClick()
        ui.onNodeWithText("Latest fix").assertIsDisplayed()
    }

    private fun cosAcceleration(i: Int) = kotlin.math.cos(i * 0.05) / 2
}
