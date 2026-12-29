package dev.khyber.ride

import android.os.SystemClock
import com.google.protobuf.ByteString
import dev.khyber.ride.proto.ClockReading
import dev.khyber.ride.proto.FrameCapture
import dev.khyber.ride.proto.Record
import dev.khyber.ride.proto.VideoClipEnd
import dev.khyber.ride.proto.VideoClipStart
import dev.khyber.ride.proto.VideoFrame
import dev.khyber.ride.proto.VideoFrames

/** One clip's records in the `camera` stream, given to [add]; see `VideoClipStart` in `session.proto`. Used from one thread. */
class ClipLog(private val clip: Int, private val add: (Record.Builder.() -> Unit) -> Unit) {
    private var pending = VideoFrames.newBuilder()
    private var firstUs: Long? = null

    /** From the first frame to the latest one. */
    var seconds = 0.0
        private set

    fun start(start: VideoClipStart.Builder) {
        val message = start.setClip(clip).build()
        add { videoClipStart = message }
    }

    fun frame(presentationTimeUs: Long, offset: Long, size: Int, keyFrame: Boolean) {
        val first = firstUs ?: presentationTimeUs.also { firstUs = it }
        seconds = (presentationTimeUs - first) / 1e6
        pending.addFrames(
            VideoFrame.newBuilder()
                .setPresentationTimeUs(presentationTimeUs).setOffset(offset).setSize(size).setKeyFrame(keyFrame),
        )
    }

    fun capture(capture: FrameCapture) {
        pending.addCaptures(capture)
    }

    /** Hands over what came since the last time, with a reading of both clocks to convert its times by. */
    fun flush() {
        val message = pending.setClip(clip)
            .addClocks(
                ClockReading.newBuilder()
                    .setMonotonicNs(System.nanoTime())
                    .setElapsedRealtimeNs(SystemClock.elapsedRealtimeNanos()),
            )
            .build()
        pending = VideoFrames.newBuilder()
        add { videoFrames = message }
    }

    /** [written] is null if the file couldn't be finished. */
    fun end(reason: VideoClipEnd.Reason, written: ClipFile.Written?) {
        flush()
        val message = VideoClipEnd.newBuilder().setClip(clip).setReason(reason)
        if (written != null) message.setBytes(written.bytes).setSha256(ByteString.copyFrom(written.sha256))
        val built = message.build()
        add { videoClipEnd = built }
    }
}
