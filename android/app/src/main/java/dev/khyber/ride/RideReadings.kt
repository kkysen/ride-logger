package dev.khyber.ride

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import uniffi.ride_ffi.Estimate
import uniffi.ride_ffi.RideStatus

internal data class SpeedReading(val value: String, val uncertainty: String? = null)

/** When zero is plausible, show the upper bound, including the vehicle limit. */
internal fun Estimate.reading(): SpeedReading {
    if (stopped) return SpeedReading("0")
    val v = Units.speed(speedMps)
    val sigma = Units.speed(sigmaMps)
    if (!v.isFinite() || !sigma.isFinite()) return SpeedReading("–")
    if (v < sigma) {
        val limit = maxSpeedMps?.let(Units::speed) ?: Double.MAX_VALUE
        return SpeedReading("<${Units.speedText(minOf(v + sigma, limit))}")
    }
    return SpeedReading(Units.speedText(v), "±${Units.speedText(sigma)}")
}

private fun Estimate?.gnssLabel() = this?.sinceGnssS?.let {
    if (it < 3) "GNSS live" else "No GNSS for ${clockDuration(it)}"
} ?: "Waiting for GNSS"

private fun RideStatus.locationLabel(): String {
    val lines = route?.let { " ($it train)" } ?: lines.joinToString("/", " (", ")").takeIf { lines.isNotEmpty() }.orEmpty()
    val where = station?.let { (if (atStation) " · at " else " · near ") + it + lines }.orEmpty()
    return mode + where
}

private fun RideStatus.stopLabel(): String? {
    val transfer = transferS?.let { "transfer ${clockDuration(it)}" }
    val stopped = stoppedS ?: return transfer
    val doors = doorsOpenS?.let { " · doors open ${clockDuration(it)}" }
        ?: doorsWereOpenS?.let { " · doors were open ${clockDuration(it)}" }
        ?: ""
    return "stopped ${clockDuration(stopped)}$doors"
}

@Composable
internal fun FittedText(
    value: String,
    maxSize: TextUnit,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.onSurface,
    minSize: TextUnit = 12.sp,
    weight: FontWeight = FontWeight.SemiBold,
) {
    BasicText(
        value,
        modifier,
        style = TextStyle(color = color, fontWeight = weight, fontFeatureSettings = "tnum"),
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
        autoSize = TextAutoSize.StepBased(minFontSize = minSize, maxFontSize = maxSize, stepSize = 1.sp),
    )
}

@Composable
private fun Metric(label: String, value: String, color: Color, short: Boolean) {
    Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    FittedText(value, if (short) 18.sp else 22.sp, color = color)
}

