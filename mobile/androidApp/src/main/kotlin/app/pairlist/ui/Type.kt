package app.pairlist.ui

import androidx.compose.material3.Typography
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight

@OptIn(ExperimentalTextApi::class)
internal fun variable(font: Int) = FontFamily((100..900 step 100).map {
	Font(font, weight = FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it)))
})

internal fun pairType(font: FontFamily) = with(Typography()) {
	copy(
		displayLarge = displayLarge.copy(fontFamily = font),
		displayMedium = displayMedium.copy(fontFamily = font),
		displaySmall = displaySmall.copy(fontFamily = font),
		headlineLarge = headlineLarge.copy(fontFamily = font, fontWeight = FontWeight.Bold),
		headlineMedium = headlineMedium.copy(fontFamily = font, fontWeight = FontWeight.Bold),
		headlineSmall = headlineSmall.copy(fontFamily = font, fontWeight = FontWeight.Bold),
		titleLarge = titleLarge.copy(fontFamily = font, fontWeight = FontWeight.Bold),
		titleMedium = titleMedium.copy(fontFamily = font, fontWeight = FontWeight.Bold),
		titleSmall = titleSmall.copy(fontFamily = font, fontWeight = FontWeight.Bold),
		bodyLarge = bodyLarge.copy(fontFamily = font, fontSize = Tokens.textBody),
		bodyMedium = bodyMedium.copy(fontFamily = font),
		bodySmall = bodySmall.copy(fontFamily = font),
		labelLarge = labelLarge.copy(fontFamily = font),
		labelMedium = labelMedium.copy(fontFamily = font),
		labelSmall = labelSmall.copy(fontFamily = font),
	)
}
