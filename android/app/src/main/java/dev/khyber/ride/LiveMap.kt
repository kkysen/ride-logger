package dev.khyber.ride

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Point
import android.util.Log
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ViewConfiguration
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.io.File
import kotlin.math.hypot
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.Projection
import org.osmdroid.views.overlay.FolderOverlay
import org.osmdroid.views.overlay.Overlay
import org.osmdroid.views.overlay.Polyline
import uniffi.ride_ffi.RideClock
import uniffi.ride_ffi.SpeedScale
import uniffi.ride_ffi.accelEdgeColorArgb
import uniffi.ride_ffi.speedEdgeColorArgb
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
    val density = LocalDensity.current.density
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val scene = remember {
        MapScene(density, onDrag = { follow = false }) {
            selection = it
            if (it != null) follow = false
        }
    }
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
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { context ->
                        try {
                            scene.create(context, live, paths, last)
                        } catch (e: Throwable) {
                            Log.e("RideLogger", "map failed", e)
                            TextView(context).apply { text = "Map failed to load:\n${Log.getStackTraceString(e)}" }
                        }
                    },
                    update = { view ->
                        if (view is MapView) {
                            try {
                                scene.update(
                                    view, dark, points, underground, if (showGps) gpsFixes else emptyList(),
                                    taps, last, selected, scale, colorByAccel, follow,
                                )
                            } catch (e: Throwable) {
                                Log.e("RideLogger", "map update failed", e)
                            }
                        }
                    },
                    onRelease = { (it as? MapView)?.onDetach() },
                )
                MapTools(
                    live, follow, compact, maxHeight, colorByAccel, scale,
                    onFollow = {
                        selection = null
                        follow = true
                        scene.map?.controller?.animateTo(GeoPoint(last.lat, last.lon))
                    },
                    onFit = {
                        selection = null
                        follow = false
                        scene.fit(paths)
                    },
                    onLayers = { showLayers = true },
                    onZoomIn = { scene.map?.controller?.zoomIn() },
                    onZoomOut = { scene.map?.controller?.zoomOut() },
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

/** The view and overlays have the same lifetime. Only route geometry changed by smoothing is redrawn. */
private class MapScene(
    private val density: Float,
    onDrag: () -> Unit,
    onSelect: (MapSelection?) -> Unit,
) {
    var map: MapView? = null
        private set
    private val track = TrackOverlays(density)
    private val underground = TrackOverlays(density)
    private val pins = RoutePins(density, onDrag, onSelect)
    private var night: Boolean? = null

    fun create(context: Context, live: Boolean, paths: List<List<LiveTrack.Point>>, last: LiveTrack.Point): MapView {
        Configuration.getInstance().apply {
            userAgentValue = context.packageName
            // The app's own files, which need no storage permission and are never mixed with recordings.
            // Not the cache directory: Android clears that when space runs low, and every tile then comes over the network
            // again, which is slow underground or with throttled Wi-Fi.
            osmdroidBasePath = File(context.filesDir, "osmdroid")
            osmdroidTileCache = File(context.filesDir, "osmdroid/tiles")
            tileFileSystemCacheMaxBytes = 1L shl 30
            tileFileSystemCacheTrimBytes = 900L shl 20
            // Streets rarely change: show a cached tile for a month before asking the server for a newer one.
            expirationOverrideDuration = 30L * 24 * 60 * 60 * 1000
        }
        return MapView(context).also { view ->
            map = view
            view.setDestroyMode(false)
            view.setTileSource(TileSourceFactory.MAPNIK)
            view.setTilesScaledToDpi(true)
            view.setMultiTouchControls(true)
            view.zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            view.controller.setZoom(16.0)
            view.setExpectedCenter(GeoPoint(last.lat, last.lon))
            if (!live) view.addOnFirstLayoutListener { _, _, _, _, _ -> fit(paths) }
            view.overlays.addAll(
                listOf(
                    underground.gaps, track.gaps, underground.casings, underground.colored,
                    track.casings, track.colored, track.gps, pins,
                ),
            )
        }
    }

    fun fit(paths: List<List<LiveTrack.Point>>) {
        val view = map ?: return
        val bounds = routeBounds(paths) ?: return
        val inset = minOf((64 * density).toInt(), minOf(view.width, view.height) / 4)
        with(bounds) {
            if (north == south && west == east) {
                view.controller.setZoom(16.0)
                view.controller.setCenter(GeoPoint(north, west))
            } else {
                view.zoomToBoundingBox(BoundingBox(north, east, south, west), false, inset, 18.0, null)
            }
        }
    }

    fun update(
        view: MapView,
        dark: Boolean,
        points: PagedList<LiveTrack.Point>,
        legs: List<List<LiveTrack.Point>>,
        gps: List<LiveTrack.Point>,
        taps: List<Pair<TapMark, LiveTrack.Point>>,
        last: LiveTrack.Point,
        selected: MapSelection?,
        scale: SpeedScale,
        byAccel: Boolean,
        follow: Boolean,
    ) {
        if (dark != night) {
            night = dark
            // Desaturate only the street tiles. The route keeps the same colors as the legend and the CLI.
            val colors = ColorMatrix().apply {
                setSaturation(if (dark) 0.25f else 0.45f)
                val factor = if (dark) -0.74f else 0.88f
                val base = if (dark) 209f else 24f
                postConcat(ColorMatrix(floatArrayOf(
                    factor, 0f, 0f, 0f, base,
                    0f, factor, 0f, 0f, base + 6f,
                    0f, 0f, factor, 0f, base + 13f,
                    0f, 0f, 0f, 1f, 0f,
                )))
            }
            view.overlayManager.tilesOverlay.apply {
                setColorFilter(ColorMatrixColorFilter(colors))
                loadingBackgroundColor = if (dark) 0xff172334.toInt() else 0xffe6edf6.toInt()
                loadingLineColor = Color.TRANSPARENT
            }
        }
        track.sync(points, scale, byAccel)
        underground.syncLegs(legs, scale, byAccel)
        track.syncGps(gps)
        pins.paths = listOf(points) + legs
        pins.taps = taps
        pins.last = last
        pins.selection = selected
        // Pan only near the edge so tile downloads can finish.
        if (follow && view.isLayoutOccurred) {
            val q = view.projection.toPixels(GeoPoint(last.lat, last.lon), null)
            if (q.x !in view.width / 5..view.width * 4 / 5 || q.y !in view.height / 5..view.height * 4 / 5) {
                view.controller.animateTo(GeoPoint(last.lat, last.lon))
            }
        }
        view.invalidate()
    }
}

/**
 * The most points in one line of the path: a longer stretch carries on in another line from the same point.
 * A line that changes is projected and drawn anew from all its points, so one line for a whole ride above ground
 * would cost more with each fix.
 */
private const val LINE_POINTS = 256

/** The path's overlays, extended as fixes arrive instead of rebuilt. */
private class TrackOverlays(private val density: Float) {
    val gaps = FolderOverlay()
    val casings = FolderOverlay()
    val colored = FolderOverlay()
    /** The GPS fixes alone, one thin line per segment, when the path is the fused one. */
    val gps = FolderOverlay()
    private var gpsDrawn = emptyList<LiveTrack.Point>()
    private var drawn = PagedList.empty<LiveTrack.Point>()
    /** After each drawn point: how many overlays there were, and how many points the open lines had. */
    private data class Mark(val gaps: Int, val casings: Int, val colored: Int, val casingPoints: Int, val linePoints: Int, val lineColor: Int)
    private val marks = ArrayList<Mark>()
    private var scale: SpeedScale? = null
    private var byAccel = false
    private var casing: Polyline? = null
    private var line: Polyline? = null
    private var lineColor = 0

    fun sync(points: PagedList<LiveTrack.Point>, scale: SpeedScale, byAccel: Boolean) {
        // A faster top speed moved the ride to a wider scale, or switching between speed and acceleration:
        // start over. Otherwise the path is redrawn from the first point that changed (smoothing changes only the
        // last few minutes' speeds; a new recording changes the first), and new points are added.
        if (scale != this.scale || byAccel != this.byAccel) {
            this.scale = scale
            this.byAccel = byAccel
            truncate(0)
        }
        val same = points.commonPrefix(drawn)
        if (same < drawn.size) truncate(same)
        for (i in drawn.size until points.size) {
            add(points.getOrNull(i - 1), points[i])
            marks.add(Mark(gaps.items.size, casings.items.size, colored.items.size, casing?.actualPoints?.size ?: 0, line?.actualPoints?.size ?: 0, lineColor))
        }
        drawn = points
    }

    private var drawnLegs = emptyList<List<LiveTrack.Point>>()

    /**
     * [sync] for a path in legs, each starting a segment: redrawn from the first leg that isn't the same list
     * as drawn, so a tick costs the legs that changed, not the whole ride's.
     */
    fun syncLegs(legs: List<List<LiveTrack.Point>>, scale: SpeedScale, byAccel: Boolean) {
        if (scale != this.scale || byAccel != this.byAccel) {
            this.scale = scale
            this.byAccel = byAccel
            truncate(0)
            drawnLegs = emptyList()
        }
        var same = 0
        var points = 0
        while (same < minOf(legs.size, drawnLegs.size) && legs[same] === drawnLegs[same]) points += legs[same++].size
        if (points < marks.size) truncate(points)
        var prev: LiveTrack.Point? = legs.getOrNull(same - 1)?.lastOrNull()
        for (leg in legs.subList(same, legs.size)) {
            for (p in leg) {
                add(prev, p)
                marks.add(Mark(gaps.items.size, casings.items.size, colored.items.size, casing?.actualPoints?.size ?: 0, line?.actualPoints?.size ?: 0, lineColor))
                prev = p
            }
        }
        drawnLegs = legs
    }

    fun syncGps(fixes: List<LiveTrack.Point>) {
        if (fixes == gpsDrawn) return
        gps.items.clear()
        var line: Polyline? = null
        for (p in fixes) {
            if (line == null || p.startsSegment) line = polyline(0xff36465c.toInt(), 1.5f).also { gps.add(it) }
            line.addPoint(GeoPoint(p.lat, p.lon))
        }
        gpsDrawn = fixes
    }

    /** Back to just after the first `n` points were drawn. */
    private fun truncate(n: Int) {
        val m = marks.getOrNull(n - 1)
        if (m == null) {
            listOf(gaps, casings, colored).forEach { it.items.clear() }
            marks.clear()
            drawn = PagedList.empty()
            casing = null
            line = null
            return
        }
        fun FolderOverlay.keep(k: Int) {
            while (items.size > k) items.removeAt(items.size - 1)
        }
        gaps.keep(m.gaps)
        casings.keep(m.casings)
        colored.keep(m.colored)
        casing = casings.items.lastOrNull() as Polyline?
        casing?.keepPoints(m.casingPoints)
        line = if (m.linePoints == 0) null else colored.items.lastOrNull() as Polyline?
        line?.keepPoints(m.linePoints)
        lineColor = m.lineColor
        while (marks.size > n) marks.removeAt(marks.size - 1)
        // A path drawn by legs keeps no flat copy (see [syncLegs]).
        drawn = drawn.replacingFrom(minOf(n, drawn.size), emptyList())
    }

    private fun add(prev: LiveTrack.Point?, p: LiveTrack.Point) {
        val geo = GeoPoint(p.lat, p.lon)
        if (prev == null || p.startsSegment) {
            if (prev != null) {
                gaps.add(polyline(0xff758397.toInt(), 2f).apply {
                    outlinePaint.pathEffect = DashPathEffect(floatArrayOf(5f * density, 5f * density), 0f)
                    setPoints(listOf(GeoPoint(prev.lat, prev.lon), geo))
                })
            }
            casing = polyline(Color.WHITE, 7.5f).also { it.addPoint(geo); casings.add(it) }
            line = null
            return
        }
        val covered = casing
        if (covered != null && covered.actualPoints.size < LINE_POINTS) {
            covered.addPoint(geo)
        } else {
            casing = polyline(Color.WHITE, 7.5f).also {
                it.setPoints(listOf(GeoPoint(prev.lat, prev.lon), geo))
                casings.add(it)
            }
        }
        val color = if (byAccel) {
            accelEdgeColorArgb(prev.accelMps2, p.accelMps2).toInt()
        } else {
            speedEdgeColorArgb(scale!!, prev.speedMps, p.speedMps).toInt()
        }
        val current = line
        if (current != null && color == lineColor && current.actualPoints.size < LINE_POINTS) {
            current.addPoint(geo)
        } else {
            line = polyline(color, 4.5f).also {
                it.setPoints(listOf(GeoPoint(prev.lat, prev.lon), geo))
                colored.add(it)
            }
            lineColor = color
        }
    }

    private fun Polyline.keepPoints(n: Int) {
        if (actualPoints.size > n) setPoints(actualPoints.take(n))
    }

    private fun polyline(color: Int, width: Float) = Polyline().apply {
        outlinePaint.color = color
        outlinePaint.strokeWidth = width * density
        outlinePaint.isAntiAlias = true
        outlinePaint.strokeJoin = Paint.Join.ROUND
        outlinePaint.strokeCap = android.graphics.Paint.Cap.ROUND
        isEnabled = true
        setOnClickListener { _, _, _ -> false }
    }
}

/** One drawing pass for all marks. Android's default map pins can hide whole blocks at this scale. */
private class RoutePins(
    private val density: Float,
    private val onDrag: () -> Unit,
    private val onSelect: (MapSelection?) -> Unit,
) : Overlay() {
    var paths = emptyList<List<LiveTrack.Point>>()
    var taps = emptyList<Pair<TapMark, LiveTrack.Point>>()
    var last: LiveTrack.Point? = null
    var selection: MapSelection? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pixel = Point()
    private val geo = GeoPoint(0.0, 0.0)
    private var downX = 0f
    private var downY = 0f
    private var dragged = false

    private fun project(projection: Projection, p: LiveTrack.Point): Point {
        geo.setCoords(p.lat, p.lon)
        return projection.toPixels(geo, pixel)
    }

    override fun draw(canvas: Canvas, projection: Projection) {
        fun dot(p: LiveTrack.Point, radius: Float, color: Int) {
            val q = project(projection, p)
            paint.color = color
            canvas.drawCircle(q.x.toFloat(), q.y.toFloat(), radius * density, paint)
        }
        paths.firstOrNull { it.isNotEmpty() }?.firstOrNull()?.let {
            dot(it, 6f, Color.WHITE)
            dot(it, 4f, 0xff142f52.toInt())
        }
        for ((_, p) in taps) {
            dot(p, 5.5f, Color.WHITE)
            dot(p, 3.8f, 0xffc01857.toInt())
        }
        last?.let {
            dot(it, 15f, 0x332264ee)
            dot(it, 8.5f, Color.WHITE)
            dot(it, 6f, 0xff1462dc.toInt())
        }
        selection?.point?.let {
            dot(it, 11f, Color.WHITE)
            dot(it, 9f, 0xff102947.toInt())
            dot(it, 5f, Color.WHITE)
        }
    }

    override fun onTouchEvent(event: MotionEvent, map: MapView): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                dragged = false
            }
            MotionEvent.ACTION_MOVE -> if (!dragged &&
                hypot(event.x - downX, event.y - downY) > ViewConfiguration.get(map.context).scaledTouchSlop
            ) {
                dragged = true
                onDrag()
            }
        }
        return false
    }

    override fun onSingleTapConfirmed(event: MotionEvent, map: MapView): Boolean {
        val projection = map.projection
        var closest = 18f * density
        var hit: MapSelection? = null
        for ((tap, p) in taps) {
            val q = project(projection, p)
            val distance = hypot(q.x - event.x, q.y - event.y)
            if (distance <= closest) {
                closest = distance
                hit = MapSelection(p, tap)
            }
        }
        if (hit == null) {
            val test = RouteHitTest(event.x.toDouble(), event.y.toDouble(), 24.0 * density)
            for (path in paths) for ((i, p) in path.withIndex()) {
                val q = project(projection, p)
                test.visit(p, q.x.toDouble(), q.y.toDouble(), i == 0)
            }
            hit = test.result?.let { MapSelection(it) }
        }
        if (hit != null) map.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
        onSelect(hit)
        return true
    }
}
