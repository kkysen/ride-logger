package dev.khyber.ride

import android.view.HapticFeedbackConstants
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
    onFollow: () -> Unit,
    onFit: () -> Unit,
    onLayers: () -> Unit,
    onZoomIn: () -> Unit,
    onZoomOut: () -> Unit,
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
                Modifier.heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(Modifier.width(108.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(
                        if (acceleration) "Acceleration" else "Speed",
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(Modifier.fillMaxWidth().height(6.dp).clip(card)) {
                        colors.forEach { Box(Modifier.weight(1f).height(6.dp).background(it.color)) }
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
        Surface(shape = card, shadowElevation = 3.dp) {
            Column {
                if (live) {
                    RideIconButton(
                        RideIcon.Locate, if (follow) "Center on current position" else "Resume following",
                        onClick = onFollow, selected = follow,
                    )
                }
                if (!live || (!compact && height >= 140.dp)) {
                    RideIconButton(RideIcon.Fit, "Show the whole route", onFit)
                }
            }
        }
        if (!compact && height >= 265.dp) {
            Surface(shape = card, shadowElevation = 3.dp) {
                Column {
                    RideIconButton(RideIcon.Plus, "Zoom in", onZoomIn)
                    RideIconButton(RideIcon.Minus, "Zoom out", onZoomOut)
                }
            }
        }
    }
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
            credit("© OpenStreetMap contributors", "https://www.openstreetmap.org/copyright")
        }
    }
    Text(
        credits,
        Modifier.align(Alignment.BottomStart)
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.94f), RoundedCornerShape(topEnd = 8.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurface,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MapLayers(
    scale: SpeedScale,
    chosenScale: SpeedScale?,
    colorByAccel: Boolean,
    hasGps: Boolean,
    showGps: Boolean,
    onScale: (SpeedScale?) -> Unit,
    onColor: (Boolean) -> Unit,
    onGps: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = bands(scale, colorByAccel)
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Legend", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
                RideIconButton(RideIcon.Close, "Close", onDismiss)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(!colorByAccel, hapticClick { onColor(false) }, label = { Text("Speed") })
                FilterChip(colorByAccel, hapticClick { onColor(true) }, label = { Text("Acceleration") })
            }
            if (!colorByAccel) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(chosenScale == null, hapticClick { onScale(null) }, label = { Text("Auto scale") })
                    for (choice in SpeedScale.entries) {
                        FilterChip(
                            chosenScale == choice, hapticClick { onScale(choice) },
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
            Text(
                "dark gray: no live speed · dashed: no GPS (tunnel)",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (hasGps) {
                FilterChip(showGps, hapticClick(onGps), label = { Text("Show GPS fixes") })
            }
            Text("Tap the route to inspect", style = MaterialTheme.typography.bodyMedium)
        }
    }
}

private fun speedText(mps: Double?) = mps?.let { "%.1f".format(Units.speed(it)) + " " + Units.speedUnit } ?: "Unknown"
private fun accelText(mps2: Double?) = mps2?.let { "%+.2f".format(Units.accel(it)) + " " + Units.accelUnit } ?: "Unknown"

@Composable
internal fun PointSummary(
    shown: MapSelection,
    clock: RideClock,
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
                    (if (selected) "Selected point" else "Latest fix") + " · " + clock.time(point.timeMs),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    shown.tap?.label ?: "${speedText(point.speedMps)}   ·   ${accelText(point.accelMps2)}",
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            RideIconButton(RideIcon.Info, "Details", onDetails)
            if (selected) RideIconButton(RideIcon.Close, "Close point details", onClear)
        }
    }
}

@Composable
internal fun PointDetails(shown: MapSelection, clock: RideClock, selected: Boolean, onDismiss: () -> Unit) {
    val p = shown.point
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (selected) "Selected point" else "Latest fix") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(clock.time(p.timeMs), style = MaterialTheme.typography.titleLarge)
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
