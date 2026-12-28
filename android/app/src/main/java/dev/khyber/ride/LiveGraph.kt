package dev.khyber.ride

import android.os.SystemClock
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.abs
import uniffi.ride_ffi.LiveStop
import uniffi.ride_ffi.RideClock
import uniffi.ride_ffi.TimelineSegment

private val durations = listOf(5 * MINUTE_NS, 15 * MINUTE_NS, 60 * MINUTE_NS, Long.MAX_VALUE)
private val labels = listOf("5m", "15m", "1h", "All")
private val ranges = listOf("last 5 minutes", "last 15 minutes", "last hour", "whole ride")
private const val FOLLOW = -1L

@Composable
fun LiveGraphPanel(compact: Boolean) {
    val samples by LiveSeries.samples.collectAsStateWithLifecycle()
    val stops by LiveSeries.stops.collectAsStateWithLifecycle()
    val timeline by LiveSeries.timeline.collectAsStateWithLifecycle()
    val marks by RecorderService.marks.collectAsStateWithLifecycle()
    val state by RecorderService.state.collectAsStateWithLifecycle()
    val taps = remember(marks) {
        marks.filterNot { it.deleted }.map {
            TapMark(it.receivedNs, it.wallMs, kindLabel(it.kind) + if (it.text.isEmpty()) "" else ": ${it.text}")
        }
    }
    // After Stop, reopening this graph must still show the last minutes of the ride.
    val offset = remember(state.recording, state.sessionId) {
        if (state.recording) null else System.currentTimeMillis() - SystemClock.elapsedRealtime()
    }
    SpeedGraphPanel(samples, stops, timeline, offset, rememberLiveClock(), compact, taps)
}

