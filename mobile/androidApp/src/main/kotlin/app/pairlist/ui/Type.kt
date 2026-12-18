package app.pairlist.ui

import androidx.compose.material3.Typography
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

@OptIn(ExperimentalTextApi::class)
// 450 is the weight of task titles, between regular and medium.
internal fun variable(font: Int) = FontFamily(((100..900 step 100) + 450).map {
	Font(font, weight = FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it)))
})

internal fun pairType(font: FontFamily) = with(Typography()) {
	copy(
		displayLarge = displayLarge.copy(fontFamily = font),
		displayMedium = displayMedium.copy(fontFamily = font),
		displaySmall = displaySmall.copy(fontFamily = font),
		// The same steps as the web: 12, 14, 16 and 18 for text, 26 and 36 for titles,
		// each with a line height on the 2 sp grid.
		headlineLarge = headlineLarge.copy(fontFamily = font, fontWeight = FontWeight.Bold, fontSize = 36.sp, lineHeight = 44.sp),
		headlineMedium = headlineMedium.copy(fontFamily = font, fontWeight = FontWeight.Bold, fontSize = 36.sp, lineHeight = 44.sp),
		headlineSmall = headlineSmall.copy(fontFamily = font, fontWeight = FontWeight.Bold, fontSize = 26.sp, lineHeight = 30.sp),
		// Dialog titles and the open task: one step above the 16 sp list, not a poster.
		titleLarge = titleLarge.copy(fontFamily = font, fontWeight = FontWeight.SemiBold, fontSize = 18.sp, lineHeight = 24.sp),
		titleMedium = titleMedium.copy(fontFamily = font, fontWeight = FontWeight.Bold, fontSize = 16.sp, lineHeight = 24.sp),
		titleSmall = titleSmall.copy(fontFamily = font, fontWeight = FontWeight.Bold, fontSize = 14.sp, lineHeight = 20.sp),
		bodyLarge = bodyLarge.copy(fontFamily = font, fontWeight = FontWeight(450), fontSize = Tokens.textBody, lineHeight = 24.sp, letterSpacing = 0.sp),
		bodyMedium = bodyMedium.copy(fontFamily = font, fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.sp),
		bodySmall = bodySmall.copy(fontFamily = font, fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.sp),
		labelLarge = labelLarge.copy(fontFamily = font, fontSize = 14.sp, lineHeight = 20.sp),
		labelMedium = labelMedium.copy(fontFamily = font, fontSize = 12.sp, lineHeight = 16.sp),
		labelSmall = labelSmall.copy(fontFamily = font, fontSize = 11.sp, lineHeight = 16.sp),
	)
}
