package dev.khyber.ride

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import uniffi.ride_ffi.RidePeak
import uniffi.ride_ffi.RideReplay
import uniffi.ride_ffi.RideRun
import uniffi.ride_ffi.RideStats

/** One number about a ride, and when it was, if it was at one time. */
internal data class Stat(val label: String, val value: String, val atNs: Long? = null, val note: String? = null)

private fun speed(mps: Double) = "%.1f ${Units.speedUnit}".format(Units.speed(mps))
private fun accel(mps2: Double) = "%.2f ${Units.accelUnit}".format(Units.accel(mps2))

/** Rust's numbers (`crates/fusion/src/stats.rs`) in the rider's units, leaving out what the ride doesn't have. */
internal fun RideStats.shown(): List<Pair<String, List<Stat>>> {
    fun peak(label: String, p: RidePeak?, note: String? = null, text: (Double) -> String) =
        p?.let { Stat(label, text(it.value), it.atNs, note) }
    val quickest = if (Units.mph) "Fastest 0 to 30 mph" to to30Mph else "Fastest 0 to 50 km/h" to to50Kmh
    return listOf(
        "Speed" to listOfNotNull(
            peak("Top speed", top, if (maybeFaster) "May have been faster where the speed was uncertain" else null, ::speed),
            averageMps?.let { Stat("Average speed on vehicle", speed(it)) },
            movingMps?.let { Stat("Average while moving", speed(it)) },
        ),
        "Time and distance" to listOfNotNull(
            Stat("Distance", Units.distance(distanceM)),
            Stat("Total time", clockDuration(seconds)),
            Stat("Time moving", clockDuration(movingS)),
            Stat("Time standing still", clockDuration(stillS)),
            Stat("Time on foot", clockDuration(footS)),
            Stat("Time waiting", clockDuration(waitingS)).takeIf { waitingS >= 0.5 },
            Stat("Time with no speed data", clockDuration(unknownS)).takeIf { unknownS >= 0.5 },
        ),
        "Speeding up and braking" to listOfNotNull(
            peak("Hardest start from a stop", fromStop, text = ::accel),
            peak("Hardest speeding up", speedingUp, text = ::accel)
                ?.takeIf { fromStop == null || speedingUp!!.value > fromStop!!.value * 1.05 },
            peak("Hardest braking", braking, text = ::accel),
            peak(quickest.first, quickest.second) { "%.1f s".format(it) },
        ),
        "Stops" to listOfNotNull(
            Stat("Stops", "$stops"),
            averageDwellS?.let { Stat("Average stop length", clockDuration(it)) },
            peak("Longest stop", longestDwell, text = ::clockDuration),
            toOpenS?.let { Stat("Stop to doors opening", clockDuration(it), note = "On average") },
            openS?.let { Stat("Doors open for", clockDuration(it), note = "On average") },
            toMoveS?.let { Stat("Doors closing to moving", clockDuration(it), note = "On average") },
        ).takeIf { stops > 0u }.orEmpty(),
    ).filter { it.second.isNotEmpty() }
}

