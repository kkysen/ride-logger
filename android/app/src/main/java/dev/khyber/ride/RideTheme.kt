package dev.khyber.ride

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

// The blue on the launcher and the map is also the speed trace.
// Teal is acceleration, and red is reserved for recording and errors.
private val Day = lightColorScheme(
    primary = Color(0xFF175BC5),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDFEBFF),
    onPrimaryContainer = Color(0xFF103F87),
    secondary = Color(0xFF455E81),
    secondaryContainer = Color(0xFFE6EDFA),
    onSecondaryContainer = Color(0xFF1F365B),
    tertiary = Color(0xFF00786F),
    tertiaryContainer = Color(0xFFC8F4EC),
    onTertiaryContainer = Color(0xFF005049),
    error = Color(0xFFB9212D),
    errorContainer = Color(0xFFFFE4E5),
    onErrorContainer = Color(0xFF861622),
    background = Color(0xFFF2F5FA),
    onBackground = Color(0xFF11233F),
    surface = Color.White,
    onSurface = Color(0xFF11233F),
    surfaceVariant = Color(0xFFEBF0F7),
    onSurfaceVariant = Color(0xFF51627B),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF5F8FC),
    surfaceContainer = Color(0xFFEDF2F8),
    surfaceContainerHigh = Color(0xFFE6EDF6),
    surfaceContainerHighest = Color(0xFFDCE6F2),
    outline = Color(0xFF7586A0),
    outlineVariant = Color(0xFFD6DFEB),
    surfaceTint = Color(0xFF175BC5),
)

private val Night = darkColorScheme(
    primary = Color(0xFF94BFFF),
    onPrimary = Color(0xFF062D63),
    primaryContainer = Color(0xFF193E73),
    onPrimaryContainer = Color(0xFFDDEBFF),
    secondary = Color(0xFFB9CBE7),
    secondaryContainer = Color(0xFF263B58),
    onSecondaryContainer = Color(0xFFDFEBFF),
    tertiary = Color(0xFF59DCCD),
    tertiaryContainer = Color(0xFF0D4946),
    onTertiaryContainer = Color(0xFFB2F4EC),
    error = Color(0xFFFF9599),
    errorContainer = Color(0xFF50232D),
    onErrorContainer = Color(0xFFFFDADB),
    background = Color(0xFF08111F),
    onBackground = Color(0xFFEAF1FF),
    surface = Color(0xFF111F32),
    onSurface = Color(0xFFEAF1FF),
    surfaceVariant = Color(0xFF21324A),
    onSurfaceVariant = Color(0xFFAEBED5),
    surfaceContainerLowest = Color(0xFF0E192A),
    surfaceContainerLow = Color(0xFF142237),
    surfaceContainer = Color(0xFF1A2A40),
    surfaceContainerHigh = Color(0xFF21334C),
    surfaceContainerHighest = Color(0xFF293E5B),
    outline = Color(0xFF8296B2),
    outlineVariant = Color(0xFF30445F),
    surfaceTint = Color(0xFF94BFFF),
)

@Composable
internal fun RideTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (dark) Night else Day,
        shapes = Shapes(
            small = RoundedCornerShape(10.dp),
            medium = RoundedCornerShape(14.dp),
            large = RoundedCornerShape(20.dp),
            extraLarge = RoundedCornerShape(26.dp),
        ),
        content = content,
    )
}

@Composable
internal fun hapticClick(action: () -> Unit): () -> Unit {
    val view = LocalView.current
    return {
        view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
        action()
    }
}

@Composable
internal fun Modifier.rideClick(label: String? = null, onClick: () -> Unit): Modifier =
    clickable(role = Role.Button, onClickLabel = label, onClick = hapticClick(onClick))

