package dev.khyber.ride

import android.graphics.Bitmap
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PastRidesTest {
    @get:Rule val ui = createComposeRule()

    @Test
    fun theFirstScreenListsEveryRideAndComesBackToTheSamePlace() {
        for (i in 10..60) File(RecorderService.sessionsDir(), "20261001-1200$i").mkdirs()
        var ride by mutableStateOf<String?>(null)
        ui.setContent {
            RideTheme {
                val pages = rememberSaveableStateHolder()
                pages.SaveableStateProvider(ride == null) {
                    if (ride == null) {
                        StartScreen(
                            RideSetup(true, true, true, true, true, true, true, true), null, false, {}, {}, {}, { ride = it }, {}, {}, {},
                        )
                    } else {
                        Text("The ride")
                    }
                }
            }
        }
        ui.waitUntil(10_000) { ui.onAllNodes(hasText("20261001-120060")).fetchSemanticsNodes().isNotEmpty() }
        File("build/start.png").outputStream().use {
            ui.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        ui.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollToIndex)).performScrollToNode(hasText("20261001-120030"))
        ui.onNodeWithText("20261001-120030").performClick()
        ui.onNodeWithText("The ride").assertIsDisplayed()
        ui.runOnIdle { ride = null }
        ui.onNodeWithText("20261001-120030").assertIsDisplayed()
    }
}
