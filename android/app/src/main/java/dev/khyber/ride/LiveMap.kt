package dev.khyber.ride

import android.util.Log
import android.widget.FrameLayout
import android.widget.TextView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import uniffi.ride_ffi.RideClock
import uniffi.ride_ffi.SpeedScale
import uniffi.ride_ffi.speedScaleForTopSpeed

/**
 * The live map: the current recording's GPS path colored by speed or acceleration, following the newest fix,
 * and underground, each leg between stations along the subway track once the train reaches its far station.
 * Dragging the map stops following; "Follow" resumes it. Tapping the path shows the speed and acceleration there.
 */
@Composable
fun LiveMapPanel(compact: Boolean) {
    val points by LiveTrack.points.collectAsStateWithLifecycle()
    val underground by LiveTrack.underground.collectAsStateWithLifecycle()
    val marks by RecorderService.marks.collectAsStateWithLifecycle()
    val taps = remember(marks) {
        marks.filter { !it.deleted }.map { m ->
            TapMark(m.receivedNs, m.wallMs, kindLabel(m.kind) + if (m.text.isNotEmpty()) ": ${m.text}" else "")
        }
    }
    // Each tap's place, kept once found, so a new fix costs only the taps not placed yet and the path since them.
    // Underground, a tap is placed along the track once its leg is drawn there.
    val found = remember { HashMap<Long, Pair<TapMark, LiveTrack.Point>>() }
    val attempted = remember { HashSet<Long>() }
    val placed = remember(taps, points, underground) {
        try {
            val newestNs = latestPoint(points, underground)?.elapsedRealtimeNs
            // Opening the map on a long ride must still place the taps from its beginning.
            val pending = taps.filter {
                found[it.ns]?.first != it && newestNs != null &&
                    (it.ns !in attempted || newestNs - it.ns < GIVE_UP_PLACING_NS)
            }
            if (pending.isNotEmpty()) {
                val fromNs = pending.minOf { it.ns } - GIVE_UP_PLACING_NS
                val recent = points.subList(points.firstIndexAtOrAfter(fromNs) { it.elapsedRealtimeNs }, points.size) +
                    underground.filter { (it.lastOrNull()?.elapsedRealtimeNs ?: Long.MIN_VALUE) >= fromNs }.flatten()
                placeTaps(pending, recent.sortedBy { it.elapsedRealtimeNs }).forEach { found[it.first.ns] = it }
                pending.mapTo(attempted) { it.ns }
            }
            taps.mapNotNull { found[it.ns]?.takeIf { f -> f.first == it } }
        } catch (e: Throwable) {
            Log.e("RideLogger", "placing taps failed", e)
            emptyList()
        }
    }
    TrackMapPanel(points, live = true, rememberLiveClock(), compact, underground = underground, taps = placed)
}

