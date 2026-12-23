package app.pairlist.ui

import android.app.Activity
import android.os.Build
import android.text.Spanned
import android.text.style.StyleSpan
import android.view.HapticFeedbackConstants
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.core.view.WindowCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// The first start, sign-in and the introduction stand on the brand yellow with navy ink, whatever theme is chosen.
private val yellow = Color(0xfffff46b)
private val navy = Color(0xff121726)
private val stagePalette = Palette(
	bg = yellow,
	surface = Color(0xfff5e95c),
	ink = navy,
	// 6.7:1 on the yellow, for notes and hints.
	muted = Color(0xff55552f),
	line = Color(0xffe6da57),
	// 3.4:1, enough for the edge of a field.
	field = Color(0xff8a8336),
	check = navy,
	// Buttons that act are navy with yellow text.
	accent = navy,
	onAccent = yellow,
	partner = Color(0xff3d63c9),
	onPartner = Color(0xffffffff),
	p3 = Color(0xff3d63c9),
	danger = Color(0xffa1121b),
)
private val stageTheme = Theme("stage", "Stage", themes.first().font, navy, yellow, stagePalette, stagePalette)

@Composable
internal fun Stage(content: @Composable () -> Unit) {
	// Dark bar icons on the yellow, and back to the app's own once the stage is gone.
	val view = LocalView.current
	val dark = LocalDark.current
	if (!view.isInEditMode) DisposableEffect(dark) {
		val window = (view.context as? Activity)?.window
		val bars = window?.let { WindowCompat.getInsetsController(it, view) }
		bars?.isAppearanceLightStatusBars = true
		bars?.isAppearanceLightNavigationBars = true
		onDispose {
			bars?.isAppearanceLightStatusBars = !dark
			bars?.isAppearanceLightNavigationBars = !dark
		}
	}
	PairTheme(false, stageTheme, content)
}

// Whether to move at all: "Remove animations" shows every scene in its end state.
@Composable
internal fun moving(): Boolean {
	val context = LocalContext.current
	return remember { animationsOn(context) }
}

// Rises and fades in after [order] steps of 60 ms, once, when it first appears.
@Composable
internal fun Modifier.rise(order: Int): Modifier {
	val move = moving()
	val progress = remember { Animatable(if (move) 0f else 1f) }
	LaunchedEffect(Unit) {
		if (!move) return@LaunchedEffect
		delay(order * 60L)
		progress.animateTo(1f, tween(Tokens.slow, easing = Tokens.emphasized))
	}
	val lift = with(LocalDensity.current) { Tokens.s16.toPx() }
	return graphicsLayer {
		alpha = progress.value
		translationY = (1f - progress.value) * lift
	}
}

// What sits on the yellow: white cards, cream, and the colors the scenes borrow from the app.
internal val paper = Color(0xffffffff)
private val cream = Color(0xfffffab8)
internal val sceneMuted = Color(0xff59616e)
internal val sceneLine = Color(0xffe6e7ea)
internal val sceneMark = Color(0xfffff46b)
internal val sceneDate = Color(0xff965400)
internal val sceneUrgent = Color(0xffce3036)
internal val sceneDone = Color(0xff237147)
internal val personA = Color(0xffffda79)
internal val personB = Color(0xff82afff)

// The drawing around the pictures, on an 800 × 700 grid: rays, two waves, a plus, a looping arrow and a sparkle on a blob.
private const val blob = "M64 372C35 209 193 30 398 36C605 42 774 98 785 324C797 550 626 668 388 650C210 636 97 559 64 372Z"
private val strokes = listOf(
	"M61 132l-43-13m66-13L52 64m60 29-8-44",
	"M584 78q16-22 32 0t32 0 32 0",
	"M600 112q16-22 32 0t32 0",
	"M738 136l30-37m-15 58 45-16",
	"M54 615v29m-13-15h26",
	"M183 626c56 77 163 66 158 23-5-40-71 33 32 38 48 2 86-19 118-54m-43 12 46-16-9 43",
)
private const val sparkle = "M16 535q3 35 32 40-30 4-36 35-1-32-31-40 29-2 35-35Z"

