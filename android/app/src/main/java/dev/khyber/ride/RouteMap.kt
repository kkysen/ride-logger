package dev.khyber.ride

import android.content.ComponentCallbacks
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.util.DisplayMetrics
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlin.math.hypot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.gestures.MoveGestureDetector
import org.maplibre.android.gestures.StandardScaleGestureDetector
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.module.http.HttpRequestUtil
import org.maplibre.android.offline.OfflineManager
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import uniffi.ride_ffi.SpeedScale
import uniffi.ride_ffi.accelEdgeColorArgb
import uniffi.ride_ffi.speedEdgeColorArgb

/** Everything the map draws. */
internal data class RouteFrame(
    val dark: Boolean,
    val points: PagedList<LiveTrack.Point>,
    val underground: List<List<LiveTrack.Point>>,
    val gps: List<LiveTrack.Point>,
    val taps: List<Pair<TapMark, LiveTrack.Point>>,
    val last: LiveTrack.Point?,
    val selected: MapSelection?,
    val scale: SpeedScale,
    val byAccel: Boolean,
    val follow: Boolean,
    val rails: RailLayers,
) {
    val paths get() = listOf(points) + underground
}

/** A map view. Tests give their own, since the native one can't run there. */
internal interface RouteMap {
    val view: View
    fun show(frame: RouteFrame)
    fun moveTo(camera: MapCamera)
    fun panTo(p: LiveTrack.Point)
    fun zoomBy(levels: Double)
    fun release()
}

internal class MapCallbacks(
    val onDrag: () -> Unit,
    val onSelect: (MapSelection?) -> Unit,
    val onStation: (StationLabel) -> Unit,
    val onCamera: (MapCamera) -> Unit,
    val onError: () -> Unit,
)

internal fun interface RouteMapFactory {
    fun create(
        context: Context, lifecycle: Lifecycle, dark: Boolean, camera: MapCamera,
        callbacks: MapCallbacks,
    ): RouteMap
}

internal val LocalRouteMapFactory = staticCompositionLocalOf<RouteMapFactory> { RouteMapFactory(::MapLibreRouteMap) }

/**
 * MapLibre's part. It calls back on the main thread, where anything thrown would end the app and the recording,
 * so every callback is guarded.
 */
