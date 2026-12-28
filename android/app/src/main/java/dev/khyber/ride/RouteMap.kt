package dev.khyber.ride

import android.content.ComponentCallbacks
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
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
    val last: LiveTrack.Point,
    val selected: MapSelection?,
    val scale: SpeedScale,
    val byAccel: Boolean,
    val follow: Boolean,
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

internal fun interface RouteMapFactory {
    fun create(
        context: Context, lifecycle: Lifecycle, dark: Boolean, camera: MapCamera,
        onDrag: () -> Unit, onSelect: (MapSelection?) -> Unit,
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
    private val onDrag: () -> Unit,
    private val onSelect: (MapSelection?) -> Unit,
) : RouteMap {
    private var map: MapLibreMap? = null
    private var style: Style? = null
    private var styleDark: Boolean? = null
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
            if (style == null) Health.report("map", IllegalStateException(message))
        }
        // Brings the view up to the screen's state at once.
        lifecycle.addObserver(observer)
        context.registerComponentCallbacks(memory)
        view.getMapAsync { ready -> guard { if (!released) start(ready) } }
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
            override fun onMoveBegin(detector: MoveGestureDetector) = guard { onDrag() }
            override fun onMove(detector: MoveGestureDetector) = Unit
            override fun onMoveEnd(detector: MoveGestureDetector) = Unit
        })
        ready.addOnScaleListener(object : MapLibreMap.OnScaleListener {
            override fun onScaleBegin(detector: StandardScaleGestureDetector) = guard { onDrag() }
            override fun onScale(detector: StandardScaleGestureDetector) = Unit
            override fun onScaleEnd(detector: StandardScaleGestureDetector) = Unit
        })
        ready.addOnMapClickListener { at ->
            guard { select(at, ready.cameraPosition.zoom) }
            true
        }
        frame?.let { show(it) }
    }

    private fun select(at: LatLng, zoom: Double) {
        val shown = frame ?: return
        val hit = selectionAt(MapCamera(at.latitude, at.longitude, zoom), shown.paths, shown.taps)
        if (hit != null) view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
        onSelect(hit)
    }

    override fun show(frame: RouteFrame) {
        this.frame = frame
        val map = map ?: return
        if (styleDark != frame.dark) {
            styleDark = frame.dark
            style = null
            drawn = null
            val liberty = context.assets.open("liberty.json").bufferedReader().use { it.readText() }
            map.setStyle(Style.Builder().fromJson(mapStyle(liberty, frame.dark, BUNDLED_RAILWAYS + keptRailways(context)))) { loaded ->
                guard {
                    if (!released) {
                        style = loaded
                        drawn = Drawing(loaded)
                        this.frame?.let { drawn?.show(it) }
                    }
                }
            }
        } else {
            drawn?.show(frame)
        }
        // Pan only near the edge, so the map isn't always moving.
        if (frame.follow && view.width > 0) {
            val density = view.resources.displayMetrics.density
            val camera = map.cameraPosition.let { at ->
                at.target?.let { MapCamera(it.latitude, it.longitude, at.zoom) }
            }
            if (camera != null && !camera.shows(frame.last, view.width / density.toDouble(), view.height / density.toDouble(), 0.6)) {
                panTo(frame.last)
            }
        }
    }

    override fun moveTo(camera: MapCamera) {
        map?.moveCamera(CameraUpdateFactory.newCameraPosition(camera.position()))
    }

    override fun panTo(p: LiveTrack.Point) {
        map?.animateCamera(CameraUpdateFactory.newLatLng(LatLng(p.lat, p.lon)))
    }

    override fun zoomBy(levels: Double) {
        map?.animateCamera(CameraUpdateFactory.zoomBy(levels))
    }

    override fun release() {
        lifecycle.removeObserver(observer)
        context.unregisterComponentCallbacks(memory)
        moveToState(Lifecycle.State.DESTROYED)
    }

    private fun MapCamera.position() = CameraPosition.Builder().target(LatLng(lat, lon)).zoom(zoom).build()
}

/** What one loaded style shows of the ride, so that only what changed is sent to it. */
private class Drawing(private val style: Style) {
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

    fun show(frame: RouteFrame) {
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
        val start = frame.paths.firstOrNull { it.isNotEmpty() }?.firstOrNull()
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
