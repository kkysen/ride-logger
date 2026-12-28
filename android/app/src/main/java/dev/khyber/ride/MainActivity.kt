package dev.khyber.ride

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle

private enum class Page { Home, Viewer, Settings, Rides, Ride, Taps, RideTaps }

class MainActivity : ComponentActivity() {
    private var setup by mutableStateOf<RideSetup?>(null)
    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        setup = RideSetup.read(this)
    }

    /** The audio setting, for the next ride too; while recording, what the microphone is doing is in [RecorderService.state]. */
    private var audio by mutableStateOf(false)

    private val microphone = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        setup = RideSetup.read(this)
        if (granted) RecorderService.setAudio(true)
    }

    private fun switchAudio(on: Boolean) {
        audio = on
        AudioStreamRecorder.setEnabled(this, on)
        if (on && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            microphone.launch(Manifest.permission.RECORD_AUDIO)
        } else {
            RecorderService.setAudio(on)
        }
    }

    // Android only grants background location after foreground location, via its own settings screen.
    private val backgroundLocation = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        setup = RideSetup.read(this)
    }

    override fun onResume() {
        super.onResume()
        setup = RideSetup.read(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Units.load(this)
        audio = AudioStreamRecorder.enabled(this)
        Scanning.load(this)
        if (intent.getBooleanExtra("probe_mics", false)) MicProbe.run(this, intent.getBooleanExtra(MicProbe.CLIPS, false))
        // Sessions left unrecompressed (e.g. by an older version's limits) are redone in the background
        // whenever the app opens, not only after a ride ends; the upload after it does nothing until OneDrive is set up.
        RecompressWorker.enqueueThenUpload(this)
        if (savedInstanceState == null) {
            permissions.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                    Manifest.permission.POST_NOTIFICATIONS,
                    Manifest.permission.READ_PHONE_STATE,
                    Manifest.permission.NEARBY_WIFI_DEVICES,
                    Manifest.permission.BLUETOOTH_SCAN,
                    Manifest.permission.RECORD_AUDIO,
                ),
            )
        }
        setContent {
            RideTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    setup?.let { App(it) }
                }
            }
        }
    }

    @Composable
    private fun App(setup: RideSetup) {
        val state by RecorderService.state.collectAsStateWithLifecycle()
        if (!setup.storage && !state.recording) {
            StorageScreen {
                startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))
            }
            return
        }
        var page by rememberSaveable { mutableStateOf(Page.Home) }
        var parent by rememberSaveable { mutableStateOf(Page.Home) }
        var rideId by rememberSaveable { mutableStateOf("") }
        var plot by rememberSaveable { mutableStateOf(Plot.Graph) }
        val pages = rememberSaveableStateHolder()
        val liveMap = rememberRideMapState(state.recording, state.sessionId)
        fun openRide(id: String) {
            // The replay's tab, selected time, and map camera belong to that ride alone.
            if (rideId != id) pages.removeState(Page.Ride)
            parent = page
            rideId = id
            page = Page.Ride
        }
        fun openTaps() {
            parent = page
            page = Page.Taps
        }
        fun back() {
            page = when (page) {
                Page.Ride, Page.Taps, Page.RideTaps -> parent
                else -> Page.Home
            }
        }
        BackHandler(enabled = page != Page.Home, onBack = ::back)
        // Preserve the note draft and history scroll position when visiting another page.
        CompositionLocalProvider(LocalLiveMapState provides liveMap) {
            pages.SaveableStateProvider(page) {
                when (page) {
                    Page.Home -> if (state.recording) {
                        RecordingScreen(
                            state, plot, { plot = it },
                            onExpand = { page = Page.Viewer },
                            onAudio = ::switchAudio,
                            onStop = { RecorderService.stop(this) },
                            onRides = { page = Page.Rides },
                            onSettings = { page = Page.Settings },
                            onTaps = ::openTaps,
                        )
                    } else {
                        StartScreen(
                            setup, state.error, audio, ::switchAudio,
                            onStart = {
                                pages.removeState(Page.Viewer)
                                pages.removeState(Page.Taps)
                                RecorderService.start(this)
                            },
                            onSettings = { page = Page.Settings },
                            onRides = { page = Page.Rides },
                            onShowRide = ::openRide,
                            onPlot = { plot = it; page = Page.Viewer },
                            onTaps = ::openTaps,
                        )
                    }
                    Page.Viewer -> {
                        var showTaps by rememberSaveable { mutableStateOf(true) }
                        RideViewer(plot, { plot = it }, ::back, showTaps, { showTaps = !showTaps }) {
                            LivePlot(plot, compact = false, showTaps)
                        }
                    }
                    Page.Settings -> SettingsScreen(
                        setup, state.recording, if (state.recording) state.audio else audio, ::switchAudio,
                        onBackgroundLocation = { backgroundLocation.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION) },
                        onBack = ::back,
                    )
                    Page.Rides -> PastRidesScreen(
                        onBack = ::back,
                        onShowTaps = { id ->
                            // The ride being written gets its taps from the live list.
                            parent = Page.Rides
                            if (rideId != id) pages.removeState(Page.Ride)
                            pages.removeState(Page.RideTaps)
                            rideId = id
                            page = if (id == RecorderService.state.value.sessionId) Page.Taps else Page.RideTaps
                        },
                        onShowRide = ::openRide,
                    )
                    Page.Taps -> TapsScreen(::back)
                    Page.Ride -> PastRideScreen(rideId, ::back)
                    Page.RideTaps -> RideTapsScreen(rideId, ::back)
                }
            }
        }
    }
}