// The blob grows in, then the lines draw one after another and the sparkle keeps twinkling. [mirror] flips it, so pages differ.
@Composable
internal fun Drawing(modifier: Modifier, play: Boolean = true, mirror: Boolean = false) {
	val move = moving()
	val drawn = remember { Animatable(if (move) 0f else 1f) }
	LaunchedEffect(play) {
		if (!move || !play) return@LaunchedEffect
		drawn.snapTo(0f)
		drawn.animateTo(1f, tween(1400, easing = LinearEasing))
	}
	val twinkle = if (move && play) rememberInfiniteTransition(label = "twinkle")
		.animateFloat(0f, 1f, infiniteRepeatable(tween(1400, easing = Tokens.ease), RepeatMode.Reverse), label = "sparkle").value else .5f
	val paths = remember { strokes.map { PathParser().parsePathString(it).toPath() } }
	val shape = remember { PathParser().parsePathString(blob).toPath() }
	val star = remember { PathParser().parsePathString(sparkle).toPath() }
	val ink = Tokens.ink
	Canvas(modifier) {
		val unit = minOf(size.width / 800f, size.height / 700f)
		withTransform({
			translate((size.width - 800 * unit) / 2, (size.height - 700 * unit) / 2)
			scale(unit, unit, Offset.Zero)
			if (mirror) scale(-1f, 1f, Offset(400f, 350f))
		}) {
			val grow = (drawn.value * 4).coerceAtMost(1f)
			scale(.85f + .15f * grow, Offset(400f, 350f)) { drawPath(shape, cream, alpha = grow) }
			val stroke = Stroke(5.2f, cap = StrokeCap.Round, join = StrokeJoin.Round)
			paths.forEachIndexed { i, path ->
				val done = (drawn.value * (paths.size + 1) - i - 1).coerceIn(0f, 1f)
				if (done <= 0f) return@forEachIndexed
				val measure = PathMeasure().apply { setPath(path, false) }
				val part = Path()
				measure.getSegment(0f, measure.length * done, part, true)
				drawPath(part, ink, style = stroke)
			}
			val pop = (drawn.value * 3 - 1).coerceIn(0f, 1f)
			scale(pop * (.85f + .3f * twinkle), Offset(14f, 572f)) {
				rotate(20f * (twinkle - .5f), Offset(14f, 572f)) {
					drawPath(star, sceneMark)
					drawPath(star, ink, style = stroke)
				}
			}
		}
	}
}