/** The numbers riders look for first, under a past ride's graph and map; the rest open from it. */
@Composable
internal fun RideStatsStrip(stats: RideStats, onOpen: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val first = listOfNotNull(
        stats.top?.let { "Top speed" to speed(it.value) },
        stats.averageMps?.let { "Average" to speed(it) },
        "Distance" to Units.distance(stats.distanceM),
        if (stats.stops > 0u) "Stops" to "${stats.stops}" else "Time still" to clockDuration(stats.stillS),
    )
    Column {
        HorizontalDivider(color = colors.outlineVariant)
        Row(
            Modifier.fillMaxWidth().rideClick("Show all stats", onOpen).heightIn(min = 60.dp)
                .padding(start = 16.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            for ((label, value) in first) {
                Column(Modifier.weight(1f)) {
                    Text(label, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    FittedText(value, 16.sp)
                }
            }
            RideGlyph(RideIcon.Next, tint = colors.onSurfaceVariant)
        }
    }
}

/** Every number, and each run between stations. Touching one that was at a time goes there. */
@Composable
internal fun RideStatsSheet(stats: RideStats, onShow: (Long) -> Unit, onClose: () -> Unit) {
    RideSheet("Ride stats", onClose) { RideStatsContent(stats, onShow) }
}

@Composable
internal fun RideStatsContent(stats: RideStats, onShow: (Long) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val sections = remember(stats, Units.mph, Units.mphPerS, Units.imperialDistance) { stats.shown() }
    for ((title, rows) in sections) {
        StatSection(title) {
            rows.forEachIndexed { i, stat ->
                if (i > 0) HorizontalDivider(color = colors.outlineVariant)
                StatRow(stat, onShow)
            }
        }
    }
    if (stats.runs.isNotEmpty()) {
        val fastest = stats.runs.maxBy { it.averageMps }
        StatSection("Between stations") {
            stats.runs.forEachIndexed { i, run ->
                if (i > 0) HorizontalDivider(color = colors.outlineVariant)
                RunRow(run, run === fastest && stats.runs.size > 1, onShow)
            }
        }
    }
}

@Composable
private fun StatSection(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer) { Column { content() } }
    }
}

@Composable
private fun StatRow(stat: Stat, onShow: (Long) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val click = stat.atNs?.let { Modifier.rideClick("Show when") { onShow(it) } } ?: Modifier
    Row(
        Modifier.fillMaxWidth().then(click).heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(stat.label, style = MaterialTheme.typography.bodyLarge)
            stat.note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant) }
        }
        Text(stat.value, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
        if (stat.atNs != null) RideGlyph(RideIcon.Next, tint = colors.onSurfaceVariant)
    }
}

@Composable
private fun RunRow(run: RideRun, fastest: Boolean, onShow: (Long) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().rideClick("Show when") { onShow(run.top?.atNs ?: run.fromNs) }.padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("${run.from} to ${run.to}", style = MaterialTheme.typography.bodyLarge)
            Text(
                listOfNotNull(
                    Units.distance(run.distanceM),
                    "average ${speed(run.averageMps)}",
                    run.top?.let { "top ${speed(it.value)}" },
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
            )
            if (fastest) Text("Fastest", style = MaterialTheme.typography.labelMedium, color = colors.primary)
        }
        Text(clockDuration((run.toNs - run.fromNs) / 1e9), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
        RideGlyph(RideIcon.Next, tint = colors.onSurfaceVariant)
    }
}

/** Where between two stations a time was, as `0.4 mi after Court Sq, 0.9 mi before Queensboro Plaza`. */
internal fun RideReplay.whereabouts(ns: Long): String? {
    val run = stats?.runs?.firstOrNull { ns in it.fromNs..it.toNs } ?: return null
    fun gone(t: Long): Double? {
        val i = positions.firstIndexAtOrAfter(t) { it.elapsedRealtimeNs }
        val b = positions.getOrNull(i) ?: return null
        if (t == b.elapsedRealtimeNs) return b.distanceM
        val a = positions.getOrNull(i - 1) ?: return null
        val span = b.elapsedRealtimeNs - a.elapsedRealtimeNs
        if (span > LiveTrack.maxGapNs) return null
        val fraction = (t - a.elapsedRealtimeNs).toDouble() / span
        return a.distanceM + fraction * (b.distanceM - a.distanceM)
    }
    val from = gone(run.fromNs) ?: return null
    val here = gone(ns) ?: return null
    val to = gone(run.toNs) ?: return null
    return "${Units.distance(here - from)} after ${run.from}, ${Units.distance(to - here)} before ${run.to}"
}

/** The stats under a past ride's graph and map, and the sheet with all of them. */
@Composable
internal fun RideStatsPanel(stats: RideStats, onShow: (Long) -> Unit) {
    var open by remember { mutableStateOf(false) }
    RideStatsStrip(stats) { open = true }
    if (open) {
        RideStatsSheet(stats, {
            open = false
            onShow(it)
        }) { open = false }
    }
}