private class MapLibreRouteMap(
    private val context: Context,
    private val lifecycle: Lifecycle,
    dark: Boolean,
    camera: MapCamera,
    private val callbacks: MapCallbacks,
) : RouteMap {
    private var map: MapLibreMap? = null
    // Compose can ask to show a time selected on the graph before MapLibre has a camera.
    private var pendingCamera: MapCamera? = null
    private var pendingPoint: LiveTrack.Point? = null
    private var style: Style? = null
    private var styleDark: Boolean? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var labels = emptyArray<String>()
    private var frame: RouteFrame? = null
    private var drawn: Drawing? = null
    private var released = false
    private var reached = Lifecycle.State.INITIALIZED
    override val view: MapView

    init {
        prepareMapLibre(context)
        view = MapView(
            context,
            MapLibreMapOptions.createFromAttributes(context)
                .camera(camera.position())
                // A `SurfaceView` isn't clipped with the panel, and shows a hole while the panel changes size.
                .textureMode(true)
                .foregroundLoadColor(Color.parseColor(mapBackground(dark)))
                .rotateGesturesEnabled(false)
                .tiltGesturesEnabled(false)
                .compassEnabled(false)
                .logoEnabled(false)
                // `MapTools` shows it.
                .attributionEnabled(false),
        )
    }

    private val observer = LifecycleEventObserver { _, event -> guard { moveToState(event.targetState) } }

    private val memory = object : ComponentCallbacks {
        override fun onConfigurationChanged(newConfig: Configuration) = Unit

        @Deprecated("Deprecated in Java")
        override fun onLowMemory() = guard { if (!released) view.onLowMemory() }
    }

    init {
        view.addOnDidFailLoadingMapListener { message ->
            if (style == null && !released) fail(IllegalStateException(message))
        }
        view.addOnStyleImageMissingListener { id ->
            guard {
                val loaded = style ?: return@guard
                if (id == DIRECTION_ICON) loaded.addImage(id, directionArrow())
                StationLabel.fromIcon(id)?.let { loaded.addImage(id, it.bitmap(styleDark == true)) }
            }
        }
        view.addOnCanRemoveUnusedStyleImageListener { true }
        // Brings the view up to the screen's state at once.
        lifecycle.addObserver(observer)
        context.registerComponentCallbacks(memory)
        view.getMapAsync { ready -> guard { if (!released) start(ready) } }
    }

    private fun fail(error: Throwable) {
        Health.report("map", error)
        callbacks.onError()
    }

    private inline fun guard(block: () -> Unit) {
        Health.guard("map", block)
    }

    /** Calls each of the view's lifecycle methods on the way, since it needs all of them, in order. */
    private fun moveToState(target: Lifecycle.State) {
        while (reached < target) {
            when (reached) {
                Lifecycle.State.INITIALIZED -> view.onCreate(null).also { reached = Lifecycle.State.CREATED }
                Lifecycle.State.CREATED -> view.onStart().also { reached = Lifecycle.State.STARTED }
                Lifecycle.State.STARTED -> view.onResume().also { reached = Lifecycle.State.RESUMED }
                Lifecycle.State.RESUMED, Lifecycle.State.DESTROYED -> return
            }
        }
        while (reached > target) {
            when (reached) {
                Lifecycle.State.RESUMED -> view.onPause().also { reached = Lifecycle.State.STARTED }
                Lifecycle.State.STARTED -> view.onStop().also { reached = Lifecycle.State.CREATED }
                Lifecycle.State.CREATED -> {
                    if (target != Lifecycle.State.DESTROYED) return
                    released = true
                    style = null
                    drawn = null
                    map = null
                    reached = Lifecycle.State.DESTROYED
                    view.onDestroy()
                }
                Lifecycle.State.INITIALIZED, Lifecycle.State.DESTROYED -> return
            }
        }
    }

    private fun start(ready: MapLibreMap) {
        map = ready
        ready.addOnMoveListener(object : MapLibreMap.OnMoveListener {
            override fun onMoveBegin(detector: MoveGestureDetector) = guard { callbacks.onDrag() }
            override fun onMove(detector: MoveGestureDetector) = Unit
            override fun onMoveEnd(detector: MoveGestureDetector) = Unit
        })
        ready.addOnScaleListener(object : MapLibreMap.OnScaleListener {
            override fun onScaleBegin(detector: StandardScaleGestureDetector) = guard { callbacks.onDrag() }
            override fun onScale(detector: StandardScaleGestureDetector) = Unit
            override fun onScaleEnd(detector: StandardScaleGestureDetector) = Unit
        })
        ready.addOnCameraIdleListener {
            guard { if (!released) ready.camera()?.let(callbacks.onCamera) }
        }
        view.setOnTouchListener { _, event -> Health.guard("map") { drag(event) } ?: false }
        ready.addOnMapClickListener { at ->
            guard { select(at, ready.cameraPosition.zoom) }
            true
        }
        pendingCamera?.let { moveTo(it) }
        pendingPoint?.let { panTo(it) }
        pendingCamera = null
        pendingPoint = null
        frame?.let { show(it) }
    }

    private fun MapLibreMap.camera(): MapCamera? = cameraPosition.let { at ->
        at.target?.let { MapCamera(it.latitude, it.longitude, at.zoom) }
    }

    private fun select(at: LatLng, zoom: Double) {
        val shown = frame ?: return
        val ready = map ?: return
        // A label has a precise hit area. The dots and the path compete for the space underneath it.
        if (shown.rails.stations && labels.isNotEmpty()) {
            val pixel = ready.projection.toScreenLocation(at)
            val station = ready.queryRenderedFeatures(pixel, *labels).firstOrNull { it.hasProperty("name") }
            if (station != null) {
                fun field(key: String) = station.getStringProperty(key).orEmpty()
                view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                callbacks.onStation(StationLabel(field("name"), field("routes"), field("colors")))
                return
            }
        }
        val hit = selectionAt(MapCamera(at.latitude, at.longitude, zoom), shown.paths, shown.taps)
        if (hit != null) view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
        callbacks.onSelect(hit)
    }

    private var dragging = false

    /** Moves the selected point along the path with a finger put on it. The map gets every other touch. */
    private fun drag(event: MotionEvent): Boolean {
        val shown = frame
        val ready = map
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val at = shown?.selected?.takeIf { it.tap == null }?.point ?: return false
                val pixel = ready?.projection?.toScreenLocation(LatLng(at.lat, at.lon)) ?: return false
                val reach = GRAB_DP * view.resources.displayMetrics.density
                dragging = hypot(event.x - pixel.x, event.y - pixel.y) <= reach
                if (dragging) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            }
            MotionEvent.ACTION_MOVE -> if (dragging && shown != null && ready != null) {
                val from = shown.selected?.point
                if (from != null) for (path in shown.paths) {
                    val index = path.indexOfPoint(from) ?: continue
                    val finger = ready.projection.fromScreenLocation(PointF(event.x, event.y))
                    val camera = MapCamera(finger.latitude, finger.longitude, ready.cameraPosition.zoom)
                    val to = draggedAlong(path, index, camera)
                    if (to !== from) callbacks.onSelect(MapSelection(to))
                    break
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (dragging) {
                dragging = false
                return true
            }
        }
        return dragging
    }

    private var loading: kotlinx.coroutines.Job? = null

    /** Building missing rail files and parsing Liberty mustn't block the event buttons. */
    private fun loadStyle(ready: MapLibreMap, dark: Boolean) {
        styleDark = dark
        loading?.cancel()
        loading = scope.launch {
            railMapRevision.collectLatest {
                val built = withContext(Dispatchers.IO) {
                    Health.guard("map") {
                        val liberty = context.assets.open("liberty.json").bufferedReader().use { it.readText() }
                        val regions = BUNDLED_RAILWAYS + keptRailways(context)
                        regions to mapStyle(liberty, dark, regions)
                    }
                }
                if (built == null) {
                    callbacks.onError()
                    return@collectLatest
                }
                val (regions, json) = built
                style = null
                drawn = null
                labels = emptyArray()
                try {
                    ready.setStyle(Style.Builder().fromJson(json)) { loaded ->
                        guard {
                            if (!released && styleDark == dark && loaded === ready.style) {
                                style = loaded
                                drawn = Drawing(loaded, regions)
                                labels = (regions.map { "${it.id}-name" } + "rail-station-name").toTypedArray()
                                frame?.let { drawn?.show(it) }
                                Health.clear("map")
                            }
                        }
                    }
                } catch (e: Exception) {
                    fail(e)
                }
            }
        }
    }

    override fun show(frame: RouteFrame) {
        val firstPosition = this.frame?.last == null
        this.frame = frame
        val map = map ?: return
        if (styleDark != frame.dark) loadStyle(map, frame.dark)
        drawn?.show(frame)
        val last = frame.last ?: return
        if (!frame.follow || view.width == 0) return
        val camera = map.camera() ?: return
        // Jump from the network overview to the first position. After that, pan only near the edge.
        val density = view.resources.displayMetrics.density.toDouble()
        if (firstPosition && camera.zoom < FOLLOW_ZOOM) {
            moveTo(MapCamera(last.lat, last.lon, FOLLOW_ZOOM))
        } else if (!camera.shows(last, view.width / density, view.height / density, 0.6)) {
            panTo(last)
        }
    }

    override fun moveTo(camera: MapCamera) {
        if (map == null) {
            pendingCamera = camera
            pendingPoint = null
            return
        }
        map?.moveCamera(CameraUpdateFactory.newCameraPosition(camera.position()))
    }

    override fun panTo(p: LiveTrack.Point) {
        if (map == null) {
            pendingPoint = p
            return
        }
        map?.animateCamera(CameraUpdateFactory.newLatLng(LatLng(p.lat, p.lon)))
    }

    override fun zoomBy(levels: Double) {
        map?.animateCamera(CameraUpdateFactory.zoomBy(levels))
    }

    override fun release() {
        scope.cancel()
        lifecycle.removeObserver(observer)
        context.unregisterComponentCallbacks(memory)
        moveToState(Lifecycle.State.DESTROYED)
    }

    private fun MapCamera.position() = CameraPosition.Builder().target(LatLng(lat, lon)).zoom(zoom).build()
}

