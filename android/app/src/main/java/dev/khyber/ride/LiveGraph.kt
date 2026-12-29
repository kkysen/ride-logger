package dev.khyber.ride

import android.os.SystemClock
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableLongState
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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

/** No time picked on a past ride (see [SpeedGraphPanel] and [TrackMapPanel]). */
internal const val NO_TIME = FOLLOW

@Composable
fun LiveGraphPanel(compact: Boolean, showTaps: Boolean = true) {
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
    SpeedGraphPanel(samples, stops, timeline, offset, rememberLiveClock(), compact, if (showTaps) taps else emptyList())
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
    picked: MutableLongState? = null,
    whereabouts: (Long) -> String? = { null },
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
    val own = rememberSaveable(compact) { mutableLongStateOf(FOLLOW) }
    var cursor by picked ?: own
    var heldEnd by rememberSaveable(compact) { mutableLongStateOf(FOLLOW) }
    var heldSpan by rememberSaveable(compact) { mutableLongStateOf(0) }
    fun clear() {
        cursor = FOLLOW
        heldSpan = 0
    }
    fun reset() {
        zoomedSpan = 0
        pinnedEnd = FOLLOW
        clear()
    }

    val now = SystemClock.elapsedRealtimeNanos()
    val offset = pastClockOffsetMs ?: (System.currentTimeMillis() - now / 1_000_000)
    val end = if (pastClockOffsetMs == null) maxOf(now, samples.last().elapsedRealtimeNs) else samples.last().elapsedRealtimeNs
    val ride = GraphRange(samples.first().elapsedRealtimeNs, end)
    val viewport = ride.showing(zoomedSpan.takeIf { it > 0 } ?: durations[window], pinnedEnd.takeUnless { it == FOLLOW })
    val held = if (heldSpan > 0) ride.showing(heldSpan, heldEnd) else viewport
    val range = when (cursor) {
        FOLLOW -> viewport
        in held.start..held.end -> held
        // Picked on the map or from a stat.
        else -> ride.showing(held.span, cursor + held.span / 2)
    }
    val visible = range.samplesIn(samples)
    val shownStops = remember(stops, range, end) {
        stops.mapIndexedNotNull { i, s ->
            if (s.stoppedNs > range.end) null
            else GraphStop(s, end, i == stops.lastIndex).takeIf { it.until >= range.start }
        }
    }
    val shownTaps = taps.filter { it.ns in range.start..range.end }
    val selected = cursor.takeIf { it in range.start..range.end }
    val sample = if (selected != null) visible.sampleNear(selected) else visible.lastOrNull()
    val time = selected ?: sample?.elapsedRealtimeNs ?: range.end
    val timeText = clock.time(offset + time / 1_000_000)
    val stop = shownStops.lastOrNull { time in it.start..it.until }
    val timings = stop?.let { stopTimings(it) }.orEmpty()
    val event = shownTaps.minByOrNull { abs(it.ns - time) }?.takeIf { abs(it.ns - time) < 500_000_000L }
    val details = listOfNotNull(stop?.let { it.stop.station ?: "Stop" }, event?.label).joinToString(" · ").ifEmpty { null }
        ?: selected?.let(whereabouts)
        ?: timeline.firstOrNull { time in it.startNs..it.endNs }?.label
    val speed = sample?.speedMps?.takeIf { it.isFinite() }?.let { "%.1f ${Units.speedUnit}".format(Units.speed(it)) } ?: "No data"
    val acceleration = sample?.accelMps2?.takeIf { it.isFinite() }?.let { "%+.2f ${Units.accelUnit}".format(Units.accel(it)) } ?: "No data"

    val colors = MaterialTheme.colorScheme
    val text = rememberTextMeasurer()
    val density = LocalDensity.current
    val axisStyle = TextStyle(color = colors.onSurfaceVariant, fontSize = 11.sp, fontFeatureSettings = "tnum")
    val axisHeight = with(density) { text.measure("0", axisStyle).size.height.toDp() + 10.dp }
    val graph = GraphDrawing(
        range, text, axisStyle, shownStops, shownTaps, selected,
        colors.onSurface, if (colors.surface.luminance() > 0.5f) Color(0xFF913990) else Color(0xFFF3A5F1),
        left = with(density) { text.measure("−0.0", axisStyle).size.width + 14.dp.toPx() },
        right = with(density) { 12.dp.toPx() },
    )

    val view = LocalView.current
    fun inspect(ns: Long) {
        // Closing the cursor returns to the same pan and zoom, or resumes following the live edge.
        heldEnd = range.end
        heldSpan = range.span
        cursor = ns
    }
    val dragToInspect = selected != null || range == ride || (compact && zoomedSpan == 0L)
    // A pointer gesture can last through many live updates. Read the latest geometry without restarting it.
    val tap by rememberUpdatedState { x: Float, width: Int ->
        val ns = range.timeAt(graph.fraction(x, width))
        view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
        if (selected != null && abs(selected - ns) <= minOf(range.span / 40, 5_000_000_000L)) {
            clear()
        } else {
            inspect(inspectTime(ns, visible, shownTaps, range.span / 50))
        }
    }
    val transform by rememberUpdatedState { previous: GraphRange?, x: Float, dx: Float, zoom: Float, width: Int, multi: Boolean ->
        val current = previous ?: range
        if (!multi && dragToInspect) {
            val ns = current.timeAt(graph.fraction(x + dx, width))
            inspect(inspectTime(ns, visible, shownTaps, current.span / 100))
            current
        } else {
            val moved = current.transform(ride, graph.fraction(x, width), dx / graph.plotWidth(width), zoom.toDouble())
            zoomedSpan = moved.span
            pinnedEnd = if (moved.end == ride.end) FOLLOW else moved.end
            clear()
            moved
        }
    }
    val gestures = Modifier
        .pointerInput(Unit) {
            detectTapGestures(onTap = { tap(it.x, size.width) }, onDoubleTap = {
                view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                reset()
            })
        }
        .pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                var multi = false
                var pan = Offset.Zero
                var zoom = 1f
                var current: GraphRange? = null
                do {
                    val event = awaitPointerEvent()
                    if (event.changes.any { it.isConsumed }) break
                    val fingers = event.changes.count { it.pressed && it.previousPressed }
                    if (fingers == 0 || (multi && fingers < 2)) break
                    multi = fingers >= 2
                    pan += event.calculatePan()
                    zoom *= event.calculateZoom()
                    if (current == null) {
                        // Leave vertical movement to the enclosing scroll view on short screens.
                        val pinch = abs(1f - zoom) * event.calculateCentroidSize(useCurrent = false)
                        if (maxOf(abs(pan.x), pinch) < viewConfiguration.touchSlop) continue
                        if (!multi && abs(pan.y) > abs(pan.x)) break
                    }
                    // Keep the gesture's own viewport. Several motion events can arrive between frames.
                    val x = event.calculateCentroid().x - pan.x
                    current = transform(current, x, pan.x, zoom, size.width, multi)
                    event.changes.forEach { it.consume() }
                    pan = Offset.Zero
                    zoom = 1f
                } while (event.changes.any { it.pressed })
            }
        }
    val inspectable = gestures.semantics {
        contentDescription = buildString {
            append("Speed $speed · Acceleration $acceleration · $timeText")
            details?.let { append(" · $it") }
            timings.forEach { append(" · ${it.description}") }
        }
        progressBarRangeInfo = ProgressBarRangeInfo(range.fraction(time).toFloat(), 0f..1f)
        setProgress {
            val ns = range.timeAt(it.toDouble())
            inspect(inspectTime(ns, visible, shownTaps, 0))
            true
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) {
        val room = maxHeight
        val spacious = room >= 405.dp
        val showTimings = !compact && selected != null && timings.isNotEmpty()
        val minHeight = if (compact) 0.dp else 112.dp + axisHeight * (if (showTimings) 8 else 6)
        val scroll = if (room < minHeight) Modifier.verticalScroll(rememberScrollState()) else Modifier
        Column(Modifier.fillMaxWidth().then(scroll).height(maxOf(room, minHeight))) {
            if (!compact) {
                val showHint = room >= minHeight + axisHeight * 2
                if (showHint || selected == null) {
                    RangePicker(window, zoomedSpan > 0 || pinnedEnd != FOLLOW) {
                        reset()
                        window = it
                    }
                }
                if (showHint || selected != null) {
                    Row(
                        Modifier.fillMaxWidth().padding(start = 14.dp).height(maxOf(axisHeight * 2, 48.dp)),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            when {
                                selected != null -> details.orEmpty()
                                dragToInspect -> "Tap or drag to inspect"
                                else -> "Pinch to zoom, drag to move, double-tap to zoom back out"
                            },
                            Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant,
                        )
                        Text(timeText, style = MaterialTheme.typography.labelMedium, color = colors.onSurface, maxLines = 1)
                        // Its place is kept, so the time beside it doesn't move.
                        if (selected != null) RideIconButton(RideIcon.Close, "Clear selected time", ::clear)
                        else Spacer(Modifier.width(48.dp))
                    }
                }
                if (timeline.isNotEmpty() && spacious) {
                    Canvas(Modifier.fillMaxWidth().height(axisHeight).then(gestures)) {
                        graph.strip(this, timeline, colors.primary)
                    }
                }
                if (showTimings) StopTimings(timings)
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
            if (room > axisHeight * 3) {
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
                    RideIconButton(RideIcon.Close, "Clear selected time", ::clear)
                }
            }
        }
    }
}

