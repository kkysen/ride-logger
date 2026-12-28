package dev.khyber.ride

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.util.DisplayMetrics
import kotlin.math.ceil

/**
 * A station is a MapLibre symbol, so it competes for space with street names and other stations.
 * Drawing its text with Android also works on the very first ride without network fonts.
 */
internal data class StationLabel(val name: String, val routes: String, val colors: String) {
    companion object {
        /** The fields in the style's icon ID are separated by ASCII Unit Separator. */
        fun fromIcon(id: String): StationLabel? {
            if (!id.startsWith("station:")) return null
            val fields = id.removePrefix("station:").split('\u001f', limit = 3)
            return StationLabel(fields.first(), fields.getOrNull(1).orEmpty(), fields.getOrNull(2).orEmpty())
        }
    }

    /** Only for short route IDs with a matching color per route. Other lines keep their full text. */
    val badges: List<Pair<String, Int>> by lazy {
        val labels = routes.split(' ')
        val palette = colors.split(' ')
        if (labels.size != palette.size || labels.any { it.length !in 1..3 }) return@lazy emptyList()
        labels.zip(palette).map { (route, color) ->
            if (color.length != 7 || !color.startsWith('#')) return@lazy emptyList()
            val rgb = color.drop(1).toIntOrNull(16) ?: return@lazy emptyList()
            route to (rgb or Color.BLACK)
        }
    }

    /** Fixed 2x density bounds the memory used by labels, independently of the phone's resolution. */
    fun bitmap(dark: Boolean): Bitmap {
        val ink = if (dark) Color.WHITE else 0xff192a40.toInt()
        val halo = if (dark) 0xff101c2b.toInt() else Color.WHITE
        val title = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.DEFAULT_BOLD
            textSize = 24f
            strokeWidth = 7f
            strokeJoin = Paint.Join.ROUND
        }
        val maxWidth = 264
        val text = name.take(160)
        val nameWidth = ceil(title.measureText(text)).toInt().coerceIn(1, maxWidth)
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, title, nameWidth)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setBreakStrategy(Layout.BREAK_STRATEGY_BALANCED)
            .setIncludePad(false)
            .setMaxLines(2)
            .setEllipsize(TextUtils.TruncateAt.END)
            .build()
        val code = TextPaint(title).apply {
            textSize = 20f
            textAlign = Paint.Align.CENTER
        }
        val widths = badges.map { (route, _) -> maxOf(28, ceil(code.measureText(route)).toInt() + 12) }
        val badgesWidth = widths.sum() + (widths.size - 1) * 4
        val drawBadges = badges.isNotEmpty() && badgesWidth <= maxWidth
        val subtitle = TextUtils.ellipsize(routes.take(160), code, maxWidth.toFloat(), TextUtils.TruncateAt.END).toString()
        val routeWidth = if (drawBadges) badgesWidth else ceil(code.measureText(subtitle)).toInt()
        val height = layout.height + if (drawBadges) 34 else if (subtitle.isNotEmpty()) 28 else 0
        val width = maxOf(nameWidth, routeWidth) + 12
        val bitmap = Bitmap.createBitmap(width, height + 12, Bitmap.Config.ARGB_8888)
        bitmap.density = DisplayMetrics.DENSITY_XHIGH
        val canvas = Canvas(bitmap)
        fun outlined(paint: TextPaint, draw: () -> Unit) {
            paint.color = halo
            paint.style = Paint.Style.STROKE
            draw()
            paint.color = ink
            paint.style = Paint.Style.FILL
            draw()
        }
        canvas.translate(width / 2f, 6f)
        canvas.save()
        canvas.translate(-nameWidth / 2f, 0f)
        outlined(title) { layout.draw(canvas) }
        canvas.restore()
        if (drawBadges) {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            var left = -routeWidth / 2f
            val y = layout.height + 19f
            for ((i, badge) in badges.withIndex()) {
                val (route, color) = badge
                val right = left + widths[i]
                paint.color = halo
                canvas.drawRoundRect(left - 2f, y - 16f, right + 2f, y + 16f, 16f, 16f, paint)
                paint.color = color
                canvas.drawRoundRect(left, y - 14f, right, y + 14f, 14f, 14f, paint)
                code.color = if (Color.luminance(color) > 0.3f) Color.BLACK else Color.WHITE
                canvas.drawText(route, (left + right) / 2, y - (code.ascent() + code.descent()) / 2, code)
                left = right + 4
            }
        } else if (subtitle.isNotEmpty()) {
            outlined(code) { canvas.drawText(subtitle, 0f, layout.height + 22f, code) }
        }
        return bitmap
    }
}