/** Pointing right, as MapLibre turns it along the line: light with a dark edge, to show over every speed's color. */
private fun directionArrow(): Bitmap {
    val bitmap = Bitmap.createBitmap(28, 32, Bitmap.Config.ARGB_8888)
    bitmap.density = DisplayMetrics.DENSITY_XHIGH
    val arrow = Path().apply {
        moveTo(5f, 5f)
        lineTo(24f, 16f)
        lineTo(5f, 27f)
        lineTo(10f, 16f)
        close()
    }
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeJoin = Paint.Join.ROUND
        strokeWidth = 5f
        style = Paint.Style.FILL_AND_STROKE
        color = 0xff142f52.toInt()
    }
    Canvas(bitmap).apply {
        drawPath(arrow, paint)
        paint.style = Paint.Style.FILL
        paint.color = Color.WHITE
        drawPath(arrow, paint)
    }
    return bitmap
}

/** What one loaded style shows of the ride, so that only what changed is sent to it. */
private class Drawing(private val style: Style, regions: List<RailRegion>) {
    private var visible = RailLayers()
    private val corridors = regions.map { "${it.id}-corridor" }
    private val stations = regions.flatMap { listOf("${it.id}-station", "${it.id}-name") } +
        listOf("rail-station", "rail-station-name")
    private val tracks = (regions.map { it.id } + "tiles").flatMap { listOf("$it-rail", "$it-service", "$it-transit") }
    private val track = RouteChunks { chunk, geoJson -> send(routeSource(false, chunk), geoJson) }
    private val underground = RouteChunks { chunk, geoJson -> send(routeSource(true, chunk), geoJson) }
    private var points = PagedList.empty<LiveTrack.Point>()
    private var drawnLegs: List<List<LiveTrack.Point>>? = null
    private val legs = FlatLegs()
    private var gps = emptyList<LiveTrack.Point>()
    private var pins = ""
    private var scale: SpeedScale? = null
    private var byAccel = false

