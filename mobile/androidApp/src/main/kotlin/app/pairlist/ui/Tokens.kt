package app.pairlist.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Spacing and transition curve from public/style.css. Lengths sit on a 2 dp grid,
// the same as the 0.125rem steps of the web; s1 is only for hairlines. The colors come from the chosen theme, see Themes.kt.
internal val LocalDark = staticCompositionLocalOf { false }
internal val LocalTheme = staticCompositionLocalOf { themes.first() }

object Tokens {
	private val palette @Composable get() = if (LocalDark.current) LocalTheme.current.dark else LocalTheme.current.light
	val bg @Composable get() = palette.bg
	val surface @Composable get() = palette.surface
	val ink @Composable get() = palette.ink
	val muted @Composable get() = palette.muted
	val line @Composable get() = palette.line
	val danger @Composable get() = palette.danger
	val check @Composable get() = palette.check
	val field @Composable get() = palette.field
	val accent @Composable get() = palette.accent
	val onAccent @Composable get() = palette.onAccent
	val partner @Composable get() = palette.partner
	val onPartner @Composable get() = palette.onPartner
	val p3 @Composable get() = palette.p3
	// The send button: dark with a bright glyph in light, the accent color in dark.
	val brand @Composable get() = if (LocalDark.current) accent else LocalTheme.current.brand
	val onBrand @Composable get() = if (LocalDark.current) onAccent else LocalTheme.current.onBrand
	// Priority 2 and favorites, the same colors as in public/style.css.
	val p2Light = Color(0xffb86500)
	val p2Dark = Color(0xfff5a524)
	val p2 @Composable get() = if (LocalDark.current) p2Dark else p2Light
	// Darker where it is text, so "p2" stays readable on a light page.
	val p2Text @Composable get() = if (LocalDark.current) p2Dark else Color(0xff915200)
	// Completed, in the report.
	val finished @Composable get() = if (LocalDark.current) Color(0xff4fb96a) else Color(0xff23803a)
	// How close a due date is, the same colors as in public/style.css.
	val today @Composable get() = if (LocalDark.current) Color(0xff4fb96a) else Color(0xff1e6f32)
	val tomorrow @Composable get() = if (LocalDark.current) p2 else Color(0xff915200)
	val week @Composable get() = if (LocalDark.current) Color(0xffa98bff) else Color(0xff7146c7)
	val ease = CubicBezierEasing(.2f, .8f, .2f, 1f)
	const val fast = 150
	// Rows making room while a task is dragged, and its copy lifting and landing.
	const val shift = 200
	const val normal = 300
	const val slow = 450
	// The quick-add sheet settling after a drag, a little springy.
	const val sheetStiffness = 320f
	const val sheetDamping = .78f
	// Completing a task: the circle swells and fills, a ring goes out from it, and then the row leaves. The same as on the web.
	const val tick = 400
	// A screen growing out of the button that opened it, and shrinking back into it.
	val emphasized = CubicBezierEasing(.2f, 0f, 0f, 1f)
	val accelerate = CubicBezierEasing(.3f, 0f, .8f, .15f)
	const val grow = 450
	const val shrink = 240
	// Longest an own change keeps lists animating if its refresh never lands.
	const val ownTimeout = slow * 20L
	// How long a save may be on its way before the list says it is pending.
	const val syncLate = 1000L
	val gapNone = 0.dp
	val textBody = 16.sp
	val maxFormWidth = 440.dp
	val progressHeight = 6.dp
	val rowRadius = 20.dp
	val navItemHeight = 44.dp
	// How far a subtask moves in per level, the same as on the web.
	val indent = 26.dp
	// Dialogs, fields and chips take their measure from the task list: 16 sp text on 24 sp lines, 12 dp above and below a title.
	val dialogPadding = 20.dp
	// Corners: small on controls, a little more on surfaces. Rounded, not pills.
	val controlRadius = 10.dp
	val surfaceRadius = 14.dp
	val sheetRadius = 16.dp
	val dialogRadius = sheetRadius
	val fieldRadius = controlRadius
	val formWidth = 560.dp
	val fieldPadding = 12.dp
	val fieldHeight = 44.dp
	// Six choices and half of the next one, so it shows that the list scrolls.
	val suggestions = 298.dp
	// The same inside the large quick-add sheet, where the title stays in view: four and a half.
	val suggestionsInside = 210.dp
	val quickLabel = 128.dp
	// The first start: the drawn brand mark, the picture on each page of the introduction, and the room around the two ways to use the app.
	val stageMark = 96.dp
	val stageArt = 320.dp
	val stageChoices = 360.dp
	// The page dot of the introduction that is open stretches to this width.
	val stageDot = 24.dp
	val s1 = 1.dp
	// The ring of the check circle. It gets thicker with priority 2 and 1, the same as on the web.
	val ring = 1.5.dp
	val ringMedium = 3.dp
	val ringHigh = 5.dp
	val s2 = 2.dp
	val s4 = 4.dp
	val s6 = 6.dp
	val s8 = 8.dp
	val s10 = 10.dp
	val s12 = 12.dp
	val s14 = 14.dp
	val s16 = 16.dp
	val s18 = 18.dp
	val s20 = 20.dp
	val s22 = 22.dp
	val s24 = 24.dp
	val s26 = 26.dp
	val s28 = 28.dp
	val s30 = 30.dp
	val s32 = 32.dp
	val s34 = 34.dp
	val s36 = 36.dp
	val s38 = 38.dp
	val s40 = 40.dp
	val s42 = 42.dp
	val s44 = 44.dp
	val s46 = 46.dp
	val s48 = 48.dp
	val s50 = 50.dp
	val s52 = 52.dp
	val s54 = 54.dp
	val s56 = 56.dp
	val s58 = 58.dp
	val s60 = 60.dp
	val s62 = 62.dp
	val s64 = 64.dp
}
