package dev.khyber.ride

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.khyber.ride.proto.ManualEvent
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import uniffi.ride_ffi.ReplayProgress
import uniffi.ride_ffi.RideClock
import uniffi.ride_ffi.RideReplay
import uniffi.ride_ffi.RideSummary
import uniffi.ride_ffi.SessionSpan
import uniffi.ride_ffi.cachedReplay
import uniffi.ride_ffi.cachedSummary
import uniffi.ride_ffi.replaySession
import uniffi.ride_ffi.sessionMarks
import uniffi.ride_ffi.sessionSpan

internal data class RideDetails(val span: SessionSpan?, val summary: RideSummary?, val bytes: Long?, val compacted: Boolean) {
    /** The ride's length (s), once its end is known. */
    val durationS: Long? get() = span?.let { s -> s.endUnixMs?.let { (it - s.startUnixMs) / 1000 } }
}

// Reading a span decodes the barometer. Limit parallel reads while scrolling through a long history.
private val historyIO = Dispatchers.IO.limitedParallelism(2)

/**
 * The rides as last read. A list back from a ride has to have its rows at once, and as tall as they were:
 * read again first, it would be empty, and its scroll position lost.
 */
private object History {
    var rides by mutableStateOf<List<File>?>(null)
    val details = mutableStateMapOf<String, RideDetails>()
}

@Composable
internal fun rideFolders(): List<File>? {
    LaunchedEffect(Unit) {
        History.rides = withContext(historyIO) {
            RecorderService.sessionsDir().listFiles().orEmpty().filter { it.isDirectory }.sortedByDescending { it.name }
        }
    }
    return History.rides
}

/** Where replays and their summaries are cached: not with the rides, which are uploaded. */
private fun Context.replaysDir() = File(filesDir, "replays").path

/** Makes the summaries of rides replayed by no core yet, so with none to show. */
private object SummaryMaker {
    // One replay at a time: each takes memory.
    private val mutex = Mutex()
    // Not tried again until the app restarts.
    private val failed = ConcurrentHashMap.newKeySet<String>()

    /** The ride being replayed: opening it waits for that rather than replaying it twice at once. */
    @Volatile private var making: String? = null