/** Keep the same controls, color scales, and tap inspection across live and replay views. */
@Composable
fun TrackMapPanel(
    points: PagedList<LiveTrack.Point>,
    live: Boolean,
    clock: RideClock,
    compact: Boolean = false,
    gpsFixes: List<LiveTrack.Point> = emptyList(),
    underground: List<List<LiveTrack.Point>> = emptyList(),
    taps: List<Pair<TapMark, LiveTrack.Point>> = emptyList(),
) {
    val last = latestPoint(points, underground)
    if (last == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                RideGlyph(RideIcon.Map, tint = MaterialTheme.colorScheme.primary)
                Text(if (live) "No route yet" else "No route for this ride", style = MaterialTheme.typography.titleMedium)
                Text(
                    if (live) "GPS may not reach underground." else "No GPS fixes on this ride.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        return
    }
    var follow by remember { mutableStateOf(live) }
    var selection by remember { mutableStateOf<MapSelection?>(null) }
    var showLayers by remember { mutableStateOf(false) }
    var details by remember { mutableStateOf(false) }
    var chosenScale by rememberSaveable { mutableStateOf<SpeedScale?>(null) }
    var colorByAccel by rememberSaveable { mutableStateOf(false) }
    var showGps by rememberSaveable { mutableStateOf(false) }
    val topSpeed = remember { PagedList.Max<LiveTrack.Point> { it.speedMps } }
    val tunnelTop = remember(underground) {
        underground.asSequence().flatten().mapNotNull { it.speedMps }.maxOrNull()
    }
    val gpsTop = topSpeed.of(points)
    val scale = remember(chosenScale, gpsTop, tunnelTop) {
        try {
            chosenScale ?: speedScaleForTopSpeed(listOfNotNull(gpsTop, tunnelTop).maxOrNull())
        } catch (e: Throwable) {
            Log.e("RideLogger", "speed scales failed", e)
            null
        }
    }
    if (scale == null) {
        Text("Map colors failed to load (recording still works)", Modifier.padding(16.dp))
        return
    }
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val factory = LocalRouteMapFactory.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var map by remember { mutableStateOf<RouteMap?>(null) }
    val paths = listOf(points) + underground
    val selected = selection?.let { hit ->
        if (hit.tap != null) {
            hit.takeIf { taps.any { it.first == hit.tap } }
        } else {
            // A smoothed estimate can change after selection. Read the sample from the current path.
            paths.firstNotNullOfOrNull { path ->
                val index = path.firstIndexAtOrAfter(hit.point.elapsedRealtimeNs) { it.elapsedRealtimeNs }
                path.getOrNull(index)?.takeIf {
                    it.elapsedRealtimeNs == hit.point.elapsedRealtimeNs && it.lat == hit.point.lat && it.lon == hit.point.lon
                }
            }?.let { MapSelection(it) }
        }
    }
    val shown = selected ?: MapSelection(last)
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) {
        val small = compact || maxHeight < 280.dp
        Column(Modifier.fillMaxSize()) {
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f).clipToBounds()) {
                val fit = { routeBounds(paths)?.let { fitCamera(it, maxWidth.value.toDouble(), maxHeight.value.toDouble()) } }
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { context ->
                        // The map is made once, but its place in the screen can't be empty if that fails.
                        FrameLayout(context).also { frame ->
                            try {
                                val camera = if (live) null else fit()
                                map = factory.create(
                                    context, lifecycle, dark, camera ?: MapCamera(last.lat, last.lon, FOLLOW_ZOOM),
                                    onDrag = { follow = false },
                                    onSelect = {
                                        selection = it
                                        if (it != null) follow = false
                                    },
                                ).also { frame.addView(it.view) }
                            } catch (e: Throwable) {
                                Health.report("map", e)
                                frame.addView(TextView(context).apply { text = "Map failed to load:\n${Log.getStackTraceString(e)}" })
                            }
                        }
                    },
                    update = {
                        Health.guard("map") {
                            map?.show(
                                RouteFrame(
                                    dark, points, underground, if (showGps) gpsFixes else emptyList(),
                                    taps, last, selected, scale, colorByAccel, follow,
                                ),
                            )
                        }
                    },
                    onRelease = { Health.guard("map") { map?.release() } },
                )
                MapTools(
                    live, follow, compact, maxHeight, colorByAccel, scale,
                    onFollow = {
                        selection = null
                        follow = true
                        Health.guard("map") { map?.panTo(last) }
                    },
                    onFit = {
                        selection = null
                        follow = false
                        Health.guard("map") { fit()?.let { map?.moveTo(it) } }
                    },
                    onLayers = { showLayers = true },
                    onZoomIn = { Health.guard("map") { map?.zoomBy(1.0) } },
                    onZoomOut = { Health.guard("map") { map?.zoomBy(-1.0) } },
                )
            }
            if (!small) {
                PointSummary(shown, clock, selected != null, onDetails = { details = true }, onClear = { selection = null })
            }
        }
        if (details || (small && selected != null)) {
            PointDetails(shown, clock, selected != null) {
                if (small) selection = null
                details = false
            }
        }
    }
    if (showLayers) {
        MapLayers(
            scale, chosenScale, colorByAccel, gpsFixes.isNotEmpty(), showGps,
            onScale = { chosenScale = it },
            onColor = { colorByAccel = it },
            onGps = { showGps = !showGps },
            onDismiss = { showLayers = false },
        )
    }
}

internal data class MapSelection(val point: LiveTrack.Point, val tap: TapMark? = null)

/** How long after a tap (ns) the live map stops trying to place it: by then its leg would have been drawn. */
private const val GIVE_UP_PLACING_NS = 30 * 60_000_000_000L
