package dev.khyber.ride

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import android.os.Environment
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.khyber.ride.onedrive.OneDriveAuth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.ride_ffi.coreVersion

/** Read again on resume, including the trip back from system settings. */
internal data class RideSetup(
    val storage: Boolean,
    val location: Boolean,
    val precise: Boolean,
    val locationOn: Boolean,
    val background: Boolean,
    val unrestricted: Boolean,
    val microphone: Boolean,
    val wallet: Boolean,
) {
    fun warnings(audio: Boolean): List<String> = buildList {
        if (!locationOn) add("Location is turned off on this phone.")
        if (!location) add("Location access is denied. Allow it in app settings.")
        else if (!precise) add("Precise location is off. Allow it for more accurate speed and position.")
        if (audio && !microphone) add("To record audio, allow microphone access.")
        if (!background) add("If Android stops and restarts recording, it can only use location with \"Allow all the time\".")
        if (!unrestricted) add("Battery optimization can stop recording mid-ride; exempting this app makes that much less likely.")
    }

    companion object {
        fun read(context: Context): RideSetup = with(context) {
            fun allowed(permission: String) = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
            val fine = allowed(Manifest.permission.ACCESS_FINE_LOCATION)
            RideSetup(
                Environment.isExternalStorageManager(),
                fine || allowed(Manifest.permission.ACCESS_COARSE_LOCATION),
                fine,
                getSystemService(LocationManager::class.java).isLocationEnabled,
                allowed(Manifest.permission.ACCESS_BACKGROUND_LOCATION),
                getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName),
                allowed(Manifest.permission.RECORD_AUDIO),
                WalletListener.allowed(this),
            )
        }
    }
}

@Composable
internal fun SettingSwitch(label: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    val view = LocalView.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp)
            .toggleable(checked, enabled = enabled, role = Role.Switch) {
                view.performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM)
                onChange(it)
            },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
private fun SettingsGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
            content()
        }
    }
}

@Composable
internal fun SettingsScreen(
    setup: RideSetup,
    recording: Boolean,
    audio: Boolean,
    onAudio: (Boolean) -> Unit,
    onBackgroundLocation: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val app = Uri.parse("package:${context.packageName}")
    val warnings = setup.warnings(audio)
    val rustCoreStatus = remember {
        try {
            "Rust core ${coreVersion()}"
        } catch (e: Throwable) {
            Log.e("RideLogger", "Rust core failed to load", e)
            "Rust core failed to load:\n${Log.getStackTraceString(e)}"
        }
    }
    Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 640.dp).fillMaxSize()) {
            RideHeader("Settings", onBack)
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 14.dp).padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (warnings.isNotEmpty()) {
                    SettingsGroup("Some setup is missing") {
                        for (warning in warnings) Text(warning, style = MaterialTheme.typography.bodyMedium)
                        if (!setup.location || !setup.locationOn) Text("Without location, the ride still records other sensors.")
                        if (!setup.locationOn) {
                            HapticButton(onClick = { context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }) {
                                Text("Open location settings")
                            }
                        }
                        if (!setup.precise || (audio && !setup.microphone)) {
                            HapticButton(onClick = { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, app)) }) {
                                Text("Open app settings")
                            }
                        }
                        if (!setup.background && setup.location) {
                            HapticButton(onClick = onBackgroundLocation) { Text("Allow location all the time") }
                        }
                        if (!setup.unrestricted) {
                            HapticButton(onClick = {
                                context.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, app))
                            }) { Text("Don't optimize battery for this app") }
                        }
                    }
                }
                SettingsGroup("Recording and audio") {
                    SettingSwitch(
                        "Record audio (lossless, ~100 MB/h; also records conversations nearby)",
                        audio, enabled = !recording, onChange = onAudio,
                    )
                }
                SettingsGroup("Units") { Units.Settings() }
                SettingsGroup("Radio") { Scanning.Settings() }
                SettingsGroup("Permissions") {
                    if (!setup.wallet) {
                        Text("To record OMNY taps: Ride Logger keeps only Google Wallet's notifications.", style = MaterialTheme.typography.bodyMedium)
                        HapticOutlinedButton(onClick = {
                            context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                        }) { Text("Allow Google Wallet notifications") }
                    }
                    HapticOutlinedButton(onClick = { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, app)) }) {
                        Text("Open app settings")
                    }
                }
                SettingsGroup("OneDrive") { OneDriveSettings() }
                SettingsGroup("About") { Version(rustCoreStatus) }
            }
        }
    }
}

@Composable
private fun OneDriveSettings() {
    val context = LocalContext.current
    val auth = remember { OneDriveAuth(context) }
    var status by remember { mutableStateOf(if (auth.signedIn) "OneDrive: signed in" else "OneDrive: not signed in") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Text(if (auth.configured) status else "OneDrive: no client ID in this build", style = MaterialTheme.typography.bodyMedium)
    if (!auth.configured) return
    HapticButton(enabled = !busy, onClick = {
        busy = true
        scope.launch {
            try {
                val code = withContext(Dispatchers.IO) { auth.startDeviceCode() }
                status = "Go to ${code.verificationUri} and enter ${code.userCode}"
                withContext(Dispatchers.IO) { auth.awaitDeviceCode(code) }
                status = "OneDrive: signed in"
                RecompressWorker.enqueueThenUpload(context)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                status = "OneDrive sign-in failed: ${e.message}"
            } finally {
                busy = false
            }
        }
    }) { Text(if (auth.signedIn) "Sign in again" else "Sign in to OneDrive") }
    HapticOutlinedButton(onClick = { RecompressWorker.enqueueThenUpload(context) }) { Text("Upload now") }
}