// The name with a marker stroke drawn in under it.
@Composable
internal fun Wordmark() {
	val move = moving()
	val drawn = remember { Animatable(if (move) 0f else 1f) }
	LaunchedEffect(Unit) {
		if (!move) return@LaunchedEffect
		delay(300)
		drawn.animateTo(1f, tween(600, easing = CubicBezierEasing(.3f, .7f, .3f, 1f)))
	}
	val stroke = with(LocalDensity.current) { Tokens.s6.toPx() }
	Text("Pairlist", Modifier.drawBehind {
		// The website's stroke on its 400 × 26 grid, stretched under the word.
		val x = size.width / 400f
		val y = size.height * .19f / 26f
		val top = size.height * .91f - 26 * y
		val path = Path().apply {
			moveTo(5 * x, top + 21 * y)
			quadraticTo(162 * x, top - 2 * y, 392 * x, top + 12 * y)
			quadraticTo(185 * x, top + 10 * y, 119 * x, top + 23 * y)
		}
		val measure = PathMeasure().apply { setPath(path, false) }
		val part = Path()
		measure.getSegment(0f, measure.length * drawn.value, part, true)
		drawPath(part, paper, style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
	}, style = MaterialTheme.typography.headlineLarge)
}

// A white card that drops in with a spring and settles at a slight angle.
@Composable
internal fun PaperCard(modifier: Modifier = Modifier, tilt: Float = 0f, order: Int = 0, lift: Float = 0f, land: Boolean = false,
	content: @Composable BoxScope.() -> Unit) {
	val move = moving()
	val buzz = rememberBuzz()
	val shown = remember { Animatable(if (move) 0f else 1f) }
	LaunchedEffect(Unit) {
		if (!move) return@LaunchedEffect
		delay(200L + order * 90L)
		// [land]: a light tick as the card first touches down, while the spring still sways it.
		if (land) launch {
			delay(240)
			buzz(Buzz.Tick)
		}
		shown.animateTo(1f, spring(dampingRatio = .55f, stiffness = Spring.StiffnessLow))
	}
	val drop = with(LocalDensity.current) { Tokens.s48.toPx() }
	val shape = RoundedCornerShape(Tokens.sheetRadius)
	Box(modifier.graphicsLayer {
		alpha = shown.value.coerceIn(0f, 1f)
		translationY = (1f - shown.value) * drop
		rotationZ = tilt * (1f - lift) + (1f - shown.value) * tilt * 3
	}.shadow(Tokens.s16 * (1f - lift * .5f), shape, ambientColor = Tokens.ink, spotColor = Tokens.ink)
		.background(paper, shape), content = content)
}

// Between the steps of the first start: the old step is tossed away tilted like a card, the new one swings in and straightens.
// [back] says when a change goes backwards, so the cards fly the other way.
@Composable
internal fun <S> Toss(target: S, modifier: Modifier = Modifier, back: (from: S, to: S) -> Boolean = { _, _ -> false },
	content: @Composable (S) -> Unit) {
	val move = moving()
	val last = remember { mutableListOf(target) }
	val forward = remember(target) { !back(last[0], target).also { last[0] = target } }
	val side = if (forward) 1 else -1
	AnimatedContent(target, modifier, transitionSpec = {
		if (!move) EnterTransition.None togetherWith ExitTransition.None
		else (slideInHorizontally(spring(dampingRatio = .72f, stiffness = Spring.StiffnessLow)) { it * side } +
			fadeIn(tween(Tokens.fast, delayMillis = Tokens.fast / 2))) togetherWith
			(slideOutHorizontally(tween(Tokens.normal, easing = Tokens.accelerate)) { -it * side } +
				fadeOut(tween(Tokens.shift)) + scaleOut(tween(Tokens.normal), .8f)) using
			SizeTransform(clip = false)
	}, contentAlignment = Alignment.Center, label = "toss") { state ->
		val tilt by transition.animateFloat({ spring(dampingRatio = .45f, stiffness = Spring.StiffnessLow) }, "tilt") {
			when (it) {
				EnterExitState.PreEnter -> 9f * side
				EnterExitState.Visible -> 0f
				EnterExitState.PostExit -> -14f * side
			}
		}
		Box(Modifier.fillMaxSize().graphicsLayer {
			rotationZ = tilt
			transformOrigin = TransformOrigin(.5f, 1f)
		}, contentAlignment = Alignment.Center) { content(state) }
	}
}

// Light touches that go with the scenes, through the system's touch feedback, so they follow its vibration setting.
// Without motion the scenes stand still, and so do these.
internal enum class Buzz { Tick, Tap, Confirm }

@Composable
internal fun rememberBuzz(): (Buzz) -> Unit {
	val view = LocalView.current
	val move = moving()
	return remember(view, move) {
		{ kind ->
			if (move) view.performHapticFeedback(when (kind) {
				Buzz.Tick -> HapticFeedbackConstants.CLOCK_TICK
				Buzz.Tap -> HapticFeedbackConstants.KEYBOARD_TAP
				Buzz.Confirm -> if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY
			})
		}
	}
}

// One touch each time [on] turns true.
@Composable
internal fun BuzzWhen(on: Boolean, kind: Buzz = Buzz.Tick) {
	val buzz = rememberBuzz()
	LaunchedEffect(on) { if (on) buzz(kind) }
}

// A text from the resources with its <b> parts set apart, as on the website: a lone sign such as # as a navy chip with
// yellow type, words under a white marker that is drawn in once [play] turns true.
@Composable
internal fun Emphasized(id: Int, modifier: Modifier = Modifier, color: Color = Tokens.ink,
	style: TextStyle = MaterialTheme.typography.bodyLarge, play: Boolean = true) {
	val resources = LocalResources.current
	val configuration = LocalConfiguration.current
	val raw = remember(id, configuration) { resources.getText(id) }
	// The plain text and where its parts stand in it. A lone sign gets a thin space on each side, so its chip clears the words.
	val (plain, parts) = remember(raw) {
		val spans = (raw as? Spanned)?.getSpans(0, raw.length, StyleSpan::class.java)
			?.map { raw.getSpanStart(it) until raw.getSpanEnd(it) }?.sortedBy { it.first }.orEmpty()
		val out = StringBuilder()
		val found = mutableListOf<Pair<IntRange, Boolean>>()
		var at = 0
		for (span in spans) {
			out.append(raw, at, span.first)
			val part = raw.subSequence(span.first, span.last + 1).toString()
			val lone = part.trim().let { it.length == 1 && !it[0].isLetterOrDigit() }
			if (lone) out.append('\u2009')
			found += (out.length until out.length + part.length) to lone
			out.append(part)
			if (lone) out.append('\u2009')
			at = span.last + 1
		}
		out.append(raw, at, raw.length)
		out.toString() to found
	}
	val ink = Tokens.ink
	val text = buildAnnotatedString {
		append(plain)
		for ((part, lone) in parts) addStyle(if (lone) SpanStyle(color = sceneMark, fontWeight = FontWeight.Bold)
			else SpanStyle(color = ink, fontWeight = FontWeight.SemiBold), part.first, part.last + 1)
	}
	val move = moving()
	val drawn = remember { Animatable(if (move) 0f else 1f) }
	LaunchedEffect(play) {
		if (!move || !play) return@LaunchedEffect
		drawn.snapTo(0f)
		delay(500)
		drawn.animateTo(1f, tween(600, easing = CubicBezierEasing(.3f, .7f, .3f, 1f)))
	}
	var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
	val (pad, chip, radius) = with(LocalDensity.current) { Triple(Tokens.s2.toPx(), Tokens.s4.toPx(), Tokens.s6.toPx()) }
	Text(text, modifier.drawBehind {
		val result = layout ?: return@drawBehind
		for ((part, lone) in parts) {
			// One rectangle a line, over the visible letters of the part on it.
			part.filter { !plain[it].isWhitespace() }.groupBy { result.getLineForOffset(it) }.values.forEach { line ->
				val box = line.map { result.getBoundingBox(it) }
					.reduce { a, b -> Rect(minOf(a.left, b.left), minOf(a.top, b.top), maxOf(a.right, b.right), maxOf(a.bottom, b.bottom)) }
				if (lone) {
					// The chip pops up as the markers start.
					val scale = (drawn.value * 2.5f).coerceAtMost(1f)
					scale(scale, box.center) {
						drawRoundRect(ink, Offset(box.left - chip, box.top), Size(box.width + 2 * chip, box.height), CornerRadius(radius))
					}
				} else drawRoundRect(paper, Offset(box.left - pad, box.top), Size((box.width + 2 * pad) * drawn.value, box.height),
					CornerRadius(radius))
			}
		}
	}, color = color, style = style, onTextLayout = { layout = it })
}

// A finger on a card or button: it sinks a little while held.
@Composable
internal fun MutableInteractionSource.sink(): Float {
	val pressed by collectIsPressedAsState()
	return animateFloatAsState(if (pressed) 1f else 0f, tween(Tokens.fast), label = "sink").value
}

// A link on the yellow: underlined ink, as tall as a finger.
@Composable
internal fun StageLink(text: String, enabled: Boolean = true, onClick: () -> Unit) {
	Box(Modifier.heightIn(min = Tokens.fieldHeight).clickable(enabled = enabled, role = Role.Button, onClick = onClick),
		contentAlignment = Alignment.CenterStart) {
		Text(text, color = if (enabled) Tokens.ink else Tokens.muted,
			style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold, textDecoration = TextDecoration.Underline))
	}
}

