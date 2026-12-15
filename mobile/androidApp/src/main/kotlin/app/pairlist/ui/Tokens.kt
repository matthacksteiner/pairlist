package app.pairlist.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Palette, spacing and transition curve from public/style.css.
internal val LocalDark = staticCompositionLocalOf { false }

object Tokens {
	val bg @Composable get() = if (LocalDark.current) Color(0xff121726) else Color.White
	val surface @Composable get() = if (LocalDark.current) Color(0xff1c2235) else Color(0xfff4f5f7)
	val ink @Composable get() = if (LocalDark.current) Color(0xfff4f5f8) else Color(0xff121726)
	val muted @Composable get() = if (LocalDark.current) Color(0xff8c93a8) else Color(0xff676c7a)
	val line @Composable get() = if (LocalDark.current) Color(0xff232a3d) else Color(0xffeeeef0)
	val danger @Composable get() = if (LocalDark.current) Color(0xffff7a7a) else Color(0xffcf3338)
	val check @Composable get() = if (LocalDark.current) Color(0xff4b5470) else muted
	val field @Composable get() = if (LocalDark.current) Color(0xff39415a) else Color(0xffcfd2d9)
	val accent = Color(0xfffff46b)
	val onAccent = Color(0xff121726)
	val partner = Color(0xff5f8cf2)
	// The brand mark: navy with a yellow glyph in light, yellow with a navy glyph in dark.
	val brand @Composable get() = if (LocalDark.current) accent else onAccent
	val onBrand @Composable get() = if (LocalDark.current) onAccent else accent
	val p2 = Color(0xfff5a524)
	val ease = CubicBezierEasing(.2f, .8f, .2f, 1f)
	const val fast = 150
	// Rows making room while a task is dragged.
	const val shift = 200
	const val normal = 300
	const val slow = 450
	// Longest an own change keeps lists animating if its refresh never lands.
	const val ownTimeout = slow * 20L
	val gapNone = 0.dp
	val textBody = 15.sp
	val maxFormWidth = 440.dp
	val progressHeight = 5.6.dp
	val rowRadius = 19.2.dp
	val navItemHeight = 44.dp
	// Six choices and half of the next one, so it shows that the list scrolls.
	val suggestions = 298.dp
	val s1 = 1.dp
	val s2 = 2.dp
	val s3 = 3.dp
	val s4 = 4.dp
	val s5 = 5.dp
	val s6 = 6.dp
	val s7 = 7.dp
	val s8 = 8.dp
	val s9 = 9.dp
	val s10 = 10.dp
	val s11 = 11.dp
	val s12 = 12.dp
	val s13 = 13.dp
	val s14 = 14.dp
	val s15 = 15.dp
	val s16 = 16.dp
	val s17 = 17.dp
	val s18 = 18.dp
	val s19 = 19.dp
	val s20 = 20.dp
	val s21 = 21.dp
	val s22 = 22.dp
	val s23 = 23.dp
	val s24 = 24.dp
	val s25 = 25.dp
	val s26 = 26.dp
	val s27 = 27.dp
	val s28 = 28.dp
	val s29 = 29.dp
	val s30 = 30.dp
	val s31 = 31.dp
	val s32 = 32.dp
	val s33 = 33.dp
	val s34 = 34.dp
	val s35 = 35.dp
	val s36 = 36.dp
	val s37 = 37.dp
	val s38 = 38.dp
	val s39 = 39.dp
	val s40 = 40.dp
	val s41 = 41.dp
	val s42 = 42.dp
	val s43 = 43.dp
	val s44 = 44.dp
	val s45 = 45.dp
	val s46 = 46.dp
	val s47 = 47.dp
	val s48 = 48.dp
	val s49 = 49.dp
	val s50 = 50.dp
	val s51 = 51.dp
	val s52 = 52.dp
	val s53 = 53.dp
	val s54 = 54.dp
	val s55 = 55.dp
	val s56 = 56.dp
	val s57 = 57.dp
	val s58 = 58.dp
	val s59 = 59.dp
	val s60 = 60.dp
	val s61 = 61.dp
	val s62 = 62.dp
	val s63 = 63.dp
	val s64 = 64.dp
}
