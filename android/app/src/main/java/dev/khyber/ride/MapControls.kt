package dev.khyber.ride

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import uniffi.ride_ffi.RideClock
import uniffi.ride_ffi.SpeedScale
import uniffi.ride_ffi.accelBoundsMps2
import uniffi.ride_ffi.accelEdgeColorArgb
import uniffi.ride_ffi.speedEdgeColorArgb
import uniffi.ride_ffi.speedScaleBandsKmh
import uniffi.ride_ffi.speedScaleName

private data class Band(val color: Color, val label: String)

/** Sample each band inside its bounds, so rounding at the conversion to m/s never shifts a color. */
@Composable
private fun bands(scale: SpeedScale, acceleration: Boolean): List<Band> =
    remember(scale, acceleration, Units.mph, Units.mphPerS) {
        if (acceleration) {
            val limits = accelBoundsMps2()
            fun text(v: Double) = "%+.2f".format(Units.accel(v))
            (0..limits.size).map { i ->
                val low = limits.getOrNull(i - 1)
                val high = limits.getOrNull(i)
                val v = when {
                    low == null -> limits.first() - 1
                    high == null -> low + 1
                    else -> (low + high) / 2
                }
                Band(Color(accelEdgeColorArgb(v, v).toInt()), if (low == null) "< ${text(limits.first())}" else "≥ ${text(low)}")
            }
        } else {
            speedScaleBandsKmh(scale).map { edge ->
                val v = (edge.toDouble() + 0.1) / 3.6
                Band(Color(speedEdgeColorArgb(scale, v, v).toInt()), "%.0f".format(Units.speedFromKmh(edge.toDouble())) + "+")
            }
        }
    }

