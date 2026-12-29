package dev.khyber.ride

import android.util.Log
import android.widget.FrameLayout
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableLongState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
fun LiveMapPanel(compact: Boolean, showTaps: Boolean = true) {
    val state by RecorderService.state.collectAsStateWithLifecycle()
    val points by LiveTrack.points.collectAsStateWithLifecycle()
    val underground by LiveTrack.underground.collectAsStateWithLifecycle()
    val marks by RecorderService.marks.collectAsStateWithLifecycle()
    val taps = remember(marks, showTaps) {
        if (!showTaps) return@remember emptyList()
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
    TrackMapPanel(
        points, state.recording, rememberLiveClock(), compact, underground = underground, taps = placed,
        controls = LocalLiveMapState.current ?: rememberRideMapState(state.recording, state.sessionId),
    )
}

/** Keep the same controls, color scales, and tap inspection across live and replay views. */
@Composable
internal fun TrackMapPanel(
    points: PagedList<LiveTrack.Point>,
    live: Boolean,
    clock: RideClock,
    compact: Boolean = false,
    gpsFixes: List<LiveTrack.Point> = emptyList(),
    underground: List<List<LiveTrack.Point>> = emptyList(),
    taps: List<Pair<TapMark, LiveTrack.Point>> = emptyList(),
    controls: RideMapState = rememberRideMapState(live),
    picked: MutableLongState? = null,
    whereabouts: (Long) -> String? = { null },
) {
    val last = latestPoint(points, underground)
    if (last == null && !live) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                RideGlyph(RideIcon.Map, tint = MaterialTheme.colorScheme.primary)
                Text("No route for this ride", style = MaterialTheme.typography.titleMedium)
                Text(
                    "No GPS fixes on this ride.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        return
    }
    val follow = controls.mode == CameraMode.Follow
    var station by remember { mutableStateOf<StationLabel?>(null) }
    var failed by remember { mutableStateOf(false) }
    val time = picked?.longValue ?: NO_TIME
    var chosen by remember { mutableStateOf<MapSelection?>(null) }
    fun select(hit: MapSelection?) {
        chosen = hit
        picked?.longValue = hit?.point?.elapsedRealtimeNs ?: NO_TIME
    }
    var showLayers by remember { mutableStateOf(false) }
    var details by remember { mutableStateOf(false) }
    val chosenScale = controls.scale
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
    // Replaying with newly downloaded tracks can move a point, or give it a different sample time.
    // The graph and the stats still refer to the same instant.
    val selected = remember(chosen, time, points, underground, taps) {
        val hit = chosen?.takeIf { picked == null || it.point.elapsedRealtimeNs == time }
        val tap = hit?.tap?.let { mark -> taps.firstOrNull { it.first == mark } }
        when {
            tap != null -> MapSelection(tap.second, tap.first)
            time != NO_TIME -> points.pointAt(time)?.let { MapSelection(it) }
            picked != null || hit == null || hit.tap != null -> null
            else -> paths.firstNotNullOfOrNull { path ->
                path.pointAt(hit.point.elapsedRealtimeNs)?.takeIf {
                    it.lat == hit.point.lat && it.lon == hit.point.lon
                }
            }?.let { MapSelection(it) }
        }
    }
    val missing = time != NO_TIME && selected == null
    // A past ride's last point is no more to see than any other.
    val shown = selected ?: last?.takeIf { live }?.let { MapSelection(it) }
    val label = when {
        selected?.point?.estimated == true -> "Estimated location"
        selected != null -> "Selected point"
        last != null && last !== points.lastOrNull() -> "Last estimated spot"
        else -> "Latest fix"
    }
    // A network fix can give the rider a useful neighborhood before there's any GPS.
    // It never creates a route, measurement, or location dot.
    val network = if (last == null) LiveSpeed.position?.collectAsStateWithLifecycle()?.value else null
    val hint = network?.let { (lat, lon) -> MapCamera(lat, lon, 13.5) }
    fun clearSelection() {
        select(null)
        details = false
        station = null
    }
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) {
        val small = compact || maxHeight < 280.dp
        Column(Modifier.fillMaxSize()) {
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f).clipToBounds()) {
                val width = maxWidth.value.toDouble()
                val height = maxHeight.value.toDouble()
                fun fit() = routeBounds(paths)?.let { fitCamera(it, width, height) }
                val fitted = remember(controls.mode, points, underground, width, height) {
                    if (controls.mode == CameraMode.Fit && width > 0 && height > 0) fit() else null
                }
                if (failed) {
                    Column(Modifier.align(Alignment.Center).padding(horizontal = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("The map couldn't load. Your recording isn't affected.", style = MaterialTheme.typography.bodySmall)
                        HapticOutlinedButton({ failed = false }) { Text("Try again") }
                    }
                } else {
                    val initial = remember {
                        when (controls.mode) {
                            CameraMode.Fit -> fitted
                            CameraMode.Browse -> controls.camera
                            CameraMode.Follow -> last?.let { MapCamera(it.lat, it.lon, controls.camera?.zoom ?: FOLLOW_ZOOM) }
                        } ?: hint ?: NETWORK_OVERVIEW
                    }
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { context ->
                            FrameLayout(context).also { frame ->
                                try {
                                    val callbacks = MapCallbacks(
                                        onDrag = { controls.mode = CameraMode.Browse },
                                        onSelect = {
                                            station = null
                                            select(it)
                                            if (it != null) controls.mode = CameraMode.Browse
                                        },
                                        onStation = {
                                            select(null)
                                            station = it
                                            controls.mode = CameraMode.Browse
                                        },
                                        onCamera = { controls.camera = it },
                                        onError = { failed = true },
                                    )
                                    map = factory.create(context, lifecycle, dark, initial, callbacks).also { frame.addView(it.view) }
                                } catch (e: Throwable) {
                                    Health.report("map", e)
                                    failed = true
                                }
                            }
                        },
                        update = {
                            Health.guard("map") {
                                map?.show(
                                    RouteFrame(
                                        dark, points, underground, if (controls.gps) gpsFixes else emptyList(),
                                        taps, last, selected, scale, controls.byAccel, follow, controls.rails,
                                    ),
                                )
                            }
                        },
                        onRelease = {
                            Health.guard("map") { map?.release() }
                            map = null
                        },
                    )
                    LaunchedEffect(map, hint, follow) {
                        if (follow && hint != null && hint != initial) Health.guard("map") { map?.moveTo(hint) }
                    }
                    // Refit a past ride when the downloaded track adds an earlier start or the summary resizes the map.
                    LaunchedEffect(map, fitted) {
                        if (!live && fitted != null) Health.guard("map") { map?.moveTo(fitted) }
                    }
                    LaunchedEffect(map, selected?.point, width, height) {
                        val point = selected?.point ?: return@LaunchedEffect
                        val camera = controls.camera ?: initial
                        if (!live && fitted == null && point != chosen?.point && !camera.shows(point, width, height, 0.8)) {
                            Health.guard("map") { map?.panTo(point) }
                        }
                    }
                    MapTools(
                        live, follow, compact || (small && (selected != null || missing)), maxHeight,
                        controls.byAccel, scale, last != null, controls.camera ?: initial,
                        onFollow = {
                            clearSelection()
                            controls.mode = CameraMode.Follow
                            if (last != null) Health.guard("map") { map?.panTo(last) }
                        },
                        onFit = {
                            clearSelection()
                            controls.mode = CameraMode.Fit
                            Health.guard("map") { fit()?.let { map?.moveTo(it) } }
                        },
                        onLayers = { showLayers = true },
                        onZoom = {
                            if (!follow) controls.mode = CameraMode.Browse
                            Health.guard("map") { map?.zoomBy(it) }
                        },
                    )
                    if (small && last == null) {
                        MapWaiting(Modifier.align(Alignment.TopStart))
                    }
                    if (small && (selected != null || missing)) {
                        CompactSelection(selected, clock, { details = true }, ::clearSelection)
                    }
                }
            }
            if (!small) {
                when {
                    missing -> MissingLocation(::clearSelection)
                    station != null && selected == null -> StationSummary(station!!, ::clearSelection)
                    shown != null -> PointSummary(shown, clock, label, whereabouts(shown.point.elapsedRealtimeNs), selected != null, onDetails = { details = true }, onClear = ::clearSelection)
                    live -> MapWaiting(Modifier.fillMaxWidth())
                }
            }
        }
        if (small && station != null && selected == null && !missing) {
            StationPopup(station!!, ::clearSelection)
        }
        if (shown != null && details) {
            PointDetails(shown, clock, label, whereabouts(shown.point.elapsedRealtimeNs)) { details = false }
        }
    }
    if (showLayers) MapLayers(scale, controls, gpsFixes.isNotEmpty()) { showLayers = false }
}

// The same initial area as Sunlight, at network scale until a better camera is available.
private val NETWORK_OVERVIEW = MapCamera(40.7681, -73.9815, 11.8)

internal data class MapSelection(val point: LiveTrack.Point, val tap: TapMark? = null)

/** How long after a tap (ns) the live map stops trying to place it: by then its leg would have been drawn. */
private const val GIVE_UP_PLACING_NS = 30 * 60_000_000_000L
