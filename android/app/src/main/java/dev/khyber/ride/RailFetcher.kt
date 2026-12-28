package dev.khyber.ride

import android.content.Context
import android.util.Log
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import uniffi.ride_ffi.RailRequest
import uniffi.ride_ffi.keepRailAnswer
import uniffi.ride_ffi.pastRailRequests
import uniffi.ride_ffi.railMapFiles
import uniffi.ride_ffi.railRequests

/** Where the squares of the map downloaded for past rides are kept. */
private fun railDir(context: Context) = File(context.filesDir, "rail")

private val revisions = MutableStateFlow(0L)
internal val railMapRevision = revisions.asStateFlow()

/** The railways of every square kept, for the map: with no network too, as they come from files. */
internal fun keptRailways(context: Context): List<RailRegion> =
    Health.guard("kept railways") {
        railMapFiles(railDir(context).path).map { RailRegion(it.name, "file://${it.tracks}", "file://${it.lines}") }
    }.orEmpty()

/**
 * Downloads the stations and tracks around the ride while recording, outside New York (which the app has built in).
 * Rust decides everything (`ride_fusion::world`): which squares of the map, what to ask the server, and what's kept,
 * for later rides in the app's files, and with the ride in its `rail/`; this only does the HTTP requests.
 * Without them the ride records the same, only with no stations named, so a failure is only tried again later.
 */
class RailFetcher(private val context: Context, private val sessionDir: File) {
    private val kept = railDir(context)

    @Volatile
    private var running = true
    private val thread = Thread({ loop() }, "rail-fetcher").apply {
        isDaemon = true
        start()
    }

    fun stop() {
        running = false
        thread.interrupt()
    }

    private fun loop() {
        while (running) {
            val position = LiveSpeed.lastPosition
            val requests = position?.let { (lat, lon) ->
                Health.guard("rail squares") { railRequests(sessionDir.path, kept.path, lat, lon) }
            }
            var failed = false
            for (request in requests.orEmpty()) {
                if (!running) return
                if (Health.guard("rail download") { RailDownload.keep(context, sessionDir, request) { running } } != true) {
                    failed = true
                    break
                }
            }
            try {
                Thread.sleep(if (failed) RETRY_MS else CHECK_MS)
            } catch (_: InterruptedException) {
                return
            }
        }
    }

    private companion object {
        /** A train at 125 mph covers 2 km in this time, and the next square is asked for about 10 km ahead. */
        const val CHECK_MS = 30_000L
        /** The server is shared and free: not asked again too soon. */
        const val RETRY_MS = 5 * 60_000L
    }
}

/** One request to the map's server, and keeping its answer. */
private object RailDownload {
    private const val CONNECT_TIMEOUT_MS = 30_000
    /** The server works out the whole answer before sending any of it. */
    private const val READ_TIMEOUT_MS = 180_000

    /** False if the server can't be reached or is too busy: normal, so not a problem with recording. */
    fun keep(context: Context, sessionDir: File, request: RailRequest, running: () -> Boolean): Boolean {
        val kept = railDir(context)
        // A previous recording's request may still be finishing for the same square.
        val answer = File.createTempFile("rail-", ".json", context.cacheDir)
        try {
            if (!fetch(request, answer, running) || !running()) return false
            keepRailAnswer(sessionDir.path, kept.path, request, answer.path)
            railMapFiles(kept.path)
            revisions.update { it + 1 }
            return true
        } finally {
            answer.delete()
        }
    }

    private fun fetch(request: RailRequest, answer: File, running: () -> Boolean): Boolean {
        val connection = URL(request.url).openConnection() as HttpURLConnection
        connection.connectTimeout = CONNECT_TIMEOUT_MS
        connection.readTimeout = READ_TIMEOUT_MS
        connection.doOutput = true
        // The server turns away requests that don't say what app they're from.
        connection.setRequestProperty("User-Agent", "ride-logger")
        try {
            connection.outputStream.use { it.write("data=${URLEncoder.encode(request.body, "UTF-8")}".toByteArray()) }
            val status = connection.responseCode
            if (status != HttpURLConnection.HTTP_OK) {
                Log.i("RideLogger", "rail download: HTTP $status for ${request.name}")
                return false
            }
            connection.inputStream.use { input -> answer.outputStream().use { input.copyTo(it) } }
        } catch (e: IOException) {
            if (e !is InterruptedIOException || running()) Log.i("RideLogger", "rail download: $e")
            return false
        } finally {
            connection.disconnect()
        }
        return true
    }
}

/**
 * Gets the map's squares for a past ride recorded without them, as before the app downloaded any, or offline:
 * from those kept, and then from the server. Blocks for as long as that takes; whatever is missed is tried when it's next opened.
 * Its replay then names the stations and follows the tracks.
 */
internal fun fetchPastRails(context: Context, sessionDir: File, running: () -> Boolean) {
    for (request in pastRailRequests(sessionDir.path, railDir(context).path)) {
        if (!running() || !RailDownload.keep(context, sessionDir, request, running)) return
    }
}
