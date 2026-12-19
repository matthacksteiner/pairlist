package app.pairlist.ui

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember

@Composable
fun PairTheme(appearance: String, id: String, content: @Composable () -> Unit) {
	val dark = when (appearance) {
		"light" -> false
		"dark" -> true
		else -> isSystemInDarkTheme()
	}
	// Bar icon contrast follows the in-app appearance, not only the system one.
	val view = LocalView.current
	if (!view.isInEditMode) SideEffect {
		val window = (view.context as? Activity)?.window ?: return@SideEffect
		WindowCompat.getInsetsController(window, view).apply {
			isAppearanceLightStatusBars = !dark
			isAppearanceLightNavigationBars = !dark
		}
	}
	PairTheme(dark, theme(id), content)
}

// One theme as it is, for screens with their own colors such as the first start.
@Composable
internal fun PairTheme(dark: Boolean, theme: Theme, content: @Composable () -> Unit) {
	CompositionLocalProvider(LocalDark provides dark, LocalTheme provides theme) {
		val base = if (dark) darkColorScheme() else lightColorScheme()
		val colors = with(Tokens) {
			base.copy(
				background = bg, onBackground = ink, surface = bg, onSurface = ink,
				surfaceContainerLowest = bg, surfaceContainerLow = surface, surfaceContainer = surface,
				surfaceContainerHigh = surface, surfaceContainerHighest = surface, surfaceVariant = surface,
				onSurfaceVariant = muted, primary = ink, onPrimary = bg, primaryContainer = accent,
				onPrimaryContainer = onAccent, secondary = ink, onSecondary = bg,
				secondaryContainer = accent, onSecondaryContainer = onAccent, surfaceTint = bg,
				// Snackbars
				inverseSurface = ink, inverseOnSurface = bg, inversePrimary = bg,
				error = danger, outline = field, outlineVariant = line,
			)
		}
		// Fields, menus and pickers have the corners of the browser: small on controls, a little more on surfaces.
		MaterialTheme(colorScheme = colors, shapes = Shapes(extraSmall = RoundedCornerShape(Tokens.controlRadius), small = RoundedCornerShape(Tokens.controlRadius),
			medium = RoundedCornerShape(Tokens.surfaceRadius), large = RoundedCornerShape(Tokens.sheetRadius), extraLarge = RoundedCornerShape(Tokens.sheetRadius)),
			typography = remember(theme) { pairType(theme.font) }, content = content)
	}
}