/** A speed graph on the recorder, with acceleration, ride segments, and range controls when expanded. */
@Composable
fun SpeedGraphPanel(
    samples: List<LiveSeries.Sample>,
    stops: List<LiveStop>,
    timeline: List<TimelineSegment>,
    pastClockOffsetMs: Long?,
    clock: RideClock,
    compact: Boolean = false,
    taps: List<TapMark> = emptyList(),
) {
    if (samples.size < 2 || samples.last().elapsedRealtimeNs <= samples.first().elapsedRealtimeNs) {
        Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
            Text(
                if (pastClockOffsetMs == null) "Waiting for live data" else "No speeds on this ride.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        return
    }

    val initial = if (compact) 0 else if (pastClockOffsetMs == null) 1 else durations.lastIndex
    var window by rememberSaveable(compact) { mutableIntStateOf(initial) }
    var zoomedSpan by rememberSaveable(compact) { mutableLongStateOf(0) }
    var pinnedEnd by rememberSaveable(compact) { mutableLongStateOf(FOLLOW) }
    var cursor by rememberSaveable(compact) { mutableLongStateOf(FOLLOW) }
    fun reset() {
        zoomedSpan = 0
        pinnedEnd = FOLLOW
        cursor = FOLLOW
    }

    val now = SystemClock.elapsedRealtimeNanos()
    val offset = pastClockOffsetMs ?: (System.currentTimeMillis() - now / 1_000_000)
    val end = if (pastClockOffsetMs == null) maxOf(now, samples.last().elapsedRealtimeNs) else samples.last().elapsedRealtimeNs
    val ride = GraphRange(samples.first().elapsedRealtimeNs, end)
    val range = ride.showing(zoomedSpan.takeIf { it > 0 } ?: durations[window], pinnedEnd.takeUnless { it == FOLLOW })
    val visible = range.samplesIn(samples)
    val shownStops = stops.filter { (it.departedNs ?: it.leftNs ?: end) >= range.start && it.stoppedNs <= range.end }
    val shownTaps = taps.filter { it.ns in range.start..range.end }
    val selected = cursor.takeIf { it in range.start..range.end }
    val sample = if (selected != null) visible.sampleNear(selected) else visible.lastOrNull()
    val time = selected ?: sample?.elapsedRealtimeNs ?: range.end
    val timeText = clock.time(offset + time / 1_000_000)
    val details = selectionLabel(time, shownStops, shownTaps, end)
        ?: timeline.firstOrNull { time in it.startNs..it.endNs }?.label
    val speed = sample?.speedMps?.takeIf { it.isFinite() }?.let { "%.1f ${Units.speedUnit}".format(Units.speed(it)) } ?: "No data"
    val acceleration = sample?.accelMps2?.takeIf { it.isFinite() }?.let { "%+.2f ${Units.accelUnit}".format(Units.accel(it)) } ?: "No data"

    val colors = MaterialTheme.colorScheme
    val text = rememberTextMeasurer()
    val density = LocalDensity.current
    val axisStyle = TextStyle(color = colors.onSurfaceVariant, fontSize = 11.sp, fontFeatureSettings = "tnum")
    val axisHeight = with(density) { text.measure("0", axisStyle).size.height.toDp() + 6.dp }
    val graph = GraphDrawing(
        range, text, axisStyle, shownStops, shownTaps, end, selected,
        colors.onSurface, if (colors.surface.luminance() > 0.5f) Color(0xFF913990) else Color(0xFFF3A5F1),
        left = with(density) { text.measure("−0.0", axisStyle).size.width + 14.dp.toPx() },
        right = with(density) { 12.dp.toPx() },
    )

    val view = LocalView.current
    fun inspect(ns: Long) {
        pinnedEnd = range.end
        zoomedSpan = range.span
        cursor = ns
    }
    // A pointer gesture can last through many live updates. Read the latest geometry without restarting it.
    val tap by rememberUpdatedState { x: Float, width: Int ->
        val ns = range.timeAt(graph.fraction(x, width))
        view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
        if (selected != null && abs(selected - ns) <= range.span / 40) {
            reset()
        } else {
            val near = shownTaps.minByOrNull { abs(it.ns - ns) }?.takeIf { abs(it.ns - ns) <= range.span / 50 }
            inspect(near?.ns ?: visible.sampleNear(ns)?.elapsedRealtimeNs ?: ns)
        }
    }
    val transform by rememberUpdatedState { x: Float, dx: Float, zoom: Float, width: Int ->
        val position = graph.fraction(x, width)
        if (zoom == 1f && (selected != null || range == ride || compact)) {
            inspect(range.timeAt(graph.fraction(x + dx, width)))
        } else {
            val moved = range.transform(ride, position, dx / graph.plotWidth(width), zoom.toDouble())
            zoomedSpan = moved.span
            pinnedEnd = if (moved.end == ride.end) FOLLOW else moved.end
            cursor = FOLLOW
        }
    }
    val gestures = Modifier
        .pointerInput(Unit) {
            detectTapGestures(onTap = { tap(it.x, size.width) }, onDoubleTap = { reset() })
        }
        .pointerInput(Unit) {
            detectTransformGestures { centroid, pan, zoom, _ ->
                transform(centroid.x, pan.x, zoom, size.width)
            }
        }
    val inspectable = gestures.semantics {
        contentDescription = "Speed $speed · Acceleration $acceleration · $timeText" + (details?.let { " · $it" } ?: "")
        progressBarRangeInfo = ProgressBarRangeInfo(range.fraction(time).toFloat(), 0f..1f)
        setProgress {
            inspect(range.timeAt(it.toDouble()))
            true
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) {
        val room = maxHeight
        val spacious = room >= 405.dp
        val minHeight = if (compact) 0.dp else 220.dp + axisHeight * 4
        val scroll = if (room < minHeight) Modifier.verticalScroll(rememberScrollState()) else Modifier
        Column(Modifier.fillMaxWidth().then(scroll).height(maxOf(room, minHeight))) {
            if (!compact) {
                RangePicker(window, zoomedSpan > 0 || pinnedEnd != FOLLOW, selected != null, {
                    reset()
                    window = it
                }, ::reset)
                if (room >= minHeight || selected != null) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 14.dp).height(axisHeight * 2),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            if (selected == null) "Tap or drag to inspect" else details.orEmpty(),
                            Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant,
                        )
                        Text(timeText, style = MaterialTheme.typography.labelMedium, color = colors.onSurface)
                    }
                }
                if (timeline.isNotEmpty() && spacious) {
                    Canvas(Modifier.fillMaxWidth().height(axisHeight).then(gestures)) {
                        graph.strip(this, timeline, colors.primary)
                    }
                }
                PlotHeading("Speed", speed, colors.primary)
            }
            val showLabels = !compact && spacious
            val speedColor = colors.primary
            Canvas(Modifier.fillMaxWidth().weight(1f).clipToBounds().then(inspectable)) {
                graph.plot(this, visible, speedColor, signed = false, labels = showLabels)
            }
            if (!compact) {
                PlotHeading("Acceleration", acceleration, colors.tertiary, if (spacious) "Negative is braking" else null)
                val accelColor = colors.tertiary
                Canvas(Modifier.fillMaxWidth().weight(1f).clipToBounds().then(gestures)) {
                    graph.plot(this, visible, accelColor, signed = true, labels = false)
                }
            }
            if (room > axisHeight * 2) {
                Canvas(Modifier.fillMaxWidth().height(axisHeight).then(gestures)) {
                    graph.timeAxis(this, clock, offset)
                }
            }
        }
        if (compact && selected != null) {
            Surface(
                Modifier.align(Alignment.TopEnd),
                color = colors.surfaceContainerHigh,
                shape = RoundedCornerShape(12.dp),
            ) {
                Row(Modifier.padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column {
                        Text(speed, style = MaterialTheme.typography.labelLarge, color = colors.primary)
                        Text(timeText, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                    }
                    RideIconButton(RideIcon.Close, "Clear selected time", ::reset)
                }
            }
        }
    }
}