    private fun send(source: String, geoJson: String) {
        style.getSourceAs<GeoJsonSource>(source)?.setGeoJson(geoJson)
    }

    private fun setVisible(ids: List<String>, show: Boolean) {
        val visibility = PropertyFactory.visibility(if (show) Property.VISIBLE else Property.NONE)
        for (id in ids) style.getLayer(id)?.setProperties(visibility)
    }

    fun show(frame: RouteFrame) {
        if (frame.rails.lines != visible.lines) setVisible(corridors, frame.rails.lines)
        if (frame.rails.tracks != visible.tracks) setVisible(tracks, frame.rails.tracks)
        if (frame.rails.stations != visible.stations) setVisible(stations, frame.rails.stations)
        visible = frame.rails
        val recolor = frame.scale != scale || frame.byAccel != byAccel
        scale = frame.scale
        byAccel = frame.byAccel
        val color = { a: LiveTrack.Point, b: LiveTrack.Point ->
            if (frame.byAccel) accelEdgeColorArgb(a.accelMps2, b.accelMps2).toInt()
            else speedEdgeColorArgb(frame.scale, a.speedMps, b.speedMps).toInt()
        }
        if (recolor || frame.points !== points) {
            track.sync(frame.points, if (recolor) 0 else frame.points.commonPrefix(points), color)
            points = frame.points
        }
        if (recolor || frame.underground !== drawnLegs) {
            val same = legs.sync(frame.underground)
            underground.sync(legs.points, if (recolor) 0 else same, color)
            drawnLegs = frame.underground
        }
        if (frame.gps != gps) {
            send(GPS_SOURCE, gpsGeoJson(frame.gps))
            gps = frame.gps
        }
        val start = frame.paths.mapNotNull { it.firstOrNull() }.minByOrNull { it.elapsedRealtimeNs }
        val marks = pinsGeoJson(start, frame.taps.map { it.second }, frame.last, frame.selected?.point)
        if (marks != pins) {
            send(PINS_SOURCE, marks)
            pins = marks
        }
    }
}

private var prepared = false

/** Once per process: the library, how it asks for tiles, and how many it keeps. */
private fun prepareMapLibre(context: Context) {
    val app = context.applicationContext
    MapLibre.getInstance(app)
    if (prepared) return
    prepared = true
    HttpRequestUtil.setOkHttpClient(
        OkHttpClient.Builder()
            // As many at once as the library's own client.
            .dispatcher(Dispatcher().apply { maxRequestsPerHost = 20 })
            // The library's own names the app's package, and the phone.
            .addInterceptor { chain -> chain.proceed(chain.request().newBuilder().header("User-Agent", "ride-logger").build()) }
            .build(),
    )
    // Kept with the app's own files, not in the cache directory, which Android clears when space runs low:
    // every tile would then come over the network again, which is slow underground or with throttled Wi-Fi.
    OfflineManager.getInstance(app).setMaximumAmbientCacheSize(
        512L shl 20,
        object : OfflineManager.FileSourceCallback {
            override fun onSuccess() = Unit
            override fun onError(message: String) = Health.report("map cache", IllegalStateException(message))
        },
    )
}
