package dev.khyber.ride

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.khyber.ride.proto.ManualEvent

@Composable
internal fun TapRow(
    time: String,
    kind: ManualEvent.Kind,
    text: String,
    deleted: Boolean,
    confirming: Boolean,
    onConfirming: (Boolean) -> Unit,
    onDelete: (() -> Unit)?,
    edited: Boolean = false,
    onChange: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    Surface(shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(start = 14.dp, end = 8.dp, top = 10.dp, bottom = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    time,
                    style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                    color = if (deleted) colors.onSurfaceVariant else colors.primary,
                )
                Text(
                    kindLabel(kind) + (if (edited) " (changed)" else ""),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (deleted) colors.onSurfaceVariant else colors.onSurface,
                    textDecoration = if (deleted) TextDecoration.LineThrough else null,
                )
            }
            if (text.isNotEmpty()) {
                Text(
                    text,
                    Modifier.padding(top = 4.dp, end = 6.dp),
                    color = colors.onSurfaceVariant,
                    textDecoration = if (deleted) TextDecoration.LineThrough else null,
                )
            }
            if (deleted) {
                Text("deleted", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            } else if (onDelete != null) {
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    if (confirming) {
                        TextButton(hapticClick { onConfirming(false) }) { Text("Cancel") }
                        TextButton(hapticClick(onDelete)) { Text("Confirm", color = colors.error) }
                    } else {
                        if (onChange != null) TextButton(hapticClick(onChange)) { Text("Change") }
                        TextButton(hapticClick { onConfirming(true) }) { Text("Delete", color = colors.onSurfaceVariant) }
                    }
                }
            }
        }
    }
}

/**
 * This session's taps, newest first, each deletable. Deleting records that the tap was wrong
 * (`KIND_DELETE`) and keeps the tap itself, so nothing is lost; it takes a second tap to confirm.
 */
@Composable
fun TapsScreen(onBack: () -> Unit) {
    val state by RecorderService.state.collectAsStateWithLifecycle()
    val marks by RecorderService.marks.collectAsStateWithLifecycle()
    var confirming by remember(state.sessionId) { mutableStateOf<Long?>(null) }
    var failed by remember(state.sessionId) { mutableStateOf(false) }
    val clock = rememberLiveClock()
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        RideHeader(if (state.recording) "Taps this ride" else "Last recording", onBack)
        if (failed) Text("Tap not saved", Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.error)
        if (marks.isEmpty()) Text("No taps in this session yet.", Modifier.padding(16.dp))
        LazyColumn(
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(marks.asReversed(), key = { it.receivedNs }) { mark ->
                TapRow(
                    clock.time(mark.wallMs), mark.kind, mark.text, mark.deleted,
                    confirming = confirming == mark.receivedNs,
                    onConfirming = { confirming = if (it) mark.receivedNs else null },
                    onDelete = if (!state.recording) null else {
                        {
                            failed = !RecorderService.deleteEvent(mark)
                            confirming = null
                        }
                    },
                )
            }
        }
    }
}
