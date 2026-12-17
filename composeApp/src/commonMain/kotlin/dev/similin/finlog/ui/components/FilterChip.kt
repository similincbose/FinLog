package dev.similin.finlog.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.similin.finlog.ui.theme.Shapes
import dev.similin.finlog.ui.theme.Spacing

/**
 * A single-tap pill. [role] tells a screen reader what it does: one of a set
 * (RadioButton), on or off by itself (Checkbox), or an action (Button).
 *
 * Takes 48dp of height for the finger though it looks shorter, so rows of them
 * need no gap of their own above or below.
 */
@Composable
fun FilterChip(
    label: String,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    role: Role = Role.RadioButton
) {
    val colors = MaterialTheme.colorScheme
    val tap = when (role) {
        Role.Button -> Modifier.clickable(role = role, onClick = onClick)
        Role.Checkbox -> Modifier.toggleable(value = isSelected, role = role, onValueChange = { onClick() })
        else -> Modifier.selectable(selected = isSelected, role = role, onClick = onClick)
    }

    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(Shapes.extraLarge)
            .background(if (isSelected) colors.primaryContainer else colors.surfaceVariant)
            .then(tap)
            .heightIn(min = 36.dp)
            .padding(horizontal = Spacing.sm, vertical = Spacing.xxs),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = if (isSelected) colors.onPrimaryContainer else colors.onSurfaceVariant
        )
    }
}
