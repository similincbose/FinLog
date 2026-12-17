package dev.similin.finlog.ui.components

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.similin.finlog.ui.theme.Spacing

/** Fills a phone. On tablets and unfolded screens, a centred column keeps labels near their amounts. */
fun Modifier.readableWidth(): Modifier = fillMaxWidth().wrapContentWidth().widthIn(max = 640.dp).fillMaxWidth()

/** A scrolling form under a top bar. Shrinks above the keyboard, so the field being typed in stays in view. */
@Composable
fun Modifier.formContent(barPadding: PaddingValues): Modifier = fillMaxSize()
    .padding(barPadding)
    .consumeWindowInsets(barPadding)
    .imePadding()
    .verticalScroll(rememberScrollState())
    .readableWidth()
    .padding(Spacing.md)

/** What a tab's list needs below its last row to clear the floating tab bar, which sits above the system's own bar. */
@Composable
fun tabBarClearance(): Dp =
    Spacing.bottomBarClearance + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

/** The name at the top of a tab. */
@Composable
fun ScreenTitle(text: String, modifier: Modifier = Modifier) {
    Text(text = text, style = MaterialTheme.typography.headlineSmall, modifier = modifier.semantics { heading() })
}
