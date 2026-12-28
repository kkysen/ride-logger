package dev.khyber.ride

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.khyber.ride.proto.ManualEvent.Kind

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RideSheet(title: String, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(Modifier.fillMaxWidth().imePadding().padding(horizontal = 20.dp).padding(bottom = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                RideIconButton(RideIcon.Close, "Close", onClose)
            }
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                content = content,
            )
        }
    }
}

@Composable
private fun EventKey(
    icon: RideIcon,
    label: String,
    height: Dp,
    background: Color,
    content: Color,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val shape = MaterialTheme.shapes.medium
    BoxWithConstraints(
        modifier.height(height).clip(shape).background(background).rideClick(onClick = onClick).padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        val showIcon = maxWidth >= 144.dp && LocalDensity.current.fontScale <= 1.2f
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (showIcon) RideGlyph(icon, Modifier.size(21.dp), content)
            FittedText(label, 16.sp, color = content)
        }
    }
}

/** The four time-critical marks use fixed positions, even as the last tap and the measurements change. */
@Composable
internal fun EventPad(
    session: String,
    lastTap: String?,
    keyHeight: Dp,
    onTaps: () -> Unit,
    onMark: (Kind, String) -> Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    var note by rememberSaveable(session) { mutableStateOf("") }
    var showNote by rememberSaveable(session) { mutableStateOf(false) }
    var showHelp by rememberSaveable(session) { mutableStateOf(false) }
    var failed by remember(session) { mutableStateOf(false) }
    fun mark(kind: Kind, withNote: Boolean = false) {
        failed = !onMark(kind, if (withNote) note else "")
        if (!failed && withNote) {
            note = ""
            showNote = false
        }
    }
    Column(modifier) {
        Row(
            Modifier.fillMaxWidth().height(48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier.weight(1f).height(48.dp).clip(MaterialTheme.shapes.small).rideClick("Open all taps", onTaps)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                RideGlyph(if (failed) RideIcon.Alert else RideIcon.Taps, Modifier.size(17.dp), if (failed) colors.error else colors.primary)
                Text(
                    if (failed) "Tap not saved" else lastTap ?: "Nothing marked yet",
                    Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                    color = if (failed) colors.error else colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall,
                )
                Text("All taps", style = MaterialTheme.typography.labelLarge, color = colors.primary, maxLines = 1)
            }
            RideIconButton(RideIcon.Info, "What the event buttons mean", { showHelp = true })
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                EventKey(RideIcon.Halt, "Train stopped", keyHeight, colors.primary, colors.onPrimary, Modifier.weight(1f)) {
                    mark(Kind.KIND_TRAIN_STOPPED)
                }
                EventKey(RideIcon.Depart, "Train started", keyHeight, colors.primary, colors.onPrimary, Modifier.weight(1f)) {
                    mark(Kind.KIND_TRAIN_STARTED)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                EventKey(RideIcon.OpenDoors, "Doors opening", keyHeight, colors.primaryContainer, colors.onPrimaryContainer, Modifier.weight(1f)) {
                    mark(Kind.KIND_DOORS_OPEN)
                }
                EventKey(RideIcon.ShutDoors, "Doors closed", keyHeight, colors.primaryContainer, colors.onPrimaryContainer, Modifier.weight(1f)) {
                    mark(Kind.KIND_DOORS_CLOSED)
                }
            }
            Surface(shape = MaterialTheme.shapes.medium) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    EventKey(RideIcon.Board, "Boarded", 48.dp, Color.Transparent, colors.onSurface, Modifier.weight(1f)) {
                        mark(Kind.KIND_BOARDED)
                    }
                    EventKey(RideIcon.Alight, "Alighted", 48.dp, Color.Transparent, colors.onSurface, Modifier.weight(1f)) {
                        mark(Kind.KIND_ALIGHTED)
                    }
                    EventKey(RideIcon.Plus, "Add details", 48.dp, Color.Transparent, colors.primary, Modifier.weight(1.25f)) {
                        showNote = true
                    }
                }
            }
        }
    }
    if (showNote) {
        RideSheet("Add details", { showNote = false }) {
            OutlinedTextField(
                note,
                { note = it },
                label = { Text("Station, car number, or note") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            if (failed) Text("Tap not saved", color = colors.error)
            HapticButton(onClick = { mark(Kind.KIND_AT_STATION, true) }, Modifier.fillMaxWidth()) { Text("At station") }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HapticOutlinedButton(onClick = { mark(Kind.KIND_NOTE, true) }) { Text("Add note") }
                HapticOutlinedButton(onClick = { mark(Kind.KIND_CAR_NUMBER, true) }) { Text("Car number") }
            }
        }
    }
    if (showHelp) {
        RideSheet("Event help", { showHelp = false }) { EventHelp() }
    }
}

@Composable
private fun EventHelp() {
    Text(
        "Tap these as things happen: each marks the moment in the recording, " +
            "so speeds can be matched to real events afterwards.",
    )
    Text("Train stopped · Train started", style = MaterialTheme.typography.titleMedium)
    Text("The moment the train comes to a stop, and the moment it starts moving again, anywhere, not just at stations.")
    Text("Doors opening · Doors closed", style = MaterialTheme.typography.titleMedium)
    Text(
        "Tap as the doors start to open, and once they've finished closing. " +
            "The train stops a few seconds before the first and leaves a few seconds after the second, " +
            "so together they bracket each stop.",
    )
    Text("Boarded · Alighted", style = MaterialTheme.typography.titleMedium)
    Text("You got on or off a train.")
    Text("Add details", style = MaterialTheme.typography.titleMedium)
    Text("To mark a station, open Add details, type its name if you like, then tap At station. Add note and Car number are there too.")
    Text(
        "Anything else worth knowing later, e.g. \"screen on for beacons\" or \"phone in pocket\". " +
            "For the car you're in, type the number on its end or by the doors (e.g. 4123), then tap Car number: " +
            "it ties the car to its beacon.",
    )
}
