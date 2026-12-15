package app.pairlist.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import app.pairlist.R

// The brand mark in the colors of the theme. The launcher icon stays navy and yellow.
@Composable
internal fun Logo(size: Dp) {
	val theme = LocalTheme.current
	Box(Modifier.size(size).background(theme.brand, RoundedCornerShape(size / 4))) {
		Icon(painterResource(R.drawable.ic_logo), null, Modifier.size(size), tint = theme.onBrand)
	}
}