// A common 24-unit grid keeps the stroke and the spacing consistent on the controls and the plot overlays.
internal enum class RideIcon(val path: String) {
    Back("M20 12H4 M11 5L4 12 11 19"),
    Close("M5 5L19 19 M19 5L5 19"),
    Check("M4 12L9 17 20 6"),
    ChevronDown("M6 9L12 15 18 9"),
    Next("M9 6L15 12 9 18"),
    Expand("M4 10V4H10 M14 4H20V10 M20 14V20H14 M10 20H4V14"),
    Fit("M8 3H4V7 M16 3H20V7 M20 17V21H16 M4 17V21H8 M4 14L9 9 14 14 20 10"),
    Locate("M12 2V5 M12 19V22 M2 12H5 M19 12H22 M12 5A7 7 0 1 0 12 19A7 7 0 1 0 12 5 M12 10A2 2 0 1 0 12 14A2 2 0 1 0 12 10"),
    Layers("M12 3L22 8 12 13 2 8Z M2 12L12 17 22 12 M2 16L12 21 22 16"),
    Map("M3 5L9 3 15 5 21 3V19L15 21 9 19 3 21Z M9 3V19 M15 5V21"),
    Graph("M3 4V20H21 M6 15L10 9 14 12 20 5"),
    Pin("M12 22C10 20 4.5 14 4.5 9.5A7.5 7.5 0 1 1 19.5 9.5C19.5 14 14 20 12 22Z M12 7A2.5 2.5 0 1 0 12 12A2.5 2.5 0 1 0 12 7"),
    Clock("M12 3A9 9 0 1 0 12 21A9 9 0 1 0 12 3 M12 7V12L15.5 14"),
    History("M3 5V10H8 M3.5 10A8.8 8.8 0 1 1 4 16 M12 7V12L16 14"),
    Speed("M4 19A10 10 0 1 1 20 19Z M12 15L17 9 M6 12H6.5 M10 8L10.3 8.5"),
    Acceleration("M3 14H7L10 5 14 20 17 10 19 14H22"),
    Info("M12 3A9 9 0 1 0 12 21A9 9 0 1 0 12 3 M12 11V16 M12 7.5V7.7"),
    Alert("M12 3L22 20H2Z M12 9V13 M12 16.5V16.6"),
    Plus("M5 12H19 M12 5V19"),
    Minus("M5 12H19"),
    Taps("M4 5H5 M9 5H20 M4 12H5 M9 12H20 M4 19H5 M9 19H17"),
    Camera("M3 7H15V17H3Z M15 11L21 8V16L15 13"),
    Settings("M3 6H7 M11 6H21 M3 18H7 M11 18H21 M3 12H13 M17 12H21 M7 6A2 2 0 1 0 11 6A2 2 0 1 0 7 6 " +
        "M13 12A2 2 0 1 0 17 12A2 2 0 1 0 13 12 M7 18A2 2 0 1 0 11 18A2 2 0 1 0 7 18"),
    Microphone("M9 5A3 3 0 0 1 15 5V12A3 3 0 0 1 9 12Z M5 10V12A7 7 0 0 0 19 12V10 M12 19V22"),
    MicrophoneOff("M9 5A3 3 0 0 1 15 5V12A3 3 0 0 1 9 12Z M5 10V12A7 7 0 0 0 19 12V10 M12 19V22 M3 3L21 21"),
    Halt("M12 2.5A9.5 9.5 0 1 0 12 21.5A9.5 9.5 0 1 0 12 2.5 M9 9H15V15H9Z"),
    Depart("M12 2.5A9.5 9.5 0 1 0 12 21.5A9.5 9.5 0 1 0 12 2.5 M10 8L16 12 10 16Z"),
    OpenDoors("M8 4H3V20H8 M16 4H21V20H16 M11 12H6 M8.5 9.5L6 12 8.5 14.5 M13 12H18 M15.5 9.5L18 12 15.5 14.5"),
    ShutDoors("M10 4H3V20H10 M14 4H21V20H14 M6 12H10 M8 9.5L10.5 12 8 14.5 M18 12H14 M16 9.5L13.5 12 16 14.5"),
    Board("M14 4H20V20H14 M3 12H15 M10 7L15 12 10 17"),
    Alight("M10 4H4V20H10 M9 12H21 M16 7L21 12 16 17"),
}

@Composable
internal fun RideGlyph(icon: RideIcon, modifier: Modifier = Modifier, tint: Color = LocalContentColor.current) {
    val path = remember(icon) { PathParser().parsePathString(icon.path).toPath() }
    Canvas(modifier.size(22.dp)) {
        scale(size.minDimension / 24f, pivot = Offset.Zero) {
            drawPath(path, tint, style = Stroke(1.85f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

@Composable
internal fun RideIconButton(
    icon: RideIcon,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    enabled: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    IconButton(
        onClick = hapticClick(onClick),
        modifier = modifier.size(48.dp).semantics { contentDescription = label },
        enabled = enabled,
        shape = CircleShape,
        colors = IconButtonDefaults.iconButtonColors(
            containerColor = if (selected) colors.primaryContainer else Color.Transparent,
            contentColor = if (selected) colors.onPrimaryContainer else colors.onSurface,
        ),
    ) { RideGlyph(icon) }
}

@Composable
internal fun RideHeader(title: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RideIconButton(RideIcon.Back, "Back", onBack)
        Text(
            title,
            Modifier.weight(1f).padding(horizontal = 6.dp),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        actions()
    }
}
