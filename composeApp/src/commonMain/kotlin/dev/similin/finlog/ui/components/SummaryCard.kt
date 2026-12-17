package dev.similin.finlog.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import dev.similin.finlog.ui.theme.MoneyDisplayStyle
import dev.similin.finlog.ui.theme.Shapes
import dev.similin.finlog.ui.theme.Spacing

/**
 * The large "Spent this month" figure, set as a yellow sign band: the one
 * place the signal colour carries the whole surface, and the amount is the
 * monumental number you read first.
 */
@Composable
fun HeroSummaryCard(
    label: String,
    amountText: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(Shapes.large)
            .background(MaterialTheme.colorScheme.primaryContainer)
            .padding(Spacing.lg)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onPrimaryContainer
        )
        OneLineText(
            text = amountText,
            style = MoneyDisplayStyle,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            minSize = 24.sp
        )
    }
}

/** A smaller stat tile - "Today", "Transactions", "Top category" etc. */
@Composable
fun StatTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(Shapes.medium)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = Spacing.sm, vertical = Spacing.md)
    ) {
        OneLineText(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            minSize = 8.sp
        )
        OneLineText(
            text = value,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
            minSize = 8.sp
        )
    }
}

/**
 * Shrinks to fit instead of wrapping: an amount broken over two lines reads as
 * two numbers. It takes up a full line either way, so tiles in a row stay level.
 */
@Composable
internal fun OneLineText(text: String, style: TextStyle, color: Color, minSize: TextUnit) {
    // Room for the tails of commas, which reach below the line and would be cut off
    val lineHeight = with(LocalDensity.current) { style.lineHeight.toDp() } * 1.25f
    Box(modifier = Modifier.height(lineHeight), contentAlignment = Alignment.CenterStart) {
        BasicText(
            text = text,
            style = style.copy(color = color),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            autoSize = TextAutoSize.StepBased(minFontSize = minSize, maxFontSize = style.fontSize, stepSize = 0.5.sp)
        )
    }
}
