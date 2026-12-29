package dev.khyber.ride

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import kotlin.math.roundToInt
import uniffi.ride_ffi.RideLine
import uniffi.ride_ffi.RideSummary

/** Whether there's anything to say: a recording with hardly any movement has a summary, so it isn't replayed for one. */
internal val RideSummary.known get() = isSubway || isTrain || isVehicle || isWalk

private val RideSummary.bullets get() = if (isSubway || isTrain) lines else emptyList()

/** The first line's words, after the lines' bullets. */
internal fun RideSummary.route(): String {
    val from = from
    val to = to
    val words = when {
        isWalk -> "walk"
        isVehicle -> "ride of ${Units.distance(distanceM)}"
        from != null && to != null -> if (isTrain && lines.isEmpty()) "train ride from $from to $to" else "from $from to $to"
        to != null -> "ride ending at $to"
        from != null -> "ride starting at $from"
        // The bullets alone say it's the subway.
        lines.isNotEmpty() -> ""
        else -> "subway ride"
    }
    return if (bullets.isEmpty()) words.replaceFirstChar(Char::uppercase) else words
}

/** The second line: what's known of the changes, the stops, and the time. */
internal fun RideSummary.details(): String = listOfNotNull(
    when {
        changedAt.isNotEmpty() -> "Changed at ${changedAt.joined()}"
        changes == 1u -> "1 change"
        changes > 1u -> "$changes changes"
        else -> null
    },
    when (stops) {
        0u -> null
        1u -> "1 stop"
        else -> "$stops stops"
    },
    (seconds / 60).roundToInt().takeIf { it > 0 }?.let { "$it min" },
).joinToString(" · ")

private fun List<String>.joined(): String = when (size) {
    1 -> first()
    2 -> "${first()} and ${last()}"
    else -> "${dropLast(1).joinToString(", ")}, and ${last()}"
}

/** What was ridden, in a line or two, under a past ride's date. */
@Composable
internal fun RideSummaryText(summary: RideSummary, modifier: Modifier = Modifier, textAlign: TextAlign? = null) {
    if (!summary.known) return
    val bullets = summary.bullets
    val style = MaterialTheme.typography.bodyMedium
    Column(
        modifier,
        verticalArrangement = Arrangement.spacedBy(2.dp),
        horizontalAlignment = if (textAlign == TextAlign.Center) Alignment.CenterHorizontally else Alignment.Start,
    ) {
        Text(
            buildAnnotatedString {
                bullets.forEachIndexed { i, line ->
                    if (i > 0) {
                        append(" ")
                        appendInlineContent(ARROW, "→")
                        append(" ")
                    }
                    // The name in place of the bullet is what TalkBack reads.
                    appendInlineContent(line.name, line.name)
                }
                val route = summary.route()
                if (bullets.isNotEmpty() && route.isNotEmpty()) append(" ")
                append(route)
            },
            style = style,
            textAlign = textAlign,
            inlineContent = bullets.associate { it.name to bullet(it) } + (ARROW to arrow),
        )
        val details = summary.details()
        if (details.isNotEmpty()) {
            Text(
                details, style = MaterialTheme.typography.bodySmall, textAlign = textAlign,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** No line has this name. */
private const val ARROW = "arrow"

private val arrow = InlineTextContent(Placeholder(0.9.em, 0.9.em, PlaceholderVerticalAlign.TextCenter)) {
    RideGlyph(RideIcon.Next, Modifier.fillMaxSize().clearAndSetSemantics {}, MaterialTheme.colorScheme.onSurfaceVariant)
}

/** A line's name as the graph's strip draws it: in a circle of its color, or a pill if it's long. */
@Composable
private fun bullet(line: RideLine): InlineTextContent {
    val color = line.color?.let { Color(0xff000000L or it.toLong()) } ?: MaterialTheme.colorScheme.primary
    val style = MaterialTheme.typography.labelMedium.copy(color = bulletInk(color), fontWeight = FontWeight.Bold)
    val name = rememberTextMeasurer().measure(line.name, style)
    return with(LocalDensity.current) {
        val high = maxOf(name.size.height.toDp(), 18.dp)
        val wide = maxOf(high, name.size.width.toDp() + 10.dp)
        InlineTextContent(Placeholder(wide.toSp(), high.toSp(), PlaceholderVerticalAlign.TextCenter)) {
            Box(
                Modifier.fillMaxSize().background(color, CircleShape).clearAndSetSemantics {},
                contentAlignment = Alignment.Center,
            ) { Text(line.name, style = LocalTextStyle.current.merge(style), maxLines = 1, softWrap = false) }
        }
    }
}
