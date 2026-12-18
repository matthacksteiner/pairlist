package app.pairlist.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import app.pairlist.R

// Every card is drawn in the colors and font of its own theme.
@Composable
internal fun ThemePicker(selected: String, change: (String) -> Unit) {
	val current = theme(selected)
	Text(stringResource(R.string.theme), style = MaterialTheme.typography.titleSmall)
	// As many columns of at least 96 dp as fit, sharing the whole width, so the grid ends where the settings end.
	BoxWithConstraints(Modifier.fillMaxWidth()) {
		val columns = ((maxWidth + Tokens.s8) / (Tokens.s48 * 2 + Tokens.s8)).toInt().coerceIn(1, themes.size)
		// Whole pixels, so rounding cannot push the last card of a row onto the next one.
		val width = with(LocalDensity.current) { ((maxWidth - Tokens.s8 * (columns - 1)) / columns).toPx().toInt().toDp() }
		FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(Tokens.s8), verticalArrangement = Arrangement.spacedBy(Tokens.s8)) {
			for (theme in themes) CompositionLocalProvider(LocalTheme provides theme) {
				val shape = RoundedCornerShape(Tokens.s14)
				Column(Modifier.width(width).clip(shape).background(Tokens.bg)
					.border(if (theme == current) Tokens.s2 else Tokens.s1, if (theme == current) Tokens.ink else Tokens.field, shape)
					.selectable(theme == current, role = Role.RadioButton) { change(theme.id) }
					.padding(horizontal = Tokens.s12, vertical = Tokens.s10), verticalArrangement = Arrangement.spacedBy(Tokens.s4)) {
					Row(Modifier.fillMaxWidth().clearAndSetSemantics {}, verticalAlignment = Alignment.CenterVertically) {
						Text("Aa", Modifier.weight(1f), color = Tokens.ink, fontFamily = theme.font, fontWeight = FontWeight.Bold,
							style = MaterialTheme.typography.titleLarge)
						Row(horizontalArrangement = Arrangement.spacedBy(-Tokens.s4)) {
							for (color in listOf(Tokens.accent, Tokens.partner)) Box(Modifier.size(Tokens.s16).background(color, CircleShape))
						}
					}
					Text(theme.name, color = Tokens.ink, fontFamily = theme.font, maxLines = 1, style = MaterialTheme.typography.labelLarge)
				}
			}
		}
	}
}
