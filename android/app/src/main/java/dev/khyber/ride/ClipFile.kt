package dev.khyber.ride

import android.os.SystemClock
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

/**
 * A clip's video file, written on its own thread so a slow disk holds up neither the camera nor the encoder.
 * It's synced every [SYNC_MS], so losing power loses only the last few seconds.
 *
 * Call [append] and [finish] from one thread. [onFailure] and [onLowStorage] are called on the writing thread.
 */
class ClipFile(
    private val file: File,
    private val freeBytes: () -> Long = file::getUsableSpace,
    private val onLowStorage: () -> Unit,
    private val onFailure: (Throwable) -> Unit,
) {
    class Written(val bytes: Long, val sha256: ByteArray)

    private val output = FileOutputStream(file)
    private val channel = output.channel
    private val thread = Executors.newSingleThreadExecutor { Thread(it, "clip-write") }
    private val waiting = AtomicLong()

    // Used only on the writing thread.
    private val hash = MessageDigest.getInstance("SHA-256")
    private var written = 0L
    private var failed = false
    private var syncedMs = SystemClock.elapsedRealtime()

    /** How much has been handed to [append]: the size of the file once it's all written. */
    var bytes = 0L
        private set

    /** Queues [data], and returns where in the file it goes. Throws if the disk is too far behind to hold any more. */
    fun append(data: ByteArray): Long {
        val waitingNow = waiting.addAndGet(data.size.toLong())
        check(waitingNow <= MAX_WAITING_BYTES) { "the disk is $waitingNow bytes behind the video" }
        val offset = bytes
        bytes += data.size
        thread.execute {
            write(data)
            waiting.addAndGet(-data.size.toLong())
        }
        return offset
    }

    /** Once everything is written and the file closed, calls [done] on the writing thread with what is in it. */
    fun finish(done: (Written) -> Unit) {
        thread.execute {
            try {
                if (!failed) channel.force(true)
            } catch (e: Throwable) {
                onFailure(e)
            }
            try {
                output.close()
            } catch (e: Throwable) {
                onFailure(e)
            }
            done(Written(written, hash.digest()))
        }
        thread.shutdown()
    }

    private fun write(data: ByteArray) {
        if (failed) return
        try {
            val buffer = ByteBuffer.wrap(data)
            while (buffer.hasRemaining()) channel.write(buffer)
            written += data.size
            hash.update(data)
            val now = SystemClock.elapsedRealtime()
            if (now - syncedMs >= SYNC_MS) {
                syncedMs = now
                channel.force(false)
                if (freeBytes() < RESERVED_BYTES) onLowStorage()
            }
        } catch (e: Throwable) {
            // Nothing after this is written, so the file stays whole up to here and the frames' offsets stay right.
            failed = true
            try {
                channel.truncate(written)
            } catch (_: Throwable) {
                // Readers skip the part of a frame at the end.
            }
            onFailure(e)
        }
    }

    companion object {
        const val SYNC_MS = 2_000L

        /** Left for the ride itself: over an hour of its sensors and audio. */
        const val RESERVED_BYTES = 2_000_000_000L

        /** About 25 s of video. */
        private const val MAX_WAITING_BYTES = 64_000_000L
    }
}