// The brand mark, two checks, drawn stroke by stroke. [play] starts it; without motion it is drawn at once.
@Composable
internal fun DrawnMark(size: Dp, play: Boolean = true, color: Color = Tokens.ink) {
	val move = moving()
	val first = remember { Animatable(if (move) 0f else 1f) }
	val second = remember { Animatable(if (move) 0f else 1f) }
	LaunchedEffect(play) {
		if (!move || !play) return@LaunchedEffect
		first.snapTo(0f)
		second.snapTo(0f)
		first.animateTo(1f, tween(Tokens.slow, easing = Tokens.emphasized))
		second.animateTo(1f, tween(Tokens.slow, easing = Tokens.emphasized))
	}
	Canvas(Modifier.size(size)) {
		// The path of ic_logo.xml on its 48 unit grid.
		val unit = this.size.width / 48f
		fun check(x: Float) = Path().apply {
			moveTo((x) * unit, 25 * unit)
			lineTo((x + 6) * unit, 31 * unit)
			lineTo((x + 18) * unit, 16 * unit)
		}
		val stroke = Stroke(4 * unit, cap = StrokeCap.Round, join = StrokeJoin.Round)
		for ((path, done) in listOf(check(9f) to first.value, check(21f) to second.value)) {
			if (done <= 0f) continue
			val measure = PathMeasure().apply { setPath(path, false) }
			val part = Path()
			measure.getSegment(0f, measure.length * done, part, true)
			drawPath(part, color, style = stroke)
		}
	}
}