@Composable
internal fun BoxScope.MapTools(
    live: Boolean,
    follow: Boolean,
    compact: Boolean,
    height: Dp,
    acceleration: Boolean,
    scale: SpeedScale,
    hasRoute: Boolean,
    camera: MapCamera,
    onFollow: () -> Unit,
    onFit: () -> Unit,
    onLayers: () -> Unit,
    onZoom: (Double) -> Unit,
) {
    val card = RoundedCornerShape(16.dp)
    val inset = if (compact) 8.dp else 12.dp
    if (!compact) {
        val colors = bands(scale, acceleration)
        Surface(
            modifier = Modifier.padding(inset).clip(card)
                .clickable(role = Role.Button, onClick = hapticClick(onLayers))
                .semantics { contentDescription = "Legend" },
            shape = card,
            shadowElevation = 2.dp,
        ) {
            Row(
                Modifier.heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(Modifier.width(112.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        if (acceleration) "Acceleration" else "Speed",
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(Modifier.fillMaxWidth().height(6.dp).clip(card)) {
                        colors.forEach { Box(Modifier.weight(1f).height(6.dp).background(it.color)) }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        val style = MaterialTheme.typography.labelSmall
                        Text(if (acceleration) colors.first().label else "0", style = style)
                        Text(if (acceleration) Units.accelUnit else Units.speedUnit, style = style)
                        Text(colors.last().label, style = style)
                    }
                }
                RideGlyph(RideIcon.Layers)
            }
        }
    }
    Column(
        Modifier.align(Alignment.TopEnd).padding(inset),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Shown before there's a route too, so the zoom buttons don't move when the first fix comes.
        Surface(shape = card, shadowElevation = 3.dp) {
            Column {
                if (live) {
                    RideIconButton(
                        RideIcon.Locate, if (follow) "Center on current position" else "Resume following",
                        onClick = onFollow, selected = follow, enabled = hasRoute || !follow,
                    )
                }
                if (!live || (!compact && height >= 140.dp)) {
                    RideIconButton(RideIcon.Fit, "Show the whole route", onFit, enabled = hasRoute)
                }
            }
        }
        if (!compact && height >= 265.dp) {
            Surface(shape = card, shadowElevation = 3.dp) {
                Column {
                    RideIconButton(RideIcon.Plus, "Zoom in", { onZoom(1.0) })
                    RideIconButton(RideIcon.Minus, "Zoom out", { onZoom(-1.0) })
                }
            }
        }
    }
    Column(Modifier.align(Alignment.BottomStart)) {
        if (!compact && height >= 185.dp) {
            val bar = camera.scale(Units.imperialDistance)
            val ink = MaterialTheme.colorScheme.onSurface
            Column(
                Modifier.padding(start = inset, bottom = 6.dp)
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.90f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(Units.distance(bar.metres), style = MaterialTheme.typography.labelSmall)
                Canvas(Modifier.width(bar.widthDp.dp).height(5.dp)) {
                    val stroke = 1.5.dp.toPx()
                    val y = size.height - stroke / 2
                    drawLine(ink, Offset(0f, y), Offset(size.width, y), stroke)
                    for (x in listOf(0f, size.width)) drawLine(ink, Offset(x, 0f), Offset(x, y), stroke)
                }
            }
        }
        Credits()
    }
}

@Composable
private fun Credits() {
    val uri = LocalUriHandler.current
    val haptic = LocalView.current
    val credits = remember(uri, haptic) {
        buildAnnotatedString {
            fun credit(text: String, url: String) = withLink(
                LinkAnnotation.Clickable(url) {
                    haptic.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                    uri.openUri(url)
                },
            ) { append(text) }
            credit("OpenFreeMap", "https://openfreemap.org/")
            append(" ")
            credit("© OpenMapTiles", "https://www.openmaptiles.org/")
            append(" ")
            credit("© OpenStreetMap", "https://www.openstreetmap.org/copyright")
            append(" ")
            credit("MTA", "https://data.ny.gov/d/s692-irgq")
        }
    }
    Text(
        credits,
        Modifier
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.94f), RoundedCornerShape(topEnd = 8.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurface,
    )
}

@Composable
internal fun MapLayers(scale: SpeedScale, controls: RideMapState, hasGps: Boolean, onDismiss: () -> Unit) {
    val colorByAccel = controls.byAccel
    val colors = bands(scale, colorByAccel)
    RideSheet("Legend", onDismiss) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(!colorByAccel, hapticClick { controls.byAccel = false }, label = { Text("Speed") })
            FilterChip(colorByAccel, hapticClick { controls.byAccel = true }, label = { Text("Acceleration") })
        }
        if (!colorByAccel) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(controls.scale == null, hapticClick { controls.scale = null }, label = { Text("Auto scale") })
                for (choice in SpeedScale.entries) {
                    FilterChip(
                        controls.scale == choice, hapticClick { controls.scale = choice },
                        label = { Text(speedScaleName(choice).replaceFirstChar { it.uppercase() }) },
                    )
                }
            }
        }
        Text(
            if (colorByAccel) Units.accelUnit else "${Units.speedUnit} · ${speedScaleName(scale)}",
            style = MaterialTheme.typography.titleMedium,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            colors.forEach { band ->
                Row(
                    Modifier.width(if (colorByAccel) 100.dp else 76.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(Modifier.size(20.dp, 12.dp).background(band.color, RoundedCornerShape(4.dp)))
                    Text(band.label, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        Column {
            if (hasGps) SettingSwitch("Show GPS fixes", controls.gps) { controls.gps = it }
            SettingSwitch("Train line colors", controls.rails.lines) { controls.rails = controls.rails.copy(lines = it) }
            SettingSwitch("Actual train tracks", controls.rails.tracks) { controls.rails = controls.rails.copy(tracks = it) }
            SettingSwitch("Station names", controls.rails.stations) { controls.rails = controls.rails.copy(stations = it) }
        }
        val note = MaterialTheme.typography.bodySmall
        val muted = MaterialTheme.colorScheme.onSurfaceVariant
        Text("A dashed line joins recorded sections when the route between them is unknown, such as without GPS.", style = note, color = muted)
        if (!colorByAccel) {
            Text("Dark gray shows parts of your ride where speed isn't available.", style = note, color = muted)
        }
        Text("Tap the route to select a point, then drag to move it", style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
internal fun MapWaiting(modifier: Modifier) {
    Surface(modifier, color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f), shape = MaterialTheme.shapes.small) {
        Text("Browse the map while we wait for your first location.", Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
internal fun StationSummary(station: StationLabel, onClear: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(station.name, style = MaterialTheme.typography.titleMedium)
            if (station.routes.isNotBlank()) Text(station.routes, style = MaterialTheme.typography.bodyMedium)
        }
        RideIconButton(RideIcon.Close, "Close station info", onClear)
    }
}

@Composable
internal fun StationPopup(station: StationLabel, onClear: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClear,
        title = { Text(station.name) },
        text = { Text(station.routes) },
        confirmButton = { HapticButton(onClick = onClear) { Text("Close") } },
    )
}

private fun speedText(mps: Double?) = mps?.let { "%.1f".format(Units.speed(it)) + " " + Units.speedUnit } ?: "Unknown"
private fun accelText(mps2: Double?) = mps2?.let { "%+.2f".format(Units.accel(it)) + " " + Units.accelUnit } ?: "Unknown"

@Composable
internal fun MissingLocation(onClear: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("No map location for this time", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        RideIconButton(RideIcon.Close, "Clear selected time", onClear)
    }
}

/** Leave the route under the finger available for dragging, even on the recording dashboard. */
@Composable
internal fun CompactSelection(selected: MapSelection?, clock: RideClock, onDetails: () -> Unit, onClear: () -> Unit) {
    Surface(
        Modifier.padding(start = 8.dp, top = 8.dp, end = 64.dp),
        shape = MaterialTheme.shapes.medium, shadowElevation = 2.dp,
    ) {
        if (selected == null) {
            MissingLocation(onClear)
        } else {
            Row(Modifier.padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f, fill = false)) {
                    Text(
                        selected.tap?.label ?: speedText(selected.point.speedMps),
                        style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Text(clock.time(selected.point.timeMs), style = MaterialTheme.typography.labelSmall, maxLines = 1)
                }
                RideIconButton(RideIcon.Info, "Details", onDetails)
                RideIconButton(RideIcon.Close, "Close point details", onClear)
            }
        }
    }
}

@Composable
internal fun PointSummary(
    shown: MapSelection,
    clock: RideClock,
    label: String,
    whereabouts: String?,
    selected: Boolean,
    onDetails: () -> Unit,
    onClear: () -> Unit,
) {
    val point = shown.point
    Surface(color = MaterialTheme.colorScheme.surface) {
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = hapticClick(onDetails))
                .padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    label + " · " + clock.time(point.timeMs),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    shown.tap?.label ?: "${speedText(point.speedMps)}   ·   ${accelText(point.accelMps2)}",
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleMedium,
                )
                if (whereabouts != null) Text(whereabouts, style = MaterialTheme.typography.bodySmall)
            }
            RideIconButton(RideIcon.Info, "Details", onDetails)
            if (selected) RideIconButton(RideIcon.Close, "Close point details", onClear)
        }
    }
}

@Composable
internal fun PointDetails(shown: MapSelection, clock: RideClock, label: String, whereabouts: String?, onDismiss: () -> Unit) {
    val p = shown.point
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(label) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(clock.time(p.timeMs), style = MaterialTheme.typography.titleLarge)
                if (whereabouts != null) Text(whereabouts)
                if (shown.tap != null) {
                    Text(shown.tap.label)
                } else {
                    Text("Speed   ${speedText(p.speedMps)}")
                    Text("Acceleration   ${accelText(p.accelMps2)}")
                    p.smoothedSpeedMps?.let { Text("Smoothed   ${speedText(it)}") }
                    p.fusedSpeedMps?.let { Text("Live   ${speedText(it)}") }
                    p.gpsSpeedMps?.let {
                        Text("GPS   ${speedText(it)}" + (p.gpsSpeedAccuracyMps?.let { a -> " ± ${speedText(a)}" } ?: ""))
                    }
                    p.accuracyM?.let { Text("Position ±${Units.distance(it)}") }
                }
            }
        },
        confirmButton = { HapticButton(onClick = onDismiss) { Text("Close") } },
    )
}