/** The reading and tap pad stay put while the station, data sources, and health messages change. */
@Composable
internal fun Readings(
    estimate: Estimate?,
    status: RideStatus?,
    failed: Boolean,
    problems: Int,
    short: Boolean,
    onDetails: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val speed = estimate?.reading() ?: SpeedReading("–")
    val average = estimate?.averageMps?.takeIf { it.isFinite() }?.let { Units.speedText(Units.speed(it)) } ?: "–"
    val acceleration = estimate?.accelMps2?.takeIf { it.isFinite() }?.let { "%+.2f".format(Units.accel(it)) } ?: "–"
    val unit = Units.speedUnit
    Column(
        Modifier.fillMaxWidth().rideClick("Open ride details", onDetails).padding(horizontal = if (short) 14.dp else 18.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().height(if (short) 94.dp else 122.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1.25f)) {
                FittedText(
                    speed.value,
                    if (short) 58.sp else 78.sp,
                    Modifier.height(if (short) 66.dp else 88.dp).semantics {
                        contentDescription = "Speed ${speed.value} $unit " + speed.uncertainty.orEmpty()
                    },
                    color = colors.primary,
                    minSize = 22.sp,
                    weight = FontWeight.Bold,
                )
                FittedText(
                    listOfNotNull(unit, speed.uncertainty).joinToString("   "),
                    17.sp,
                    Modifier.padding(start = 3.dp),
                    color = colors.onSurfaceVariant,
                    weight = FontWeight.Medium,
                )
            }
            Box(Modifier.width(1.dp).height(if (short) 64.dp else 82.dp).background(colors.outlineVariant))
            Column(
                Modifier.weight(1f).padding(start = if (short) 12.dp else 18.dp),
                verticalArrangement = Arrangement.spacedBy(if (short) 2.dp else 8.dp),
            ) {
                Column { Metric("Average", "$average $unit", colors.onSurface, short) }
                Column { Metric("Acceleration", "$acceleration ${Units.accelUnit}", colors.tertiary, short) }
            }
        }
        Row(
            Modifier.fillMaxWidth().height(if (short) 42.dp else 54.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val warning = failed || problems > 0
            val problemLabel = when {
                failed -> "Live estimate failed"
                problems == 1 -> "1 problem"
                problems > 1 -> "$problems problems"
                else -> null
            }
            if (warning) RideGlyph(RideIcon.Alert, Modifier.size(19.dp), colors.error)
            else Box(Modifier.size(8.dp).background(if ((estimate?.sinceGnssS ?: 3.0) < 3) colors.tertiary else colors.outline, CircleShape))
            Column(Modifier.weight(1f)) {
                val place = status?.locationLabel() ?: if (estimate == null) "Waiting for live data" else estimate.gnssLabel()
                Text(
                    problemLabel ?: place,
                    style = MaterialTheme.typography.titleSmall,
                    color = if (warning) colors.error else colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val detail = when {
                    failed -> "Recording continues."
                    warning -> place
                    else -> status?.stopLabel() ?: estimate.gnssLabel().takeIf { it != place }
                }
                if (detail != null && !short) {
                    Text(detail, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            RideGlyph(RideIcon.Next, Modifier.size(18.dp), colors.onSurfaceVariant)
        }
    }
}

@Composable
internal fun HealthDetails(problems: Map<String, Health.Problem>) {
    if (problems.isEmpty()) return
    Text("Not recording fully", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.titleMedium)
    problems.forEach { (source, p) ->
        Text("$source: ${p.message}" + if (p.count > 1) " (${p.count} times)" else "", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
internal fun RideDetails(sessionId: String?, problems: Map<String, Health.Problem>) {
    val estimate by LiveSpeed.estimate.collectAsStateWithLifecycle()
    val status by LiveSpeed.status.collectAsStateWithLifecycle()
    val gnss by LiveSpeed.gnss.collectAsStateWithLifecycle()
    val error by LiveSpeed.error.collectAsStateWithLifecycle()
    sessionId?.let { Text("Recording $it", style = MaterialTheme.typography.bodySmall) }
    HealthDetails(problems)
    error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    status?.let { st ->
        Text(st.locationLabel() + (st.cars?.let { " · $it cars" } ?: "") + (st.car?.let { " · beacon $it" } ?: ""))
        st.stopLabel()?.let { Text(it) }
        if (st.stoppedS != null) st.transferS?.let { Text("transfer ${clockDuration(it)}") }
    }
    estimate?.let { e ->
        val sensors = e.sensors.sortedBy { it.ordinal }.joinToString { it.name.lowercase().replace('_', ' ') }
        Text(if (e.stopped) "stopped · $sensors" else sensors)
        Text(e.gnssLabel(), style = MaterialTheme.typography.titleMedium)
        gnss?.let { g ->
            Text(
                "raw GNSS: ${g.epochsSolved} of ${g.epochs} epochs solved, ${g.ephemerides} orbits " +
                    "(${g.subframesOk} navigation subframes, ${g.subframesBad} failed parity)",
            )
        }
        if (e.rejected.isNotEmpty()) {
            Text("rejected as outliers: " + e.rejected.joinToString { "${it.sensor.name.lowercase().replace('_', ' ')} ${it.count}" })
        }
    }
}
