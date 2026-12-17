package dev.similin.finlog.ui.theme

import androidx.compose.runtime.Composable

/** Keeps the clock and battery readable when the theme chosen in the app isn't the phone's. */
@Composable
expect fun SystemBarIcons(isDark: Boolean)
