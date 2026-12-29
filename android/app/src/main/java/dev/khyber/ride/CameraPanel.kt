package dev.khyber.ride

import android.Manifest
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** The camera for filming a clip out the window, which closes, ending the clip, once this leaves the screen. */
@Composable
internal fun LiveCamera(onClose: () -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    val state by RecorderService.camera.collectAsStateWithLifecycle()
    var allowed by remember {
        mutableStateOf(context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
    var asked by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!allowed && !asked) {
            asked = true
            ask.launch(Manifest.permission.CAMERA)
        }
    }
    // It may have been allowed in the phone's settings meanwhile.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        allowed = context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    }
    val filming = state.phase == CameraPhase.Filming
    val view = LocalView.current
    val activity = LocalActivity.current
    if (filming) {
        // The screen timing out or the phone turning would leave this screen, and end the clip.
        DisposableEffect(view, activity) {
            view.keepScreenOn = true
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LOCKED
            onDispose {
                view.keepScreenOn = false
                activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
    }
    var holder by remember { mutableStateOf<SurfaceHolder?>(null) }
    fun open() {
        holder?.surface?.takeIf { it.isValid }?.let { RecorderService.openCamera(it, (view.display?.rotation ?: 0) * 90) }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { open() }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { RecorderService.closeCamera() }
    CameraPanel(
        state, allowed,
        onAllow = { ask.launch(Manifest.permission.CAMERA) },
        onOpen = ::open,
        onStart = RecorderService::startClip,
        onStop = RecorderService::stopClip,
        onExposure = RecorderService::setExposure,
        onClose = onClose,
        modifier = modifier,
    ) {
        AndroidView(
            factory = {
                SurfaceView(it).apply {
                    getHolder().setFixedSize(RideCamera.PREVIEW_WIDTH, RideCamera.PREVIEW_HEIGHT)
                    getHolder().addCallback(object : SurfaceHolder.Callback {
                        override fun surfaceCreated(created: SurfaceHolder) = Unit

                        override fun surfaceChanged(changed: SurfaceHolder, format: Int, width: Int, height: Int) {
                            holder = changed
                            RecorderService.openCamera(changed.surface, (display?.rotation ?: 0) * 90)
                        }

                        override fun surfaceDestroyed(destroyed: SurfaceHolder) {
                            holder = null
                            RecorderService.closeCamera()
                        }
                    })
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

/** The preview beside its controls, which all keep their places whatever the camera does. */
@Composable
internal fun CameraPanel(
    state: CameraState,
    allowed: Boolean,
    onAllow: () -> Unit,
    onOpen: () -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onExposure: (ClipExposure) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    preview: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val screen = LocalConfiguration.current
    val shape = if (screen.screenWidthDp > screen.screenHeightDp) 16f / 9 else 9f / 16
    BoxWithConstraints(modifier) {
        val roomy = maxHeight >= 250.dp
        Row(Modifier.fillMaxSize().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.weight(1f).fillMaxSize(), contentAlignment = Alignment.Center) {
                Box(Modifier.aspectRatio(shape).background(Color.Black)) { if (allowed) preview() }
            }
            Column(Modifier.weight(1f).fillMaxSize()) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    ClipSize(state, Modifier.weight(1f))
                    RideIconButton(RideIcon.Close, "Close the camera", onClose)
                }
                if (roomy) {
                    Text(
                        cameraMessage(state, allowed),
                        Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (!allowed || state.notice != null) colors.error else colors.onSurfaceVariant,
                        overflow = TextOverflow.Ellipsis,
                    )
                } else {
                    Spacer(Modifier.weight(1f))
                }
                ExposureChoice(state, onExposure)
                Spacer(Modifier.height(8.dp))
                ClipButton(state, allowed, onAllow, onOpen, onStart, onStop)
            }
        }
    }
}

@Composable
private fun ClipSize(state: CameraState, modifier: Modifier) {
    val length = clockDuration(state.seconds)
    val size = "%.0f MB".format(state.bytes / 1e6)
    Column(modifier.semantics(mergeDescendants = true) { contentDescription = "Clip length $length, size $size" }) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val dot = if (state.phase == CameraPhase.Filming) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outlineVariant
            Box(Modifier.size(9.dp).background(dot, CircleShape))
            FittedText(length, 18.sp)
        }
        FittedText(size, 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

internal fun cameraMessage(state: CameraState, allowed: Boolean): String = when {
    !allowed -> "No camera access. If Allow does nothing, use phone settings. The ride is still recording."
    state.notice == CameraNotice.Failed -> "The camera stopped working. Earlier video is saved, and the ride is still recording."
    state.notice == CameraNotice.LowStorage -> "There isn't enough free storage to film. The ride is still recording."
    state.phase == CameraPhase.Filming -> "Hold the phone still against the window."
    !state.canSetExposure -> "This phone doesn't let the app choose the shutter speed."
    else -> "If it's too dark to make things out, pick a slower shutter. Moving things will blur more."
}

@Composable
private fun ExposureChoice(state: CameraState, onExposure: (ClipExposure) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(colors.surfaceVariant).selectableGroup(),
    ) {
        for (exposure in ClipExposure.entries) {
            val chosen = state.canSetExposure && state.exposure == exposure
            val label = when (exposure) {
                ClipExposure.Short -> "Sharpest, 1/500 second"
                ClipExposure.Medium -> "Balanced, 1/250 second"
                ClipExposure.Long -> "Best in the dark, 1/125 second"
            }
            Box(
                Modifier.weight(1f).height(48.dp).clip(MaterialTheme.shapes.medium)
                    .background(if (chosen) colors.primaryContainer else Color.Transparent)
                    .selectable(chosen, state.canSetExposure, Role.RadioButton, onClick = hapticClick { onExposure(exposure) })
                    .semantics { contentDescription = label },
                contentAlignment = Alignment.Center,
            ) {
                FittedText(
                    "1/${exposure.perSecond}", 14.sp, minSize = 10.sp,
                    color = when {
                        !state.canSetExposure -> colors.outline
                        chosen -> colors.onPrimaryContainer
                        else -> colors.onSurfaceVariant
                    },
                )
            }
        }
    }
}

@Composable
private fun ClipButton(
    state: CameraState,
    allowed: Boolean,
    onAllow: () -> Unit,
    onOpen: () -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit,
) {
    val (label, action) = when {
        !allowed -> "Allow" to onAllow
        state.phase == CameraPhase.Filming -> "Stop filming" to onStop
        state.phase == CameraPhase.Closed && state.notice == CameraNotice.Failed -> "Try again" to onOpen
        else -> "Film" to onStart
    }
    val stop = allowed && state.phase == CameraPhase.Filming
    val ready = !allowed || stop || state.phase == CameraPhase.Ready ||
        state.phase == CameraPhase.Closed && state.notice == CameraNotice.Failed
    HapticButton(action, Modifier.fillMaxWidth().height(52.dp), enabled = ready) {
        val tint = if (ready) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.outline
        Box(Modifier.size(13.dp).background(tint, if (stop) RoundedCornerShape(3.dp) else CircleShape))
        Spacer(Modifier.size(8.dp))
        FittedText(label, 16.sp, color = tint)
    }
}
