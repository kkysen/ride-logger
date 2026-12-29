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
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import uniffi.ride_ffi.LiveStop
import uniffi.ride_ffi.RideClock
import uniffi.ride_ffi.TimelineSegment

/**
 * The part of one stop we saw. A departure after a change of trains belongs to the next train.
 * An earlier stop without a departure mustn't cover every later stop on the graph.
 */
internal class GraphStop(val stop: LiveStop, end: Long, last: Boolean) {
    val start = stop.stoppedNs
    private val departure = stop.departedNs?.takeIf { stop.leftNs == null && it in start..end }
    val until = (stop.leftNs ?: departure ?: if (last) end else stop.doorsClosedNs ?: stop.doorsOpenNs ?: start)
        .coerceIn(start, maxOf(start, end))
    val opened = stop.doorsOpenNs?.takeIf { it in start..until }
    val closed = stop.doorsClosedNs?.takeIf { it in (opened ?: start)..until }
    val whole = departure?.let { (it - start) / 1e9 }
    val toOpen = opened?.let { (it - start) / 1e9 }
    val open = if (opened != null && closed != null) (closed - opened) / 1e9 else null
    val toMove = if (closed != null && departure != null) (departure - closed) / 1e9 else null
}

/** All layers and gestures share the same inner bounds, including on a phone with larger text. */
internal class GraphDrawing(
    private val range: GraphRange,
    private val text: TextMeasurer,
    private val style: TextStyle,
    private val stops: List<GraphStop>,
    private val taps: List<TapMark>,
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
        val room = labels && size.height >= labelHeight * (if (taps.isEmpty()) 6 else 7)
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
        val captions = mutableListOf<StopCaption>()
        for (stop in stops) {
            val startX = x(stop.start).coerceIn(left, edge)
            val endX = x(stop.until).coerceIn(left, edge)
            drawRect(color.copy(alpha = 0.08f), Offset(startX, top), Size(maxOf(1f, endX - startX), h))
            if (stop.opened != null && stop.closed != null) {
                val opened = x(stop.opened).coerceIn(left, edge)
                val closed = x(stop.closed).coerceIn(left, edge)
                if (opened < closed) drawRect(
                    color.copy(alpha = 0.14f), Offset(opened, top), Size(closed - opened, h),
                )
            }
            if (!stopRow) continue
            drawParts(stop, top)
            val duration = stop.whole?.let { text.measure(clockDuration(it), style) }
            val half = (duration?.size?.width ?: text.measure("0:00", style).size.width) / 2f
            if (edge - left < half * 2) continue
            val middle = ((startX + endX) / 2).coerceIn(left + half, edge - half)
            val previous = captions.lastOrNull()
            if (previous != null && middle - half < previous.middle + previous.half + 4.dp.toPx()) continue
            captions.add(StopCaption(stop.stop.station ?: "Stop", middle, half, duration))
        }
        drawCaptions(captions, top)

        var next = left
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

    private class StopCaption(val name: String, val middle: Float, val half: Float, val duration: TextLayoutResult?)

    /** Give the durations their places first. A long station name can wrap without displacing the next stop. */
    private fun DrawScope.drawCaptions(captions: List<StopCaption>, top: Float) {
        if (captions.isEmpty()) return
        val gap = 2.dp.toPx()
        val nameStyle = style.copy(textAlign = TextAlign.Center, lineHeight = style.fontSize * 1.15f, lineBreak = LineBreak.Heading)
        // Share the space between neighboring times in proportion to their names.
        // The names above the axes can also use the margins at either end of the graph.
        val widths = captions.map { text.measure(it.name, style, maxLines = 1).size.width.coerceAtLeast(1) }
        var a = 4.dp.toPx()
        for ((i, caption) in captions.withIndex()) {
            val middle = caption.middle
            val b = captions.getOrNull(i + 1)?.let {
                val available = (it.middle - it.half - middle - caption.half - 2 * gap).coerceAtLeast(0f)
                middle + caption.half + available * widths[i] / (widths[i] + widths[i + 1])
            } ?: size.width - 4.dp.toPx()
            val y = top - 3.dp.toPx()
            val duration = caption.duration
            if (duration != null) drawText(duration, topLeft = Offset(middle - caption.half, y - duration.size.height))
            val width = minOf(b - a, 100.dp.toPx()).toInt().coerceAtLeast(1)
            val name = text.measure(
                caption.name, nameStyle, overflow = TextOverflow.Ellipsis,
                constraints = Constraints(maxWidth = width), maxLines = 2,
            )
            val x = (middle - name.size.width / 2f).coerceIn(a, maxOf(a, b - name.size.width))
            if (duration == null || width >= 36.dp.roundToPx() || !name.hasVisualOverflow) {
                drawText(name, topLeft = Offset(x, y - (duration?.size?.height ?: 0) - name.size.height))
            }
            a = b + 2 * gap
        }
    }

    /** How long to the doors opening, how long they were open, and from their closing, each over its part if it fits. */
    private fun DrawScope.drawParts(stop: GraphStop, top: Float) {
        val opened = stop.opened ?: return
        val closed = stop.closed ?: return
        val spans = listOf(
            Triple(stop.start, opened, stop.toOpen), Triple(opened, closed, stop.open), Triple(closed, stop.until, stop.toMove),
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
        val name = text.measure(line, style.copy(color = bulletInk(color), fontWeight = FontWeight.Bold))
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

/** A bullet's text color, as the MTA does: black only on the yellow lines. */
internal fun bulletInk(color: Color) = if (color.luminance() > 0.4f) Color.Black else Color.White
