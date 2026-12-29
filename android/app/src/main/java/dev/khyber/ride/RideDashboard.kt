package dev.khyber.ride

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import uniffi.ride_ffi.Estimate
import uniffi.ride_ffi.RideStatus

@Composable
private fun RecordingTime(startedNs: Long, modifier: Modifier) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val elapsed by produceState(0L, startedNs, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val ms = ((SystemClock.elapsedRealtimeNanos() - startedNs) / 1_000_000).coerceAtLeast(0L)
                value = ms / 1000
                delay(1000 - ms % 1000)
            }
        }
    }
    val duration = clockDuration(elapsed.toDouble())
    Row(
        modifier.semantics(mergeDescendants = true) { contentDescription = "Recording time $duration" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Box(Modifier.size(9.dp).background(MaterialTheme.colorScheme.error, CircleShape))
        FittedText(duration, 16.sp, minSize = 11.sp)
    }
}

@Composable
private fun RecordingHeader(
    startedNs: Long,
    audio: Boolean,
    onAudio: (Boolean) -> Unit,
    onStop: () -> Unit,
    onRides: () -> Unit,
    onSettings: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
        RecordingTime(startedNs, Modifier.weight(1f).padding(start = 4.dp))
        RideIconButton(
            if (audio) RideIcon.Microphone else RideIcon.MicrophoneOff, if (audio) "Audio on" else "Audio off", { onAudio(!audio) },
            selected = audio,
        )
        RideIconButton(RideIcon.History, "Open past rides", onRides)
        RideIconButton(RideIcon.Settings, "Open settings", onSettings)
        Row(
            Modifier.padding(start = 4.dp).height(48.dp).clip(MaterialTheme.shapes.medium).background(colors.errorContainer)
                .rideClick("Stop recording", onStop).padding(horizontal = 13.dp),
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(12.dp).background(colors.error, RoundedCornerShape(3.dp)))
            Text("Stop", color = colors.error, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
internal fun RecordingScreen(
    state: RecorderService.State,
    plot: Plot,
    onSelect: (Plot) -> Unit,
    onExpand: () -> Unit,
    onAudio: (Boolean) -> Unit,
    onStop: () -> Unit,
    onRides: () -> Unit,
    onSettings: () -> Unit,
    onTaps: () -> Unit,
) {
    val estimate by LiveSpeed.estimate.collectAsStateWithLifecycle()
    val status by LiveSpeed.status.collectAsStateWithLifecycle()
    val failure by LiveSpeed.error.collectAsStateWithLifecycle()
    val problems by Health.problems.collectAsStateWithLifecycle()
    val marks by RecorderService.marks.collectAsStateWithLifecycle()
    val last = remember(marks) { marks.lastOrNull { !it.deleted } }
    val clock = rememberLiveClock()
    val lastTap = remember(last, clock) { last?.let { "${kindLabel(it.kind)} at ${clock.time(it.wallMs)}" } }
    var details by rememberSaveable(state.sessionId) { mutableStateOf(false) }
    var filming by rememberSaveable(state.sessionId) { mutableStateOf(false) }
    BackHandler(filming) { filming = false }
    RideDashboard(
        state, estimate, status, failure != null, problems.size + if (state.withoutLocation) 1 else 0, lastTap, plot,
        onSelect, onExpand, onAudio, onStop, onRides, onSettings, onTaps, { details = true }, RecorderService::addEvent,
        onCamera = { filming = true },
        camera = if (filming) ({ modifier -> LiveCamera({ filming = false }, modifier) }) else null,
    )
    if (details) {
        RideSheet("Details", { details = false }) {
            if (state.withoutLocation) Text("Without location, the ride still records other sensors.")
            RideDetails(state.sessionId, problems)
        }
    }
}

@Composable
internal fun RideDashboard(
    state: RecorderService.State,
    estimate: Estimate?,
    status: RideStatus?,
    failed: Boolean,
    problems: Int,
    lastTap: String?,
    plot: Plot,
    onSelect: (Plot) -> Unit,
    onExpand: () -> Unit,
    onAudio: (Boolean) -> Unit,
    onStop: () -> Unit,
    onRides: () -> Unit,
    onSettings: () -> Unit,
    onTaps: () -> Unit,
    onDetails: () -> Unit,
    onMark: (dev.khyber.ride.proto.ManualEvent.Kind, String) -> Boolean,
    onCamera: () -> Unit = {},
    /** Shown over the plot, or in a small window over the readings too, so the marks stay in reach. */
    camera: (@Composable (Modifier) -> Unit)? = null,
) {
    BoxWithConstraints(
        Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 12.dp).padding(bottom = 8.dp),
        contentAlignment = Alignment.TopCenter,
    ) {
        val wide = maxWidth >= 600.dp && (maxWidth > maxHeight || maxWidth >= 840.dp)
        val short = if (wide) maxHeight < 496.dp else maxHeight < 660.dp
        val keyHeight = when {
            wide && maxHeight >= 380.dp -> 76.dp
            wide && maxHeight < 310.dp -> 48.dp
            wide -> 60.dp
            maxHeight >= 745.dp -> 68.dp
            short -> 52.dp
            else -> 60.dp
        }
        // The plot yields space first. In a small split-screen window its tabs open the full viewer.
        val padHeight = keyHeight * 2 + 112.dp
        val minHeight = 56.dp + if (wide) padHeight else padHeight + 136.dp + 48.dp
        val scroll = if (maxHeight < minHeight) Modifier.verticalScroll(rememberScrollState()) else Modifier
        Column(
            Modifier.widthIn(max = if (wide) 1160.dp else 570.dp).fillMaxWidth()
                .then(scroll).height(maxOf(minHeight, maxHeight)),
        ) {
            RecordingHeader(state.startedNs, state.audio, onAudio, onStop, onRides, onSettings)
            val instrument = @Composable { modifier: Modifier ->
                Surface(modifier, shape = MaterialTheme.shapes.large) {
                    BoxWithConstraints {
                        val cameraOnly = camera != null && maxHeight < 380.dp
                        Column {
                            if (!cameraOnly) {
                                Readings(estimate, status, failed, problems, short, onDetails)
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            }
                            if (camera != null) camera(Modifier.fillMaxSize()) else BoxWithConstraints(Modifier.fillMaxSize()) {
                                val inline = maxHeight >= 146.dp
                                Column {
                                    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                        PlotTabs(plot, {
                                            onSelect(it)
                                            if (!inline) onExpand()
                                        }, Modifier.weight(1f))
                                        RideIconButton(RideIcon.Camera, "Film out the window", onCamera)
                                        RideIconButton(RideIcon.Expand, plot.expand, onExpand)
                                    }
                                    if (inline) LivePlot(plot, compact = true)
                                }
                            }
                        }
                    }
                }
            }
            val pad = @Composable { modifier: Modifier ->
                EventPad(state.sessionId.orEmpty(), lastTap, keyHeight, onTaps, onMark, modifier)
            }
            if (wide) {
                Row(
                    Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    instrument(Modifier.weight(1.15f).fillMaxHeight())
                    pad(Modifier.weight(1f))
                }
            } else {
                instrument(Modifier.fillMaxWidth().weight(1f))
                pad(Modifier.fillMaxWidth())
            }
        }
    }
}
