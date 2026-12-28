package dev.khyber.ride

import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** A `Button` that also buzzes when tapped, so a tap can be felt without looking at the screen. */
@Composable
fun HapticButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    Button(
        onClick = hapticClick(onClick),
        shape = MaterialTheme.shapes.medium,
        modifier = modifier,
        enabled = enabled,
        content = content,
    )
}

/** An `OutlinedButton` that buzzes like [HapticButton], for secondary actions. */
@Composable
fun HapticOutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    OutlinedButton(
        onClick = hapticClick(onClick),
        shape = MaterialTheme.shapes.medium,
        modifier = modifier,
        enabled = enabled,
        content = content,
    )
}
