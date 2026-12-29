package dev.khyber.ride

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.media.MediaCodec
import android.media.MediaFormat
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import android.view.PixelCopy
import android.view.Surface
import dev.khyber.ride.proto.VideoClipEnd.Reason
import dev.khyber.ride.proto.VideoClipStart
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

enum class CameraPhase { Closed, Opening, Ready, Filming, Finishing }

/** Why the camera isn't filming, when it's not because the rider stopped it. */
enum class CameraNotice { Failed, LowStorage }

data class CameraState(
    val phase: CameraPhase = CameraPhase.Closed,
    /** The clip's length and size so far. */
    val seconds: Double = 0.0,
    val bytes: Long = 0L,
    val exposure: ClipExposure = ClipExposure.Short,
    /** False where the phone picks the exposure itself. */
    val canSetExposure: Boolean = true,
    val notice: CameraNotice? = null,
)

/**
 * Films clips out the window beside the ride's recording, for calibration only: nothing else uses them.
 *
 * Everything runs on the camera's own thread, except writing the file ([ClipFile]).
 * Whatever fails ends up in [fail], which ends the clip, keeping what was filmed, and closes the camera;
 * the ride's recorders share nothing with this but [Health] and the stream from [openStream].
 */
class RideCamera(
    private val context: Context,
    private val dir: File,
    private val state: MutableStateFlow<CameraState>,
    private val openStream: () -> RecordStreamRecorder,
) {
    private val thread = HandlerThread("camera").apply { start() }
    private val handler = Handler(thread.looper)
    // A camera that opens after the ride ended still has to be closed, by whatever thread says so.
    private val executor = Executor { if (!handler.post(it)) it.run() }
    private val closed = CountDownLatch(1)

    // The rest is used only on the camera's thread.

    /** Where the rider's screen shows the preview; null once they leave it. */
    private class Preview(val surface: Surface, val rotationDegrees: Int)
    private var preview: Preview? = null

    /** Told apart from an earlier opening by callbacks that come late. */
    private var opening = 0
    private var setup: CameraSetup? = null
    private var device: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var iso = START_ISO
    private var ended = false

    private var clips = 0
    private var clip: Clip? = null

    private class Clip(
        val number: Int,
        val codec: MediaCodec,
        val input: Surface,
        val frameRate: Int,
        val file: ClipFile,
        val log: ClipLog,
    ) {
        var lastFrameMs = SystemClock.elapsedRealtime()

        /** Set once it's ending. */
        var reason: Reason? = null
        var encoded = false
    }

    /** Shows the camera on [surface], for as long as it exists. */
    fun open(surface: Surface, rotationDegrees: Int) = step {
        if (ended || preview?.surface === surface) return@step
        preview = Preview(surface, rotationDegrees)
        state.update { it.copy(notice = null, seconds = 0.0, bytes = 0L) }
        // Else the clip that's ending opens it again once it has ended.
        if (clip == null) {
            closeDevice()
            openDevice()
        }
    }

    fun close() = step { leave(Reason.REASON_LEFT_SCREEN) }

    fun startClip() = step { if (clip == null && session != null) beginClip() }

    fun stopClip() = step { endClip(Reason.REASON_STOPPED) }

    fun setExposure(exposure: ClipExposure) = step {
        state.update { it.copy(exposure = exposure) }
        repeat()
    }

    /** Ends the clip and closes the camera for good, waiting a moment for what was filmed to be written. */
    fun shutdown() {
        step {
            ended = true
            leave(Reason.REASON_RIDE_ENDED)
        }
        if (!closed.await(SHUTDOWN_MS, TimeUnit.MILLISECONDS)) {
            Health.report(SOURCE, IllegalStateException("the camera took too long to close"))
        }
        thread.quitSafely()
    }

    private fun step(block: () -> Unit) {
        handler.post { contained(block) }
    }

    private inline fun contained(block: () -> Unit) {
        try {
            block()
        } catch (e: Throwable) {
            fail(e)
        }
    }

    private fun fail(e: Throwable) {
        Health.report(SOURCE, e)
        state.update { it.copy(notice = CameraNotice.Failed) }
        leave(Reason.REASON_FAILED)
    }

    private fun leave(reason: Reason) {
        preview = null
        if (clip != null) endClip(reason) else closeDevice()
    }

    @SuppressLint("MissingPermission") // The screen asks for it before opening the camera; refused, this throws and is contained.
    private fun openDevice() {
        state.update { it.copy(phase = CameraPhase.Opening) }
        val manager = context.getSystemService(CameraManager::class.java)
        val setup = CameraSetup(manager).also { setup = it }
        state.update { it.copy(canSetExposure = setup.manualExposure) }
        val current = ++opening
        manager.openCamera(
            setup.id, executor,
            object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    if (current != opening) {
                        camera.close()
                        return
                    }
                    contained {
                        device = camera
                        handler.post(ticks)
                        configure()
                    }
                }

                override fun onDisconnected(camera: CameraDevice) = lost(camera, "another app took the camera")

                override fun onError(camera: CameraDevice, error: Int) = lost(camera, "the camera failed (error $error)")

                private fun lost(camera: CameraDevice, message: String) {
                    if (current == opening) fail(IllegalStateException(message)) else camera.close()
                }
            },
        )
    }

    private fun closeDevice() {
        opening++
        handler.removeCallbacks(ticks)
        closeSession()
        Health.guard(SOURCE) { device?.close() }
        device = null
        state.update { it.copy(phase = CameraPhase.Closed) }
        if (ended) closed.countDown()
    }

    private fun closeSession() {
        Health.guard(SOURCE) { session?.close() }
        session = null
    }

    private fun request(frameRate: Int, encoder: Surface?, tag: Int?): CaptureRequest {
        val request = checkNotNull(device).createCaptureRequest(CameraDevice.TEMPLATE_RECORD)
        request.addTarget(checkNotNull(preview).surface)
        encoder?.let(request::addTarget)
        checkNotNull(setup).apply(request, frameRate, state.value.exposure, iso)
        request.setTag(tag)
        return request.build()
    }

    private fun request() = request(clip?.frameRate ?: checkNotNull(setup).frameRates.first(), clip?.input, clip?.number)

    private fun sessionConfig(request: CaptureRequest, encoder: Surface?, callback: CameraCaptureSession.StateCallback): SessionConfiguration {
        val outputs = listOfNotNull(
            OutputConfiguration(checkNotNull(preview).surface),
            // By default, frames for an encoder are moved to another clock; these keep the sensor's own timestamps.
            encoder?.let { OutputConfiguration(it).apply { timestampBase = OutputConfiguration.TIMESTAMP_BASE_SENSOR } },
        )
        return SessionConfiguration(SessionConfiguration.SESSION_REGULAR, outputs, executor, callback).apply { sessionParameters = request }
    }

    /** Sends the camera to the preview, and to the clip's encoder if there is a clip. */
    private fun configure() {
        val target = clip
        val current = opening
        val callback = object : CameraCaptureSession.StateCallback() {
            private fun stale() = current != opening || clip !== target || target?.reason != null

            override fun onConfigured(configured: CameraCaptureSession) {
                if (stale()) return
                contained {
                    session = configured
                    repeat()
                    target?.lastFrameMs = SystemClock.elapsedRealtime()
                    if (target == null) {
                        Health.clear(SOURCE)
                        state.update { it.copy(phase = CameraPhase.Ready) }
                    }
                }
            }

            override fun onConfigureFailed(failed: CameraCaptureSession) {
                if (!stale()) fail(IllegalStateException("the camera refused its setup"))
            }
        }
        checkNotNull(device).createCaptureSession(sessionConfig(request(), target?.input, callback))
    }

    private fun repeat() {
        // The screen can take the surface away just before saying so.
        if (preview?.surface?.isValid != true) return
        session?.setRepeatingRequest(request(), captures, handler)
    }

    private val captures = object : CameraCaptureSession.CaptureCallback() {
        override fun onCaptureCompleted(session: CameraCaptureSession, request: CaptureRequest, result: TotalCaptureResult) {
            val clip = clip ?: return
            if (request.tag != clip.number) return
            contained { frameCapture(result)?.let(clip.log::capture) }
        }
    }

    private fun beginClip() {
        if (dir.usableSpace < ClipFile.RESERVED_BYTES) {
            state.update { it.copy(notice = CameraNotice.LowStorage) }
            return
        }
        val stream = openStream()
        val setup = checkNotNull(setup)
        val (codec, input, format) = openEncoder(setup)
        try {
            val number = clips + 1
            val mime = checkNotNull(format.getString(MediaFormat.KEY_MIME))
            val name = "clip-$number.${if (mime == MediaFormat.MIMETYPE_VIDEO_HEVC) "h265" else "h264"}"
            val log = ClipLog(number) { stream.add(it) }
            val file = ClipFile(
                File(dir, name),
                onLowStorage = { step { lowStorage(number) } },
                onFailure = { e -> step { if (clip?.number == number) fail(e) else Health.report(SOURCE, e) } },
            )
            clips = number
            clip = Clip(number, codec, input, format.getInteger(MediaFormat.KEY_FRAME_RATE), file, log)
            log.start(
                VideoClipStart.newBuilder()
                    .setFile(name)
                    .setMimeType(mime)
                    .setEncoder(codec.name)
                    .setWidth(setup.size.width)
                    .setHeight(setup.size.height)
                    .setFrameRate(format.getInteger(MediaFormat.KEY_FRAME_RATE))
                    .setBitRate(format.getInteger(MediaFormat.KEY_BIT_RATE))
                    .setDisplayRotationDegrees(checkNotNull(preview).rotationDegrees)
                    .also(setup::describe),
            )
        } catch (e: Throwable) {
            // From here on, ending the clip releases them.
            if (clip == null) release(codec, input)
            throw e
        }
        state.update { it.copy(phase = CameraPhase.Filming, notice = null, seconds = 0.0, bytes = 0L) }
        codec.start()
        configure()
    }

    /** The first encoder, by frame rate and then codec, that both it and the camera accept. */
    private fun openEncoder(setup: CameraSetup): Triple<MediaCodec, Surface, MediaFormat> {
        var refused: Throwable? = null
        for (frameRate in setup.frameRates) {
            for (mime in listOf(MediaFormat.MIMETYPE_VIDEO_HEVC, MediaFormat.MIMETYPE_VIDEO_AVC)) {
                var codec: MediaCodec? = null
                var input: Surface? = null
                try {
                    codec = MediaCodec.createEncoderByType(mime)
                    val video = codec.codecInfo.getCapabilitiesForType(mime).videoCapabilities
                    check(video == null || video.areSizeAndRateSupported(setup.size.width, setup.size.height, frameRate.toDouble())) {
                        "${codec.name} doesn't encode ${setup.size} at $frameRate frames per second"
                    }
                    val format = videoFormat(mime, setup.size, frameRate)
                    codec.setCallback(encoded, handler)
                    codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                    input = codec.createInputSurface()
                    check(cameraSupports(frameRate, input)) { "the camera doesn't film $mime at $frameRate frames per second" }
                    return Triple(codec, input, format)
                } catch (e: Throwable) {
                    Log.w("RideCamera", "$mime at $frameRate frames per second refused", e)
                    refused = e
                    release(codec, input)
                }
            }
        }
        throw IllegalStateException("no video encoder works", refused)
    }

    private fun cameraSupports(frameRate: Int, encoder: Surface): Boolean {
        val ignored = object : CameraCaptureSession.StateCallback() {
            override fun onConfigured(session: CameraCaptureSession) = Unit
            override fun onConfigureFailed(session: CameraCaptureSession) = Unit
        }
        return try {
            checkNotNull(device).isSessionConfigurationSupported(sessionConfig(request(frameRate, encoder, null), encoder, ignored))
        } catch (_: UnsupportedOperationException) {
            // The phone can't say ahead of time.
            true
        }
    }

    private fun release(codec: MediaCodec?, input: Surface?) {
        // `release` also stops it, and unlike `stop` works after an error.
        Health.guard(SOURCE) { codec?.release() }
        Health.guard(SOURCE) { input?.release() }
    }

    private val encoded = object : MediaCodec.Callback() {
        override fun onInputBufferAvailable(codec: MediaCodec, index: Int) = Unit

        override fun onOutputFormatChanged(codec: MediaCodec, format: MediaFormat) = Unit

        override fun onOutputBufferAvailable(codec: MediaCodec, index: Int, info: MediaCodec.BufferInfo) {
            val clip = clip
            if (clip == null || clip.codec !== codec || clip.encoded) return
            contained {
                val data = ByteArray(info.size)
                if (info.size > 0) checkNotNull(codec.getOutputBuffer(index)).apply { position(info.offset) }.get(data)
                codec.releaseOutputBuffer(index, false)
                if (data.isNotEmpty()) {
                    val offset = clip.file.append(data)
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                        clip.lastFrameMs = SystemClock.elapsedRealtime()
                        clip.log.frame(info.presentationTimeUs, offset, data.size, info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0)
                    }
                }
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) finishFile(clip)
            }
        }

        override fun onError(codec: MediaCodec, e: MediaCodec.CodecException) {
            if (clip?.codec === codec) fail(e)
        }
    }

    private fun lowStorage(number: Int) {
        if (clip?.number != number || clip?.reason != null) return
        state.update { it.copy(notice = CameraNotice.LowStorage) }
        endClip(Reason.REASON_LOW_STORAGE)
    }

    /** Stops filming, and lets the encoder finish the frames it has. Only the first reason counts. */
    private fun endClip(reason: Reason) {
        val clip = clip ?: return
        if (clip.reason != null) return
        clip.reason = reason
        state.update { it.copy(phase = CameraPhase.Finishing) }
        Health.guard(SOURCE) { session?.stopRepeating() }
        closeSession()
        try {
            clip.codec.signalEndOfInputStream()
            handler.postDelayed({ finishFile(clip) }, FINISH_MS)
        } catch (e: Throwable) {
            // An encoder that failed or never started has no more frames to give.
            if (reason != Reason.REASON_FAILED) Health.report(SOURCE, e)
            finishFile(clip)
        }
    }

    private fun finishFile(clip: Clip) {
        if (clip.encoded) return
        clip.encoded = true
        release(clip.codec, clip.input)
        val finish = Health.guard(SOURCE) { clip.file.finish { written -> handler.post { finishClip(clip, written) } } }
        // A disk that hangs mustn't keep the camera from closing; the clip then reads as one cut off.
        if (finish == null) finishClip(clip, null) else handler.postDelayed({ finishClip(clip, null) }, FINISH_MS)
    }

    private fun finishClip(ended: Clip, written: ClipFile.Written?) {
        if (clip !== ended) return
        clip = null
        contained {
            ended.log.end(ended.reason ?: Reason.REASON_UNSPECIFIED, written)
            state.update { it.copy(seconds = ended.log.seconds, bytes = written?.bytes ?: ended.file.bytes) }
        }
        when {
            preview == null -> closeDevice()
            device == null -> contained { openDevice() }
            // Back to only the preview, which has a new surface if the rider left the screen and came back.
            else -> contained { configure() }
        }
    }

    private val ticks = object : Runnable {
        override fun run() {
            contained {
                val clip = clip
                if (clip != null && clip.reason == null) {
                    clip.log.flush()
                    state.update { it.copy(seconds = clip.log.seconds, bytes = clip.file.bytes) }
                    check(SystemClock.elapsedRealtime() - clip.lastFrameMs < STALL_MS) { "no video came from the camera for ${STALL_MS / 1000} s" }
                }
                meter()
            }
            if (device != null) handler.postDelayed(this, TICK_MS)
        }
    }

    private val picture = Bitmap.createBitmap(32, 18, Bitmap.Config.ARGB_8888)

    /** Follows the light with the ISO, from the preview. Failing leaves the ISO where it is and the clip going. */
    private fun meter() {
        val range = setup?.isoRange?.takeIf { setup?.manualExposure == true } ?: return
        val surface = preview?.surface?.takeIf { it.isValid } ?: return
        if (session == null) return
        val current = opening
        try {
            PixelCopy.request(
                surface, picture,
                { result ->
                    if (result == PixelCopy.SUCCESS && current == opening) contained {
                        val next = nextIso(iso, brightness(picture), range)
                        if (next != iso) {
                            iso = next
                            repeat()
                        }
                    }
                },
                handler,
            )
        } catch (e: IllegalArgumentException) {
            Log.w("RideCamera", "couldn't read the preview", e)
        }
    }

    companion object {
        const val SOURCE = "camera"

        /** The preview's size, which every phone's camera offers, in the shape of the video. */
        const val PREVIEW_WIDTH = 1280
        const val PREVIEW_HEIGHT = 720

        private const val START_ISO = 1600
        private const val TICK_MS = 500L
        private const val STALL_MS = 5_000L
        private const val FINISH_MS = 1_500L
        private const val SHUTDOWN_MS = 4_000L
    }
}