@Composable
private fun RangePicker(window: Int, changed: Boolean, onPick: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Surface(Modifier.weight(1f), shape = RoundedCornerShape(14.dp), color = colors.surfaceContainer) {
            Row(Modifier.selectableGroup().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                labels.forEachIndexed { index, label ->
                    val active = index == window && !changed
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
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (hint != null) {
                Text(hint, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        FittedText(value, 16.sp, color = color, weight = FontWeight.SemiBold)
    }
}

private class StopTiming(val label: String, val value: String, val description: String)

private fun stopTimings(stop: GraphStop): List<StopTiming> {
    fun timing(seconds: Double?, label: String, meaning: String = label) = seconds?.let {
        val value = clockDuration(it)
        StopTiming(label, value, "$meaning, $value")
    }
    return listOfNotNull(
        timing(stop.whole, "Total stop"),
        timing(stop.toOpen, "Doors opening", "Train stopping to doors opening"),
        timing(stop.open, "Doors open"),
        timing(stop.toMove, "To departure", "Doors closing to train moving"),
    )
}

@Composable
private fun StopTimings(timings: List<StopTiming>) {
    val colors = MaterialTheme.colorScheme
    Surface(color = colors.surfaceContainerLow) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 5.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            for (timing in timings) {
                Column(
                    Modifier.weight(1f).clearAndSetSemantics { contentDescription = timing.description },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        timing.label, style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant, textAlign = TextAlign.Center,
                    )
                    FittedText(timing.value, 15.sp, color = colors.primary)
                }
            }
        }
    }
}