    /**
     * Replays a ride in the background for its summary, unless one is being recorded by its turn,
     * and only one short enough for its replay to leave a recording that starts meanwhile its memory.
     * The replay itself can't be stopped, so leaving the list only keeps those waiting from starting.
     */
    suspend fun make(dir: File, replaysDir: String, durationS: Long): RideSummary? {
        if (durationS > MAX_REPLAY_WHILE_RECORDING_S || dir.name in failed) return null
        return mutex.withLock {
            if (RecorderService.state.value.recording) return null
            making = dir.name
            try {
                withContext(Dispatchers.Default) {
                    // The ride page may have made one while this waited.
                    cachedSummary(dir.path, replaysDir) ?: replaySession(dir.path, replaysDir, object : ReplayProgress {
                        override fun onProgress(fraction: Double) = Unit
                    }).summary
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed += dir.name
                Log.w("RideLogger", "replaying ${dir.name} for its summary failed", e)
                null
            } finally {
                making = null
            }
        }
    }

    suspend fun awaitReplayOf(id: String) {
        if (making == id) mutex.withLock {}
    }
}

private suspend fun readDetails(context: Context, dir: File, includeSize: Boolean): RideDetails = withContext(historyIO) {
    RideDetails(
        runCatching { sessionSpan(dir.path) }.onFailure { Log.w("RideLogger", "reading ride times failed", it) }.getOrNull(),
        runCatching { cachedSummary(dir.path, context.replaysDir()) }
            .onFailure { Log.w("RideLogger", "reading the ride's summary failed", it) }.getOrNull(),
        if (includeSize) dir.walkTopDown().filter { it.isFile }.sumOf { it.length() } else null,
        File(dir, ".recompressed").exists(),
    )
}

/** The ride's clock supplies both dates, even when time zones changed along the way. */
private fun SessionSpan.times(): String {
    val end = endTime ?: return startTime
    val until = if (endDate == null || endDate == startDate) end else "$endDate, $end"
    return "$startTime to $until"
}

@Composable
internal fun RideRow(
    id: String,
    details: RideDetails?,
    onOpen: () -> Unit,
    current: Boolean = false,
    onTaps: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val span = details?.span
    val duration = span?.endUnixMs?.let { clockDuration((it - span.startUnixMs) / 1000.0) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(
            Modifier.weight(1f).rideClick(if (current) "Open recording" else "Replay recording", onOpen)
                .heightIn(min = 66.dp).padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    if (current) "Current ride" else span?.startDate ?: id,
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (current) colors.error else colors.onSurface,
                )
                if (!current && duration != null) {
                    Text(duration, style = MaterialTheme.typography.labelLarge, color = colors.primary)
                }
                if (onTaps == null) RideGlyph(RideIcon.Next, tint = colors.onSurfaceVariant)
            }
            if (span != null) {
                Text(span.times(), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            if (!current) details?.summary?.let { RideSummaryText(it) }
            if (onTaps != null) {
                val metadata = listOfNotNull(
                    id.takeIf { current || span != null },
                    details?.bytes?.let { "%.1f MB".format(it / 1e6) },
                    "compacted".takeIf { details?.compacted == true },
                )
                if (metadata.isNotEmpty()) {
                    Text(metadata.joinToString(" · "), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                }
            }
        }
        if (onTaps != null) {
            Column(
                Modifier.rideClick("Open all taps", onTaps).padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                RideGlyph(RideIcon.Taps, tint = colors.primary)
                Text("Taps", style = MaterialTheme.typography.labelMedium, color = colors.primary)
            }
        }
    }
}

/** Every ride, newest first, in the start screen's list and [PastRidesScreen]'s. */
internal fun LazyListScope.pastRides(
    rides: List<File>?,
    currentId: String?,
    onCurrent: () -> Unit,
    onShowTaps: (String) -> Unit,
    onShowRide: (String) -> Unit,
) {
    when {
        rides == null -> item(key = "rides loading") { Text("Loading rides", Modifier.padding(8.dp)) }
        rides.isEmpty() -> item(key = "no rides") { Text("No rides yet", Modifier.padding(8.dp)) }
        else -> items(rides, key = { it.name }, contentType = { "ride" }) { dir ->
            val id = dir.name
            val current = id == currentId
            val context = LocalContext.current
            // The rest of the state changes all the time while recording.
            val state = RecorderService.state.collectAsStateWithLifecycle()
            val recording by remember { derivedStateOf { state.value.recording } }
            LaunchedEffect(dir, current) {
                if (!current) History.details[id] = readDetails(context, dir, includeSize = true)
            }
            val details = History.details[id]
            val durationS = details?.durationS
            LaunchedEffect(dir, current, recording, durationS, details?.summary == null) {
                if (current || recording || durationS == null || details.summary != null) return@LaunchedEffect
                val summary = SummaryMaker.make(dir, context.replaysDir(), durationS) ?: return@LaunchedEffect
                History.details[id]?.let { History.details[id] = it.copy(summary = summary) }
            }
            Surface(shape = MaterialTheme.shapes.medium) {
                RideRow(id, details, { if (current) onCurrent() else onShowRide(id) }, current, { onShowTaps(id) })
            }
        }
    }
    item(key = "rides note") {
        Text(
            "Kept in RideLogger/sessions on the phone; copy them off with `just pull`.",
            Modifier.padding(8.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
fun PastRidesScreen(onBack: () -> Unit, onShowTaps: (String) -> Unit, onShowRide: (String) -> Unit) {
    val recording by RecorderService.state.collectAsStateWithLifecycle()
    val rides = rideFolders()
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        RideHeader("Past rides", onBack)
        LazyColumn(
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            pastRides(rides, recording.sessionId, onBack, onShowTaps, onShowRide)
        }
    }
}

/**
 * A past ride's map and graph, from an offline replay of the whole ride (`replay_session` in `crates/ffi`),
 * smoothed over all of it, not the live estimates from recording. Cached until the Rust core changes.
 * While recording, a cached replay is shown as usual, but an uncached ride is only replayed on request,
 * and only if it's at most [MAX_REPLAY_WHILE_RECORDING_S] long: a replay's memory grows with the ride.
 */
/**
 * The longest ride (s) to offer to replay while recording: 1:00:00. A replay's peak memory on the laptop grows
 * with the ride, about 230 MB on a typical 45 min one and 0.85 GB on the 3:14:27 one (since `18d424b`),
 * so an hour stays near 300 MB.
 */
private const val MAX_REPLAY_WHILE_RECORDING_S = 3600L

@Composable
fun PastRideScreen(id: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val state by RecorderService.state.collectAsStateWithLifecycle()
    var replay by remember { mutableStateOf<RideReplay?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var plot by rememberSaveable(id) { mutableStateOf(Plot.Map) }
    // The ride's taps (not deleted ones), shown on the graph and map with the "Taps" button.
    var showTaps by rememberSaveable(id) { mutableStateOf(false) }
    var taps by remember { mutableStateOf<List<TapMark>>(emptyList()) }
    // The ride's own zone; the phone's now until it's read.
    var clock by remember { mutableStateOf<RideClock?>(null) }
    val shownClock = clock ?: rememberLiveClock()
    var span by remember { mutableStateOf<SessionSpan?>(null) }
    // The time picked on the graph, on the map, or from a stat, shown on both.
    val selected = rememberSaveable(id) { mutableLongStateOf(NO_TIME) }
    LaunchedEffect(id) {
        span = readDetails(context, File(RecorderService.sessionsDir(), id), includeSize = false).span
        clock = withContext(Dispatchers.IO) { sessionClock(File(RecorderService.sessionsDir(), id).path) }
        taps = withContext(Dispatchers.IO) {
            runCatching { sessionMarks(File(RecorderService.sessionsDir(), id).path) }
                .onFailure { Log.e("RideLogger", "reading taps failed", it) }
                .getOrDefault(emptyList())
        }.filter { !it.deleted }.map { m ->
            val kind = ManualEvent.Kind.forNumber(m.kind) ?: ManualEvent.Kind.UNRECOGNIZED
            TapMark(m.receivedNs, m.unixMs, kindLabel(kind) + if (m.text.isNotEmpty()) ": ${m.text}" else "")
        }
    }
    // How far the replay has got, once the session is read, and when that was (elapsed realtime ms).
    var progress by remember { mutableStateOf<Double?>(null) }
    var progressStartMs by remember { mutableStateOf(0L) }
    // While recording: whether there's no cached replay, the ride's length (s) once read, and whether the rider asked to replay it.
    var uncached by remember { mutableStateOf(false) }
    var durationS by remember { mutableStateOf<Long?>(null) }
    var replayAnyway by remember { mutableStateOf(false) }
    val replaysDir = context.replaysDir()
    // A ride recorded without the map around it, replayed again once that's downloaded.
    LaunchedEffect(id, replay != null, state.recording) {
        if (replay == null || state.recording) return@LaunchedEffect
        val dir = File(RecorderService.sessionsDir(), id)
        withContext(Dispatchers.IO) {
            runCatching {
                runInterruptible { fetchPastRails(context, dir) { !Thread.currentThread().isInterrupted } }
                if (cachedReplay(dir.path, replaysDir) != null) return@runCatching null
                replaySession(dir.path, replaysDir, object : ReplayProgress {
                    override fun onProgress(fraction: Double) = Unit
                })
            }
        }.onSuccess { if (it != null) replay = it }.onFailure {
            if (it is CancellationException) throw it
            Log.w("RideLogger", "replaying with the map failed", it)
        }
    }
    LaunchedEffect(id, state.recording, replayAnyway) {
        if (replay != null) return@LaunchedEffect
        if (state.recording && !replayAnyway) {
            val sessionDir = File(RecorderService.sessionsDir(), id).path
            val cached = withContext(Dispatchers.IO) { runCatching { cachedReplay(sessionDir, replaysDir) }.getOrNull() }
            if (cached != null) {
                replay = cached
                return@LaunchedEffect
            }
            uncached = true
            durationS = withContext(Dispatchers.IO) {
                runCatching { sessionSpan(sessionDir) }.getOrNull()
                    ?.let { s -> s.endUnixMs?.let { (it - s.startUnixMs) / 1000 } }
            }
            return@LaunchedEffect
        }
        val listener = object : ReplayProgress {
            override fun onProgress(fraction: Double) {
                if (fraction == 0.0) progressStartMs = SystemClock.elapsedRealtime()
                progress = fraction
            }
        }
        SummaryMaker.awaitReplayOf(id)
        withContext(Dispatchers.Default) {
            runCatching {
                replaySession(
                    File(RecorderService.sessionsDir(), id).path,
                    replaysDir,
                    listener,
                )
            }
        }.onSuccess {
            for (problem in it.problems) Log.w("RideLogger", "ride replay left out $problem")
            replay = it
        }.onFailure {
            Log.e("RideLogger", "ride replay failed", it)
            error = it.toString()
        }
    }
    val r = replay
    if (r == null) {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            RideHeader("Ride", onBack)
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(span?.let { "${it.startDate}, ${it.times()}" } ?: id, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                val p = progress
                Text(
                    when {
                        error != null -> "The replay failed: $error"
                        state.recording && !replayAnyway -> when {
                            !uncached -> "Looking for this ride's saved replay…"
                            durationS.let { it != null && it <= MAX_REPLAY_WHILE_RECORDING_S } ->
                                "This ride hasn't been replayed yet. It's short enough (${clockDuration(durationS!!.toDouble())}) " +
                                    "to replay while recording, but it takes memory the recording also needs."
                            else -> "Stop recording to replay this ride: it's over " +
                                "${clockDuration(MAX_REPLAY_WHILE_RECORDING_S.toDouble())} long, and its replay could cost the recording memory."
                        }
                        p == null -> "Reading the ride…"
                        p >= 1.0 -> "Smoothing the whole ride…"
                        // From the pace so far, once there's enough of it to go by.
                        p >= 0.03 -> {
                            val elapsedS = (SystemClock.elapsedRealtime() - progressStartMs) / 1000.0
                            "Replaying the ride: %.0f%%, about %s left".format(p * 100, clockDuration(elapsedS / p * (1 - p)))
                        }
                        else -> "Replaying the ride: %.0f%%".format(p * 100)
                    },
                    color = if (error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                )
                if (state.recording && !replayAnyway && uncached && durationS.let { it != null && it <= MAX_REPLAY_WHILE_RECORDING_S }) {
                    HapticOutlinedButton(onClick = { replayAnyway = true }) { Text("Replay now") }
                }
                if (error == null && (!state.recording || replayAnyway)) {
                    if (p == null || p >= 1.0) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    } else {
                        LinearProgressIndicator(progress = { p.toFloat() }, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        }
        return
    }
    val stats = r.stats
    RideViewer(
        plot, { plot = it }, onBack, showTaps, { showTaps = !showTaps },
        date = span?.let { "${it.startDate}, ${it.times()}" } ?: id,
        summary = r.summary,
        footer = { if (stats != null) RideStatsPanel(stats) { selected.longValue = it } },
    ) {
        val shownTaps = if (showTaps) taps else emptyList()
        if (plot == Plot.Graph) {
            val samples = remember(r) { r.smoothed.map { LiveSeries.Sample(it.elapsedRealtimeNs, it.speedMps, it.accelMps2) } }
            SpeedGraphPanel(samples, r.stops, r.timeline, r.clockOffsetMs, shownClock, taps = shownTaps, picked = selected, whereabouts = r::whereabouts)
        } else {
            val fixes = remember(r) {
                PagedList.of(r.track.map {
                    LiveTrack.Point(
                        it.elapsedRealtimeNs, it.timeMs, it.lat, it.lon,
                        fusedSpeedMps = null,
                        gpsSpeedMps = it.gpsSpeedMps,
                        gpsSpeedAccuracyMps = it.gpsSpeedAccuracyMps,
                        accuracyM = it.accuracyM,
                        startsSegment = it.startsSegment,
                        smoothedSpeedMps = it.speedMps,
                        smoothedAccelMps2 = it.accelMps2,
                    )
                })
            }
            // The fused path (Rust's `Replay::map_path`, joined to the subway track underground), with the GPS fixes
            // over it; a ride with no fused path shows its fixes alone.
            val points = remember(r) {
                PagedList.of(r.positions.mapIndexed { i, it ->
                    LiveTrack.Point(
                        it.elapsedRealtimeNs, r.clockOffsetMs + it.elapsedRealtimeNs / 1_000_000, it.lat, it.lon,
                        fusedSpeedMps = null,
                        gpsSpeedMps = null,
                        gpsSpeedAccuracyMps = null,
                        accuracyM = it.sigmaM,
                        startsSegment = i == 0 || it.elapsedRealtimeNs - r.positions[i - 1].elapsedRealtimeNs > LiveTrack.maxGapNs,
                        estimated = it.estimated,
                        smoothedSpeedMps = it.speedMps,
                        smoothedAccelMps2 = it.accelMps2,
                    )
                })
            }
            // On the fused path, or the fixes if there's none; from Rust (`positions_at`), once per ride.
            val placed = remember(r, taps) {
                runCatching { placeTaps(taps, points.ifEmpty { fixes }) }
                    .onFailure { Log.e("RideLogger", "placing taps failed", it) }
                    .getOrDefault(emptyList())
            }
            val shownPlaced = if (showTaps) placed else emptyList()
            if (points.isEmpty()) {
                TrackMapPanel(fixes, live = false, clock = shownClock, taps = shownPlaced, picked = selected)
            } else {
                TrackMapPanel(points, live = false, clock = shownClock, gpsFixes = fixes, taps = shownPlaced,
                    picked = selected, whereabouts = r::whereabouts)
            }
        }
    }
}
