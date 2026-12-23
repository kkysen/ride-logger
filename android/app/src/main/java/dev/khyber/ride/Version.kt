package dev.khyber.ride

import android.util.Log
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import java.time.Instant

private const val REPO_URL = "https://github.com/kkysen/ride-measurement-app"

/** The app's version, which a tap opens to show the commit it was built from, and when that was in the phone's zone. */
@Composable
fun Version(rustCoreStatus: String) {
    var open by remember { mutableStateOf(false) }
    val view = LocalView.current
    val style = MaterialTheme.typography.bodySmall
    Column(
        Modifier.fillMaxWidth().clickable {
            view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
            open = !open
        },
    ) {
        val modified = if (BuildConfig.MODIFIED) " (modified)" else ""
        Text("${if (open) "▾" else "▸"} App ${BuildConfig.VERSION_NAME}$modified, $rustCoreStatus", style = style)
        if (open) {
            Text(
                buildAnnotatedString {
                    append("Commit ")
                    val underlined = TextLinkStyles(SpanStyle(textDecoration = TextDecoration.Underline))
                    withLink(LinkAnnotation.Url("$REPO_URL/commit/${BuildConfig.COMMIT}", underlined)) {
                        append(BuildConfig.COMMIT.take(7))
                    }
                },
                style = style,
            )
            Text(remember { commitTime(BuildConfig.COMMIT_UNIX_MS) }, style = style)
        }
    }
}

/** Like `Wed Dec 23, 2026, 1:20:17 pm`; in UTC if the Rust core, which formats times, failed to load. */
private fun commitTime(unixMs: Long): String = try {
    val clock = liveClock()
    "${clock.date(unixMs)}, ${clock.time(unixMs)}"
} catch (e: Throwable) {
    Log.e("RideLogger", "formatting the commit's time failed", e)
    Instant.ofEpochMilli(unixMs).toString()
}
