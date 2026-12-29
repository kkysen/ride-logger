package dev.khyber.ride

import android.graphics.Bitmap
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.util.Range
import android.util.Size
import dev.khyber.ride.proto.FrameCapture
import dev.khyber.ride.proto.VideoClipStart
import kotlin.math.pow

/** How long each frame is exposed for: longer is brighter in the dark, and blurs what passes more. */
enum class ClipExposure(val perSecond: Int) {
    Short(500),
    Medium(250),
    Long(125);

    val nanos get() = 1_000_000_000L / perSecond
}

/** The back camera, and what of it the app can set. */
class CameraSetup(manager: CameraManager) {
    val id: String
    private val info: CameraCharacteristics

    init {
        val cameras = manager.cameraIdList.map { it to manager.getCameraCharacteristics(it) }
        val back = cameras.firstOrNull { (_, c) -> c[CameraCharacteristics.LENS_FACING] == CameraMetadata.LENS_FACING_BACK }
        val (backId, backInfo) = checkNotNull(back) { "the phone has no back camera" }
        id = backId
        info = backInfo
    }

    private val outputs = checkNotNull(info[CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP]) { "the camera lists no sizes" }
    private val fpsRanges = info[CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES].orEmpty()

    val size: Size = outputs.getOutputSizes(MediaCodec::class.java).orEmpty()
        .filter { it.width * 9 == it.height * 16 && it.height <= 1080 }
        .maxByOrNull { it.height }
        ?: error("the camera films no 16:9 video up to 1080p")

    /** The frame rates to try, best first. */
    val frameRates: List<Int> = run {
        val fastest = outputs.getOutputMinFrameDuration(MediaCodec::class.java, size)
        // Durations are rounded, as 16,666,667 ns.
        val sixty = fastest in 1..16_700_000 && fpsRanges.any { it.upper == 60 }
        if (sixty) listOf(60, 30) else listOf(30)
    }

    val isoRange: Range<Int>? = info[CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE]
    private val exposureRange: Range<Long>? = info[CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE]
    val manualExposure: Boolean = isoRange != null && exposureRange != null &&
        info[CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES].has(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR)
    private val fixedFocus = info[CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES].has(CameraMetadata.CONTROL_AF_MODE_OFF) &&
        (info[CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE] ?: 0f) > 0f
    private val steadyLens = info[CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION]
        .has(CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_OFF)

    /** [iso] is used only where the app can set the exposure. */
    fun apply(request: CaptureRequest.Builder, frameRate: Int, exposure: ClipExposure, iso: Int) {
        fpsRanges.filter { it.upper == frameRate }.maxByOrNull { it.lower }?.let {
            request.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, it)
        }
        if (manualExposure) {
            request.set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_OFF)
            request.set(CaptureRequest.SENSOR_EXPOSURE_TIME, checkNotNull(exposureRange).clamp(exposure.nanos))
            request.set(CaptureRequest.SENSOR_SENSITIVITY, checkNotNull(isoRange).clamp(iso))
            request.set(CaptureRequest.SENSOR_FRAME_DURATION, 1_000_000_000L / frameRate)
        }
        if (fixedFocus) {
            request.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_OFF)
            request.set(CaptureRequest.LENS_FOCUS_DISTANCE, 0f)
        }
        if (steadyLens) request.set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE, CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_OFF)
        request.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF)
    }

    fun describe(start: VideoClipStart.Builder) {
        val sensor = info[CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE]
        start.setCameraId(id)
            .setTimestampSource(
                info[CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE] ?: CameraMetadata.SENSOR_INFO_TIMESTAMP_SOURCE_UNKNOWN,
            )
            .setSensorOrientationDegrees(info[CameraCharacteristics.SENSOR_ORIENTATION] ?: 0)
            .setFocalLengthMm(info[CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS]?.firstOrNull() ?: 0f)
            .setSensorWidthMm(sensor?.width ?: 0f)
            .setSensorHeightMm(sensor?.height ?: 0f)
            .setManualExposure(manualExposure)
    }

    private fun IntArray?.has(mode: Int) = this != null && mode in this
}

/** What the camera says it did, or null without a time to match it to a frame by. */
fun frameCapture(result: CaptureResult): FrameCapture? {
    val capture = FrameCapture.newBuilder().setSensorTimestampNs(result[CaptureResult.SENSOR_TIMESTAMP] ?: return null)
    result[CaptureResult.SENSOR_EXPOSURE_TIME]?.let(capture::setExposureTimeNs)
    result[CaptureResult.SENSOR_SENSITIVITY]?.let(capture::setIso)
    result[CaptureResult.SENSOR_ROLLING_SHUTTER_SKEW]?.let(capture::setRollingShutterSkewNs)
    result[CaptureResult.LENS_FOCUS_DISTANCE]?.let(capture::setFocusDistanceDiopters)
    result[CaptureResult.CONTROL_AE_MODE]?.let(capture::setAeMode)
    result[CaptureResult.CONTROL_AF_MODE]?.let(capture::setAfMode)
    result[CaptureResult.LENS_OPTICAL_STABILIZATION_MODE]?.let(capture::setOpticalStabilizationMode)
    result[CaptureResult.CONTROL_VIDEO_STABILIZATION_MODE]?.let(capture::setVideoStabilizationMode)
    return capture.build()
}

private const val BIT_RATE = 20_000_000

fun videoFormat(mime: String, size: Size, frameRate: Int): MediaFormat =
    MediaFormat.createVideoFormat(mime, size.width, size.height).apply {
        setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
        setInteger(MediaFormat.KEY_BIT_RATE, BIT_RATE)
        setInteger(MediaFormat.KEY_FRAME_RATE, frameRate)
        setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        // So any part of the file decodes from its next key frame, even with the start damaged.
        setInteger(MediaFormat.KEY_PREPEND_HEADER_TO_SYNC_FRAMES, 1)
        // Realtime.
        setInteger(MediaFormat.KEY_PRIORITY, 0)
    }

/** How bright the picture is on average, from 0 to 1, as shown (not linear in the light). */
fun brightness(picture: Bitmap): Double {
    val pixels = IntArray(picture.width * picture.height)
    picture.getPixels(pixels, 0, picture.width, 0, 0, picture.width, picture.height)
    val sum = pixels.sumOf { 0.2126 * (it shr 16 and 0xff) + 0.7152 * (it shr 8 and 0xff) + 0.0722 * (it and 0xff) }
    return sum / (255 * pixels.size)
}

/**
 * The ISO to use next, given how bright the picture came out with [iso].
 * With the exposure time set by the app, Android no longer picks the ISO itself.
 * It moves only once the picture is well off, and by no more than 3 times, so it settles instead of flickering.
 */
fun nextIso(iso: Int, brightness: Double, range: Range<Int>): Int {
    val off = (TARGET_BRIGHTNESS / brightness.coerceAtLeast(0.02)).pow(GAMMA)
    if (off in 0.75..1.33) return range.clamp(iso)
    return range.clamp((iso * off.coerceIn(1 / 3.0, 3.0)).toInt())
}

private const val TARGET_BRIGHTNESS = 0.42
private const val GAMMA = 2.2
