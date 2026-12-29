package dev.khyber.ride

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import uniffi.ride_ffi.ReplayProgress
import uniffi.ride_ffi.RideLine
import uniffi.ride_ffi.RideSummary
import uniffi.ride_ffi.SessionSpan
import uniffi.ride_ffi.cachedSummary
import uniffi.ride_ffi.replaySession

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RideSummaryTest {
    @get:Rule val ui = createComposeRule()

    private val none = RideSummary(false, false, false, false, emptyList(), null, null, 0u, emptyList(), 0u, 0.0, 0.0)
    private val one = RideLine("1", 0xd82233u)
    private val two = RideLine("2", 0xd82233u)
    private val transfer = none.copy(
        isSubway = true, lines = listOf(one, two), from = "103 St", to = "Chambers St",
        changes = 1u, changedAt = listOf("96 St"), stops = 5u, seconds = 1260.0,
    )

    @Test
    fun whatIsntKnownIsLeftOut() {
        assertEquals("from 103 St to Chambers St", transfer.route())
        assertEquals("Changed at 96 St · 5 stops · 21 min", transfer.details())
        assertEquals("From 103 St to Chambers St", transfer.copy(lines = emptyList()).route())
        assertEquals("ride ending at Chambers St", transfer.copy(from = null).route())
        assertEquals("Ride starting at 103 St", transfer.copy(lines = emptyList(), to = null).route())
        assertEquals("Subway ride", none.copy(isSubway = true).route())
        assertEquals("", transfer.copy(from = null, to = null).route())
        assertEquals("Train ride from A to B", none.copy(isTrain = true, from = "A", to = "B").route())
        assertEquals("3 changes · 1 stop", none.copy(changes = 3u, stops = 1u).details())
        assertEquals("Changed at A and B", none.copy(changes = 2u, changedAt = listOf("A", "B")).details())
        assertEquals("Changed at A, B, and C", none.copy(changes = 3u, changedAt = listOf("A", "B", "C")).details())
        assertEquals("Walk", none.copy(isWalk = true).route())
        assertEquals("Ride of ${Units.distance(5000.0)}", none.copy(isVehicle = true, distanceM = 5000.0).route())
    }

    @Test
    fun inTheList() {
        val span = SessionSpan(0, 1_441_000, "Wed Oct 21, 2026", "6:21:35 pm", null, "6:45:36 pm")
        val long = transfer.copy(
            lines = listOf(RideLine("7", 0x9a38a1u), RideLine("Q", 0xf6bc26u), RideLine("SEPTA L", 0x0097d6u), one),
            from = "Vernon Blvd-Jackson Av", to = "Cathedral Pkwy (110 St)",
            changes = 3u, changedAt = listOf("Times Sq-42 St", "14 St-Union Sq", "Broadway-Lafayette St"), stops = 21u,
        )
        ui.setContent {
            RideTheme {
                Surface {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        val shown = listOf(
                            transfer, transfer.copy(lines = listOf(one), from = null, changes = 0u, changedAt = emptyList()), long,
                            none.copy(isSubway = true, seconds = 1200.0, stops = 7u), none.copy(isWalk = true, seconds = 1560.0), none, null,
                        )
                        for (summary in shown) {
                            Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceVariant) {
                                RideRow("20261021-182135", RideDetails(span, summary, 71_000_000, true), {}, onTaps = {})
                            }
                        }
                    }
                }
            }
        }
        // The bullets' names are in the text, for TalkBack.
        ui.onNodeWithText("1 → 2 from 103 St to Chambers St", substring = true).assertIsDisplayed()
        File("build/ride-summaries.png").outputStream().use {
            ui.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    /** From Rust: replaying a ride leaves its summary to read alone. */
    @Test
    fun aReplayLeavesASummary() {
        val dir = File("build/fixtures/kotlin-session")
        org.junit.Assume.assumeTrue(File(dir, "session.pb").exists())
        val cache = File("build/replays-${System.nanoTime()}")
        assertNull(cachedSummary(dir.path, cache.path))
        val replay = replaySession(dir.path, cache.path, object : ReplayProgress {
            override fun onProgress(fraction: Double) = Unit
        })
        assertEquals(replay.summary, cachedSummary(dir.path, cache.path))
        cache.deleteRecursively()
    }
}