@Composable
private fun RangePicker(window: Int, changed: Boolean, selected: Boolean, onPick: (Int) -> Unit, reset: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Surface(Modifier.weight(1f), shape = RoundedCornerShape(14.dp), color = colors.surfaceContainer) {
            Row(Modifier.selectableGroup().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                labels.forEachIndexed { index, label ->
                    val active = index == window
                    Box(
                        Modifier.weight(1f).height(48.dp).clip(RoundedCornerShape(12.dp))
                            .selectable(active, role = Role.Tab, onClick = hapticClick { onPick(index) })
                            .semantics { contentDescription = "Show ${ranges[index]}" },
                        contentAlignment = Alignment.Center,
                    ) {
                        Surface(
                            Modifier.fillMaxWidth().height(38.dp),
                            shape = RoundedCornerShape(11.dp),
                            color = if (active) colors.primary else Color.Transparent,
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(label, color = if (active) colors.onPrimary else colors.onSurfaceVariant,
                                    style = MaterialTheme.typography.labelLarge, maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
        RideIconButton(
            if (selected) RideIcon.Close else RideIcon.Fit,
            if (selected) "Clear selected time" else "Reset",
            reset,
            enabled = changed,
        )
    }
}

@Composable
private fun PlotHeading(label: String, value: String, color: Color, hint: String? = null) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = color, maxLines = 1)
        Text(hint.orEmpty(), Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
            color = color, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

private fun selectionLabel(ns: Long, stops: List<LiveStop>, taps: List<TapMark>, end: Long): String? {
    val event = taps.minByOrNull { abs(it.ns - ns) }?.takeIf { abs(it.ns - ns) < 500_000_000L }
    val stop = stops.firstOrNull { ns in it.stoppedNs..(it.departedNs ?: it.leftNs ?: end) }
    val dwell = stop?.let { clockDuration(((it.departedNs ?: it.leftNs ?: end) - it.stoppedNs) / 1e9) }
    val doors = stop?.doorsOpenNs?.let { clockDuration(((stop.doorsClosedNs ?: stop.departedNs ?: stop.leftNs ?: end) - it) / 1e9) }
    return listOfNotNull(
        event?.label, stop?.let { it.station ?: "Stop" }, dwell?.let { "Dwell $it" }, doors?.let { "Doors $it" },
    ).joinToString(" · ").ifEmpty { null }
}
