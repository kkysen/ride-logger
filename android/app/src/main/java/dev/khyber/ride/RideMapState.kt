package dev.khyber.ride

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import uniffi.ride_ffi.SpeedScale

internal enum class CameraMode { Follow, Fit, Browse }

internal data class RailLayers(
    val lines: Boolean = true,
    val tracks: Boolean = true,
    val stations: Boolean = true,
)

/** Keep the camera and legend across the live panel, full screen, tab changes, and rotation. */
internal class RideMapState(live: Boolean) {
    var mode by mutableStateOf(if (live) CameraMode.Follow else CameraMode.Fit)
    var camera by mutableStateOf<MapCamera?>(null)
    var scale by mutableStateOf<SpeedScale?>(null)
    var byAccel by mutableStateOf(false)
    var gps by mutableStateOf(false)
    var rails by mutableStateOf(RailLayers())

    companion object {
        val saver = listSaver<RideMapState, String>(
            save = {
                with(it) {
                    listOf(
                        mode.name, camera?.lat.toString(), camera?.lon.toString(), camera?.zoom.toString(),
                        scale?.name.orEmpty(), byAccel.toString(), gps.toString(),
                        rails.lines.toString(), rails.tracks.toString(), rails.stations.toString(),
                    )
                }
            },
            restore = {
                RideMapState(false).apply {
                    mode = CameraMode.valueOf(it[0])
                    camera = it[1].toDoubleOrNull()?.let { lat -> MapCamera(lat, it[2].toDouble(), it[3].toDouble()) }
                    scale = it[4].takeIf(String::isNotEmpty)?.let(SpeedScale::valueOf)
                    byAccel = it[5].toBoolean()
                    gps = it[6].toBoolean()
                    rails = RailLayers(it[7].toBoolean(), it[8].toBoolean(), it[9].toBoolean())
                }
            },
        )
    }
}

@Composable
internal fun rememberRideMapState(live: Boolean, sessionId: String? = null) =
    rememberSaveable(live, sessionId, saver = RideMapState.saver) { RideMapState(live) }

internal val LocalLiveMapState = staticCompositionLocalOf<RideMapState?> { null }
