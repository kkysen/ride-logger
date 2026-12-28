package dev.khyber.ride

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import uniffi.ride_ffi.LiveStop
import uniffi.ride_ffi.RideClock
import uniffi.ride_ffi.TimelineSegment

/** A stop's parts (s), as far as they're known by [end]: the whole, to the doors opening, them open, and from their closing. */
internal class StopParts(val whole: Double, val toOpen: Double?, val open: Double?, val toMove: Double?)

internal fun stopParts(stop: LiveStop, end: Long): StopParts {
    val until = stop.departedNs ?: stop.leftNs ?: end
    fun seconds(from: Long, to: Long) = maxOf(0L, to - from) / 1e9
    return StopParts(
        seconds(stop.stoppedNs, until),
        stop.doorsOpenNs?.let { seconds(stop.stoppedNs, it) },
        stop.doorsOpenNs?.let { seconds(it, minOf(stop.doorsClosedNs ?: until, until)) },
        stop.doorsClosedNs?.let { closed -> stop.departedNs?.let { seconds(closed, it) } },
    )
}

/** All layers and gestures share the same inner bounds, including on a phone with larger text. */
internal class GraphDrawing(
    private val range: GraphRange,
    private val text: TextMeasurer,
    private val style: TextStyle,
    private val stops: List<LiveStop>,
    private val taps: List<TapMark>,
    private val end: Long,
    private val cursor: Long?,
    private val ink: Color,
    private val tap: Color,
    private val left: Float,
    private val right: Float,
) {
    fun plotWidth(width: Int) = (width - left - right).toDouble().coerceAtLeast(1.0)

    fun fraction(x: Float, width: Int) = ((x - left) / plotWidth(width)).coerceIn(0.0, 1.0)

    private fun DrawScope.x(ns: Long) = left + (size.width - left - right) * range.fraction(ns).toFloat()

    fun plot(
        scope: DrawScope,
        samples: List<LiveSeries.Sample>,
        color: Color,
        signed: Boolean,
        labels: Boolean,
    ) = with(scope) {
        val edge = size.width - right
        if (edge <= left || size.height <= 0f) return@with
        val points = envelope(
            samples,
            { if (signed) Units.accel(it.accelMps2) else Units.speed(it.speedMps) },
            range, (edge - left).toInt(),
        )
        val labelHeight = text.measure("0", style).size.height.toFloat() + 3.dp.toPx()
        val room = labels && size.height >= labelHeight * 8
        val stopRow = room && stops.isNotEmpty()
        val tapRow = room && taps.isNotEmpty()
        // A stop's name, over two lines if it has to be, and under it how long the stop was.
        val top = labelHeight * (if (stopRow) 3.4f else 0.5f)
        val bottom = size.height - labelHeight * (if (tapRow) 1.5f else 0.5f)
        val h = bottom - top
        if (h <= 0f) return@with
        val scale = graphScale(points, signed, (h / (1.5f * labelHeight)).toInt().coerceIn(2, 5))
        fun y(value: Double) = top + h * scale.fraction(value).toFloat()

        for (i in scale.bottom..scale.steps) {
            val v = i * scale.step
            val gy = y(v)
            drawLine(
                ink.copy(alpha = if (i == 0) 0.25f else 0.10f),
                Offset(left, gy), Offset(edge, gy), 1.dp.toPx(),
            )
            if (i == 0 && h < labelHeight * (if (signed) 2 else 1)) continue
            val label = text.measure(if (scale.step >= 1) "%.0f".format(v) else "%.1f".format(v), style)
            drawText(label, topLeft = Offset(left - 7.dp.toPx() - label.size.width, gy - label.size.height / 2f))
        }

        // Draw dwell and the doors' open interval behind the trace. Closed doors outside the
        // viewport must not leave a one-pixel sliver on its left or right boundary.
        var next = left
        for (stop in stops) {
            val until = stop.departedNs ?: stop.leftNs ?: end
            val startX = x(stop.stoppedNs).coerceIn(left, edge)
            val endX = x(until).coerceIn(left, edge)
            drawRect(color.copy(alpha = 0.08f), Offset(startX, top), Size(maxOf(1f, endX - startX), h))
            stop.doorsOpenNs?.let {
                val opened = x(it).coerceIn(left, edge)
                val closed = x(stop.doorsClosedNs ?: until).coerceIn(left, edge)
                if (opened < closed) drawRect(
                    color.copy(alpha = 0.14f), Offset(opened, top), Size(closed - opened, h),
                )
            }
            if (!stopRow || endX < left || startX > edge) continue
            val parts = stopParts(stop, end)
            drawParts(stop, parts, until, top)
            val duration = clockDuration(parts.whole)
            // Without room for its name, a stop still has its time.
            for (words in listOf("${stop.station ?: "Stop"}\n$duration", duration)) {
                val label = text.measure(
                    words,
                    style.copy(textAlign = TextAlign.Center, lineHeight = style.fontSize * 1.15f),
                    overflow = TextOverflow.Ellipsis,
                    constraints = Constraints(maxWidth = 68.dp.roundToPx()),
                    maxLines = 3,
                )
                val width = label.size.width
                // By its stop, or not at all: at one further along, it would seem to be that one's.
                val at = ((startX + endX - width) / 2).coerceIn(left, maxOf(left, edge - width))
                if (at < next) continue
                drawText(label, topLeft = Offset(at, top - 3.dp.toPx() - label.size.height))
                next = at + width + 5.dp.toPx()
                break
            }
        }

        next = left
        val markStyle = style.copy(color = tap)
        for (mark in taps) {
            val tx = x(mark.ns)
            drawLine(tap.copy(alpha = 0.3f), Offset(tx, top), Offset(tx, bottom), 1.dp.toPx())
            if (!tapRow || tx < next) continue
            val label = text.measure(mark.label, markStyle, maxLines = 1)
            if (next > edge - label.size.width) continue
            val labelX = (tx - label.size.width / 2f).coerceIn(next, edge - label.size.width)
            drawText(label, topLeft = Offset(labelX, size.height - label.size.height))
            next = labelX + label.size.width + 8.dp.toPx()
        }

        val line = Path()
        val fill = Path()
        var previous: Offset? = null
        var single = false
        fun finish() {
            val last = previous ?: return
            fill.lineTo(last.x, y(0.0))
            fill.close()
            if (single) drawCircle(color, 2.dp.toPx(), last)
        }
        for (point in points) {
            val p = Offset(x(point.ns), y(point.value))
            if (point.startsLine) {
                finish()
                line.moveTo(p.x, p.y)
                fill.moveTo(p.x, y(0.0))
            } else {
                line.lineTo(p.x, p.y)
            }
            single = point.startsLine
            fill.lineTo(p.x, p.y)
            previous = p
        }
        finish()
        val shade = color.copy(alpha = 0.23f)
        val clear = color.copy(alpha = 0.015f)
        drawPath(
            fill, Brush.verticalGradient(
                if (signed) listOf(shade, clear, shade) else listOf(shade, clear),
                startY = top, endY = bottom,
            ),
        )
        drawPath(line, color, style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        // Most door taps are at zero speed, so the trace would cover their markers.
        for (mark in taps) drawCircle(tap, 2.5.dp.toPx(), Offset(x(mark.ns), bottom))

        val marker = if (cursor != null) {
            drawLine(ink.copy(alpha = 0.65f), Offset(x(cursor), top), Offset(x(cursor), bottom), 1.25.dp.toPx())
            samples.sampleNear(cursor)?.let {
                val v = if (signed) Units.accel(it.accelMps2) else Units.speed(it.speedMps)
                if (v.isFinite()) Offset(x(cursor), y(v)) else null
            }
        } else {
            previous
        }
        if (marker != null) {
            drawCircle(color.copy(alpha = 0.17f), 7.dp.toPx(), marker)
            drawCircle(color, 3.5.dp.toPx(), marker)
        }
    }

    /** How long to the doors opening, how long they were open, and from their closing, each over its part if it fits. */
    private fun DrawScope.drawParts(stop: LiveStop, parts: StopParts, until: Long, top: Float) {
        val opened = stop.doorsOpenNs ?: return
        val closed = stop.doorsClosedNs ?: until
        val spans = listOf(
            Triple(stop.stoppedNs, opened, parts.toOpen), Triple(opened, closed, parts.open), Triple(closed, until, parts.toMove),
        ).mapNotNull { (from, to, seconds) -> seconds?.let { Triple(x(from), x(to), text.measure(clockDuration(it), style)) } }
        // All or none, so a time is never taken for another part's.
        if (spans.any { (a, b, label) -> b - a < label.size.width + 4.dp.toPx() || a < left || b > size.width - right }) return
        for ((a, b, label) in spans) drawText(label, topLeft = Offset((a + b - label.size.width) / 2, top + 2.dp.toPx()))
    }

    fun strip(scope: DrawScope, timeline: List<TimelineSegment>, color: Color) = with(scope) {
        val edge = size.width - right
        if (left >= edge) return@with
        for (s in timeline) {
            if (s.endNs < range.start || s.startNs > range.end) continue
            val a = x(s.startNs).coerceIn(left, edge)
            val b = x(s.endNs).coerceIn(left, edge)
            val own = s.color?.let { Color(0xff000000L or it.toLong()) } ?: color
            val fill = if (s.walking) ink.copy(alpha = 0.08f) else own.copy(alpha = 0.24f)
            drawRect(fill, Offset(a, 0f), Size(maxOf(1f, b - a - 1.dp.toPx()), size.height))
            if (s.isLine) {
                bullet(s.label, own, (a + b) / 2, b - a)
                continue
            }
            val label = text.measure(s.label, style.copy(color = if (s.walking) ink else color))
            if (label.size.width + 4.dp.toPx() <= b - a) {
                drawText(label, topLeft = Offset((a + b - label.size.width) / 2, (size.height - label.size.height) / 2))
            }
        }
    }

    /** A line's name as on its trains and signs: in a circle of its color, or a pill if it's long. */
    private fun DrawScope.bullet(line: String, color: Color, middle: Float, room: Float) {
        // As the MTA does, black only on the yellow lines.
        val on = if (color.luminance() > 0.4f) Color.Black else Color.White
        val name = text.measure(line, style.copy(color = on, fontWeight = FontWeight.Bold))
        val high = size.height - 1.dp.toPx()
        val wide = maxOf(high, name.size.width + 10.dp.toPx())
        if (wide > room) return
        drawRoundRect(
            color, Offset(middle - wide / 2, (size.height - high) / 2), Size(wide, high), CornerRadius(high / 2),
        )
        drawText(name, topLeft = Offset(middle - name.size.width / 2f, (size.height - name.size.height) / 2f))
    }

    /** Rust supplies round clock minutes. At closer zoom, round to seconds in the same zone. */
    fun timeAxis(scope: DrawScope, clock: RideClock, offset: Long) = with(scope) {
        val w = size.width - left - right
        if (w <= 0f) return@with
        val startMs = offset + range.start / 1_000_000
        val endMs = offset + range.end / 1_000_000
        val seconds = range.span < 2 * MINUTE_NS
        val sample = if (seconds) "12:59:59 pm" else "12:59 pm"
        val count = (w / (text.measure(sample, style).size.width + 8.dp.toPx())).toInt().coerceAtLeast(2)
        val times = if (seconds) {
            val step = (listOf(1, 2, 5, 10, 15, 30).firstOrNull { (endMs - startMs) / (it * 1000L) < count } ?: 60) * 1000L
            val first = (startMs + step - 1) / step * step
            (first..endMs step step).toList()
        } else {
            clock.ticks(startMs, endMs, count.toUInt())
        }
        val inset = minOf(12.dp.toPx(), size.width / 2)
        var next = inset
        for (ms in times) {
            val tx = x((ms - offset) * 1_000_000)
            val label = text.measure(if (seconds) clock.time(ms) else clock.timeHm(ms), style)
            val lx = (tx - label.size.width / 2f).coerceIn(inset, maxOf(inset, size.width - inset - label.size.width))
            if (lx < next) continue
            drawLine(ink.copy(alpha = 0.25f), Offset(tx, 0f), Offset(tx, 3.dp.toPx()), 1.dp.toPx())
            drawText(label, topLeft = Offset(lx, 4.dp.toPx()))
            next = lx + label.size.width + 6.dp.toPx()
        }
    }
}
