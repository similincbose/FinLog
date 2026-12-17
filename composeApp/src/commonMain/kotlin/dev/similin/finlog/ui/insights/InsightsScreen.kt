package dev.similin.finlog.ui.insights

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.similin.finlog.data.models.Money
import dev.similin.finlog.ui.components.EmptyState
import dev.similin.finlog.ui.components.HeroSummaryCard
import dev.similin.finlog.ui.components.OneLineText
import dev.similin.finlog.ui.components.ScreenTitle
import dev.similin.finlog.ui.components.StatTile
import dev.similin.finlog.ui.components.readableWidth
import dev.similin.finlog.ui.components.tabBarClearance
import dev.similin.finlog.ui.theme.Shapes
import dev.similin.finlog.ui.theme.Spacing
import dev.similin.finlog.utils.date.asMonthYear
import dev.similin.finlog.utils.date.asShortMonth
import dev.similin.finlog.utils.money.MoneyFormatter
import dev.similin.finlog.utils.parseHexColor
import kotlin.math.abs
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus

@Composable
fun InsightsScreen(
    viewModel: InsightsViewModel,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState
    val screenModifier = modifier.fillMaxSize().statusBarsPadding()

    if (state.isLoading) {
        Box(modifier = screenModifier, contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    LazyColumn(
        modifier = screenModifier.readableWidth(),
        contentPadding = PaddingValues(start = Spacing.md, end = Spacing.md, top = Spacing.md, bottom = tabBarClearance()),
        verticalArrangement = Arrangement.spacedBy(Spacing.lg)
    ) {
        item {
            ScreenTitle("Insights")
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                HeroSummaryCard(
                    label = state.month.asMonthYear() + if (state.isCurrentMonth) " so far" else "",
                    amountText = MoneyFormatter.format(state.monthTotal)
                )
                state.previousLabel?.let { previous ->
                    describePercent(state.changePercent)?.let { change ->
                        Text(
                            text = "$change ${if (state.changePercent == 0) "as" else "than"} $previous",
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                }
            }
        }

        if (state.months.size > 1) {
            item {
                MonthBars(
                    months = state.months,
                    selected = state.month,
                    onSelect = viewModel::selectMonth
                )
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
            ) {
                StatTile(
                    label = "Avg / day",
                    value = MoneyFormatter.format(state.averageDailySpend),
                    modifier = Modifier.weight(1f)
                )
                StatTile(
                    label = "Transactions",
                    value = state.transactionCount.toString(),
                    modifier = Modifier.weight(1f)
                )
                StatTile(
                    label = "Largest",
                    value = state.largestTransaction?.let { MoneyFormatter.format(it.spent) } ?: "—",
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.xxs)) {
                Text(text = "By category", style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
                state.previousLabel?.takeIf { state.categoryBreakdown.isNotEmpty() }?.let { previous ->
                    Text(
                        text = "Compared with ${if (previous.startsWith("you")) "what $previous" else previous}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        if (state.categoryBreakdown.isEmpty()) {
            item {
                EmptyState(
                    title = "Nothing to show yet",
                    message = if (state.isCurrentMonth) "Category totals will appear here once you log some spending this month." else "No spending was logged in ${state.month.asMonthYear()}."
                )
            }
        } else {
            items(state.categoryBreakdown, key = { it.category.id }, contentType = { "category" }) { entry ->
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.xxs)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(text = entry.category.name, style = MaterialTheme.typography.bodyMedium)
                        Text(text = MoneyFormatter.format(entry.total), style = MaterialTheme.typography.bodyMedium)
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(Shapes.extraSmall)
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(entry.shareOfTotal.coerceIn(0f, 1f))
                                .height(6.dp)
                                .clip(Shapes.extraSmall)
                                .background(parseHexColor(entry.category.colorHex))
                        )
                    }
                    describePercent(entry.changePercent)?.let { change ->
                        Text(
                            text = change,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

/** "40% more", or null when there is nothing to compare with. */
private fun describePercent(percent: Int?): String? = when {
    percent == null -> null
    percent == 0 -> "About the same"
    else -> "${abs(percent)}% ${if (percent < 0) "less" else "more"}"
}

private const val MONTHS_SHOWN = 6

/**
 * Six months at a time, always filling the width, so the chart looks the same
 * after two months of use or five years. Arrows step through older ones, and
 * tapping a bar shows that month.
 */
@Composable
private fun MonthBars(
    months: List<InsightsViewModel.MonthTotal>,
    selected: LocalDate,
    onSelect: (LocalDate) -> Unit
) {
    val pages = (months.size + MONTHS_SHOWN - 1) / MONTHS_SHOWN
    // Counted back from the latest months. Opens on the one holding the month shown
    var page by rememberSaveable {
        mutableIntStateOf((months.lastIndex - months.indexOfFirst { it.month == selected }.coerceAtLeast(0)) / MONTHS_SHOWN)
    }
    val current = page.coerceIn(0, pages - 1)
    val byMonth = months.associateBy { it.month }
    val end = months.last().month.minus(current * MONTHS_SHOWN, DateTimeUnit.MONTH)
    val shown = (MONTHS_SHOWN - 1 downTo 0).map { end.minus(it, DateTimeUnit.MONTH) }
    val highest = shown.maxOf { byMonth[it]?.total?.minorUnits ?: 0L }.coerceAtLeast(1L)

    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = "Month by month", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = if (shown.first().year == end.year) "${shown.first().asShortMonth()} – ${end.asMonthYear()}"
                    else "${shown.first().asMonthYear()} – ${end.asMonthYear()}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (pages > 1) {
                IconButton(onClick = { page = current + 1 }, enabled = current < pages - 1) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Earlier months")
                }
                IconButton(onClick = { page = current - 1 }, enabled = current > 0) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Later months")
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.xxs)
        ) {
            shown.forEach { month ->
                MonthBar(
                    month = month,
                    total = byMonth[month]?.total,
                    highest = highest,
                    isSelected = month == selected,
                    onClick = { onSelect(month) },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

/** A null [total] is a month before the first expense: named to keep the axis even, but with nothing to open. */
@Composable
private fun MonthBar(
    month: LocalDate,
    total: Money?,
    highest: Long,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(Shapes.small)
            .selectable(selected = isSelected, enabled = total != null, role = Role.Tab, onClick = onClick)
            .padding(vertical = Spacing.xxs),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.xxs)
    ) {
        Column(
            modifier = Modifier.height(136.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Spacing.xxs, Alignment.Bottom)
        ) {
            if (total != null) {
                OneLineText(
                    text = MoneyFormatter.formatWhole(total).substringBefore('.'),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isSelected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    minSize = 7.sp
                )
            }
            Box(
                modifier = Modifier
                    .width(32.dp)
                    // A sliver even for nothing, so the month still reads as a bar
                    .height((100 * (total?.minorUnits ?: 0L).toFloat() / highest).coerceIn(2f, 100f).dp)
                    .clip(Shapes.extraSmall)
                    .background(
                        when {
                            isSelected -> MaterialTheme.colorScheme.primaryContainer
                            total == null -> MaterialTheme.colorScheme.surfaceVariant
                            else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                        }
                    )
            )
        }
        Text(
            text = month.asShortMonth(),
            style = if (isSelected) MaterialTheme.typography.labelLarge else MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.let { if (isSelected) it.onSurface else it.onSurfaceVariant.copy(alpha = if (total == null) 0.6f else 1f) },
            maxLines = 1
        )
    }
}
