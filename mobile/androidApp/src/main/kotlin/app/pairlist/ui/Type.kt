package app.pairlist.ui

import androidx.compose.material3.Typography
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import app.pairlist.R

@OptIn(ExperimentalTextApi::class)
private val outfit = FontFamily((100..900 step 100).map {
	Font(R.font.outfit, weight = FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it)))
})

internal val pairType = with(Typography()) {
	copy(
		displayLarge = displayLarge.copy(fontFamily = outfit),
		displayMedium = displayMedium.copy(fontFamily = outfit),
		displaySmall = displaySmall.copy(fontFamily = outfit),
		headlineLarge = headlineLarge.copy(fontFamily = outfit, fontWeight = FontWeight.Bold),
		headlineMedium = headlineMedium.copy(fontFamily = outfit, fontWeight = FontWeight.Bold),
		headlineSmall = headlineSmall.copy(fontFamily = outfit, fontWeight = FontWeight.Bold),
		titleLarge = titleLarge.copy(fontFamily = outfit, fontWeight = FontWeight.Bold),
		titleMedium = titleMedium.copy(fontFamily = outfit, fontWeight = FontWeight.Bold),
		titleSmall = titleSmall.copy(fontFamily = outfit, fontWeight = FontWeight.Bold),
		bodyLarge = bodyLarge.copy(fontFamily = outfit, fontSize = Tokens.textBody),
		bodyMedium = bodyMedium.copy(fontFamily = outfit),
		bodySmall = bodySmall.copy(fontFamily = outfit),
		labelLarge = labelLarge.copy(fontFamily = outfit),
		labelMedium = labelMedium.copy(fontFamily = outfit),
		labelSmall = labelSmall.copy(fontFamily = outfit),
	)
}
