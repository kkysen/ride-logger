package dev.khyber.ride

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
internal fun StorageScreen(onGrant: () -> Unit) {
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium)
        Text("Recordings are kept in shared storage so an uninstall can't delete them; this needs all-files access.")
        HapticButton(onClick = onGrant) { Text("Grant all-files access") }
    }
}

@Composable
internal fun StartScreen(
    setup: RideSetup,
    error: String?,
    audio: Boolean,
    onAudio: (Boolean) -> Unit,
    onStart: () -> Unit,
    onSettings: () -> Unit,
    onShowRide: (String) -> Unit,
    onPlot: (Plot) -> Unit,
    onTaps: () -> Unit,
    onShowTaps: (String) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val warnings = setup.warnings(audio)
    val rides = rideFolders()
    Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            Modifier.widthIn(max = 560.dp).fillMaxWidth(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(key = "start") {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            Modifier.size(46.dp).clip(MaterialTheme.shapes.medium)
                                .background(Brush.linearGradient(listOf(Color(0xFF2A78D6), Color(0xFF0D366B)))),
                            contentAlignment = Alignment.Center,
                        ) {
                            Image(painterResource(R.drawable.ic_launcher_foreground), null, Modifier.fillMaxSize())
                        }
                        Text(
                            stringResource(R.string.app_name),
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        RideIconButton(RideIcon.Settings, "Open settings", onSettings)
                    }
                    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large) {
                        Column(Modifier.padding(horizontal = 18.dp, vertical = 16.dp)) {
                            Text("Not recording", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                            Text(
                                "Start recording to see live data",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.onSurfaceVariant,
                                modifier = Modifier.padding(top = 4.dp, bottom = 18.dp),
                            )
                            Row(
                                Modifier.fillMaxWidth().height(68.dp).clip(MaterialTheme.shapes.medium)
                                    .background(colors.primary).rideClick("Start recording", onStart),
                                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(Modifier.size(17.dp).background(colors.onPrimary, CircleShape))
                                Text("Start", color = colors.onPrimary, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                            }
                            SettingSwitch(if (audio) "Audio on" else "Audio off", audio, onChange = onAudio)
                            if (audio) {
                                Text(
                                    if (setup.microphone) "Also records conversations nearby." else "To record audio, allow microphone access.",
                                    color = if (setup.microphone) colors.onSurfaceVariant else colors.error,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                    if (error != null) Text(error, color = colors.error)
                    if (warnings.isNotEmpty()) {
                        Row(
                            Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).rideClick("Review setup issues", onSettings)
                                .padding(horizontal = 8.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            RideGlyph(RideIcon.Alert, tint = colors.error)
                            Text(
                                when {
                                    !setup.locationOn -> "Location is turned off on this phone."
                                    !setup.location -> "Location access isn't allowed yet."
                                    warnings.size == 1 -> "1 setup issue"
                                    else -> "${warnings.size} setup issues"
                                },
                                Modifier.weight(1f),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Text("Review", color = colors.primary, style = MaterialTheme.typography.labelLarge)
                            RideGlyph(RideIcon.Next, Modifier.size(16.dp), colors.primary)
                        }
                    }
                    LastRecording(onPlot, onTaps)
                    Row(
                        Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RideGlyph(RideIcon.History, tint = colors.primary)
                        Text("Past rides", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            pastRides(rides, currentId = null, onCurrent = {}, onShowTaps, onShowRide)
        }
    }
}

/** The unsaved display state of the last ride is kept until the next recording begins. */
@Composable
private fun LastRecording(onPlot: (Plot) -> Unit, onTaps: () -> Unit) {
    val series by LiveSeries.samples.collectAsStateWithLifecycle()
    val fixes by LiveTrack.points.collectAsStateWithLifecycle()
    val legs by LiveTrack.underground.collectAsStateWithLifecycle()
    val marks by RecorderService.marks.collectAsStateWithLifecycle()
    val problems by Health.problems.collectAsStateWithLifecycle()
    var details by rememberSaveable { mutableStateOf(false) }
    if (series.isEmpty() && fixes.isEmpty() && legs.isEmpty() && marks.isEmpty() && problems.isEmpty()) return
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large) {
        Column(Modifier.padding(14.dp)) {
            Text("Last recording", style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (plot in Plot.entries) {
                    HapticOutlinedButton(onClick = { onPlot(plot) }) { Text(plot.label) }
                }
                HapticOutlinedButton(onClick = onTaps) { Text("Taps") }
                if (problems.isNotEmpty()) {
                    HapticButton(onClick = { details = true }) {
                        Text(if (problems.size == 1) "1 problem" else "${problems.size} problems")
                    }
                }
            }
        }
    }
    if (details) RideSheet("Details", { details = false }) { HealthDetails(problems) }
}
