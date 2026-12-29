package dev.khyber.ride

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import uniffi.ride_ffi.RideSummary

internal enum class Plot(val label: String, val icon: RideIcon, val expand: String) {
    Graph("Graph", RideIcon.Graph, "Expand graph"),
    Map("Map", RideIcon.Map, "Expand map"),
}

@Composable
internal fun PlotTabs(shown: Plot, onSelect: (Plot) -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Row(modifier.selectableGroup().widthIn(max = 280.dp)) {
        for (plot in Plot.entries) {
            val active = shown == plot
            val tint = if (active) colors.primary else colors.onSurfaceVariant
            Box(
                Modifier.weight(1f).height(48.dp).selectable(
                    selected = active,
                    role = Role.Tab,
                    onClick = hapticClick { onSelect(plot) },
                ),
                contentAlignment = Alignment.Center,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    RideGlyph(plot.icon, Modifier.size(19.dp), tint)
                    Text(
                        plot.label,
                        color = tint,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                    )
                }
                if (active) {
                    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth(0.82f).height(3.dp).background(tint, MaterialTheme.shapes.small))
                }
            }
        }
    }
}

@Composable
internal fun LivePlot(shown: Plot, compact: Boolean, showTaps: Boolean = true) {
    when (shown) {
        Plot.Graph -> LiveGraphPanel(compact, showTaps)
        Plot.Map -> LiveMapPanel(compact, showTaps)
    }
}

/** The same full-size view for this recording and a replay, with a tap layer switch for replays. */
@Composable
internal fun RideViewer(
    shown: Plot,
    onSelect: (Plot) -> Unit,
    onBack: () -> Unit,
    showTaps: Boolean? = null,
    onToggleTaps: () -> Unit = {},
    /** When a past ride was, under the tabs. */
    date: String? = null,
    /** What was ridden, under the date. */
    summary: RideSummary? = null,
    /** Under both the graph and the map. */
    footer: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val views = rememberSaveableStateHolder()
    Surface(Modifier.fillMaxSize()) {
        androidx.compose.foundation.layout.Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                RideIconButton(RideIcon.Back, "Back", onBack)
                PlotTabs(shown, onSelect, Modifier.weight(1f, fill = false))
                if (showTaps != null) {
                    RideIconButton(RideIcon.Taps, if (showTaps) "Hide taps" else "Show taps", onToggleTaps, selected = showTaps)
                } else {
                    Box(Modifier.size(48.dp))
                }
            }
            if (date != null) {
                Text(
                    date,
                    Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                )
            }
            if (summary?.known == true) {
                RideSummaryText(
                    summary, Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 8.dp), TextAlign.Center,
                )
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Box(Modifier.fillMaxWidth().weight(1f)) { views.SaveableStateProvider(shown) { content() } }
            footer?.invoke()
        }
    }
}
