package app.pairlist.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import app.pairlist.R
import app.pairlist.shared.parseTask
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.abs
import kotlin.math.sin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.datetime.toKotlinLocalDateTime

enum class IntroPage { Type, Speak, Share, Remind }

// Shown on the first start before choosing this phone or a server, and again from the account.
// The notes say what voice input and sharing need: in the chosen mode, or in both while local is null. Skip, Back on the first page and Start end it.
// Each page plays a short scene on a white card once it has settled; while swiping, the card and the drawing trail the text.
@Composable
fun Intro(local: Boolean?, onDone: () -> Unit) {
	val pages = IntroPage.entries
	val pager = rememberPagerState { pages.size }
	val scope = rememberCoroutineScope()
	val last = pager.currentPage == pages.lastIndex
	BackHandler { if (pager.currentPage == 0) onDone() else scope.launch { pager.animateScrollToPage(pager.currentPage - 1) } }
	Column(Modifier.fillMaxSize().safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
		Row(Modifier.widthIn(max = Tokens.maxFormWidth).fillMaxWidth().padding(horizontal = Tokens.s24),
			verticalAlignment = Alignment.CenterVertically) {
			DrawnMark(Tokens.s32)
			Spacer(Modifier.weight(1f))
			StageLink(stringResource(R.string.ui_skip)) { onDone() }
		}
		HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth()) { index ->
			// Each page sits in the middle of the room it has, and scrolls when it needs more.
			BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
				Column(Modifier.widthIn(max = Tokens.maxFormWidth).fillMaxWidth().verticalScroll(rememberScrollState())
					.heightIn(min = maxHeight).padding(horizontal = Tokens.s24, vertical = Tokens.s16),
					verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
					Page(pages[index], local, pager, index)
				}
			}
		}
		Progress(pager, pages.size)
		Box(Modifier.widthIn(max = Tokens.maxFormWidth).fillMaxWidth().padding(Tokens.s24)) {
			AccentButton(stringResource(if (last) R.string.ui_start else R.string.text_continue)) {
				if (last) onDone() else scope.launch { pager.animateScrollToPage(pager.currentPage + 1) }
			}
		}
	}
}

// The open page as a bar, the others as dots. The bar follows the finger while swiping.
@Composable
private fun Progress(pager: PagerState, count: Int) {
	Row(Modifier.padding(top = Tokens.s8), horizontalArrangement = Arrangement.spacedBy(Tokens.s8), verticalAlignment = Alignment.CenterVertically) {
		for (i in 0 until count) {
			val near = (1f - abs(pager.currentPage + pager.currentPageOffsetFraction - i)).coerceIn(0f, 1f)
			Box(Modifier.height(Tokens.s8).width(Tokens.s8 + (Tokens.stageDot - Tokens.s8) * near).clip(CircleShape)
				.background(Tokens.ink.copy(alpha = .3f + .7f * near)))
		}
	}
}

@Composable
private fun Page(page: IntroPage, local: Boolean?, pager: PagerState, index: Int) {
	// How far this page is from the middle, -1 to 1 while swiping.
	val offset = (pager.currentPage - index) + pager.currentPageOffsetFraction
	val playing = pager.settledPage == index
	val tilt = if (index % 2 == 0) -2.5f else 2.5f
	val (title, body) = when (page) {
		IntroPage.Type -> R.string.ui_intro_type_title to R.string.ui_intro_type_body
		IntroPage.Speak -> R.string.ui_intro_speak_title to R.string.ui_intro_speak_body
		IntroPage.Share -> R.string.ui_intro_share_title to R.string.ui_intro_share_body
		IntroPage.Remind -> R.string.ui_intro_remind_title to R.string.ui_intro_remind_body
	}
	Box(Modifier.fillMaxWidth().height(Tokens.stageArt), contentAlignment = Alignment.Center) {
		// The drawing around the card, as around the pictures on the website: the card covers only the middle of the blob.
		Drawing(Modifier.matchParentSize().graphicsLayer { translationX = offset * size.width * .2f }, playing, mirror = index % 2 == 1)
		PaperCard(Modifier.fillMaxWidth(.84f).graphicsLayer {
			translationX = offset * size.width * .45f
			rotationZ = offset * 12f
		}, tilt) {
			Box(Modifier.padding(Tokens.s20)) {
				when (page) {
					IntroPage.Type -> TypeScene(playing)
					IntroPage.Speak -> SpeakScene(playing)
					IntroPage.Share -> ShareScene(playing)
					IntroPage.Remind -> RemindScene(playing)
				}
			}
		}
	}
	Spacer(Modifier.height(Tokens.s16))
	Text(stringResource(title), Modifier.fillMaxWidth(), style = MaterialTheme.typography.headlineMedium)
	Spacer(Modifier.height(Tokens.s12))
	Emphasized(body, Modifier.fillMaxWidth(), play = playing)
	val note = when (page) {
		IntroPage.Speak -> when (local) {
			null -> R.string.ui_intro_speak_note
			true -> R.string.ui_intro_speak_note_local
			false -> R.string.ui_intro_speak_note_server
		}
		IntroPage.Share -> when (local) {
			null -> R.string.ui_intro_share_note
			true -> R.string.ui_intro_share_note_local
			false -> R.string.ui_intro_share_note_server
		}
		else -> null
	}
	if (note != null) {
		Spacer(Modifier.height(Tokens.s12))
		Emphasized(note, Modifier.fillMaxWidth(), Tokens.muted, MaterialTheme.typography.bodyMedium, playing)
	}
	if (page == IntroPage.Remind) {
		Spacer(Modifier.height(Tokens.s8))
		Box(Modifier.fillMaxWidth()) { EnableReminders() }
	}
}

// Runs from 0 to 1 over [millis] each time [playing] turns true; without motion it stays at 1.
@Composable
private fun played(playing: Boolean, millis: Int): Float {
	val move = moving()
	val value = remember { Animatable(if (move) 0f else 1f) }
	LaunchedEffect(playing) {
		if (!move || !playing) return@LaunchedEffect
		value.snapTo(0f)
		delay(Tokens.fast.toLong())
		value.animateTo(1f, tween(millis, easing = LinearEasing))
	}
	return value.value
}

// The part of a scene between [from] and [to] of its time, eased, as 0 to 1.
private fun Float.between(from: Float, to: Float) = Tokens.emphasized.transform(((this - from) / (to - from)).coerceIn(0f, 1f))

// Pops in with a little overshoot once [on] turns true.
@Composable
private fun pop(on: Boolean) = animateFloatAsState(if (on) 1f else 0f,
	if (moving()) spring(dampingRatio = .45f, stiffness = Spring.StiffnessMedium) else snap(), label = "pop").value

private fun Modifier.popped(value: Float) = graphicsLayer {
	scaleX = value
	scaleY = value
	alpha = value.coerceIn(0f, 1f)
}

// The example from the title, read the way the quick input reads it.
@Composable
private fun example(): Pair<String, app.pairlist.shared.Parsed> {
	val text = stringResource(R.string.ui_intro_type_example)
	return text to remember(text) {
		parseTask(text, emptyList(), java.time.LocalDateTime.now().toKotlinLocalDateTime(), emptyList(), 0, lang = appLanguage())
	}
}

@Composable
private fun alarmTime(parsed: app.pairlist.shared.Parsed): String {
	val locale = LocalConfiguration.current.locales[0]
	return runCatching { java.time.LocalDateTime.parse(parsed.alarm) }.getOrNull()
		?.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale)) ?: ""
}

// The example types itself, each part the input recognizes gets a marker as soon as it is typed, and its chip pops up below.
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TypeScene(playing: Boolean) {
	val (text, parsed) = example()
	val progress = played(playing, text.length * 55 + 900)
	val typing = text.length * 55f / (text.length * 55 + 900)
	val shown = (text.length * progress.between(0f, typing)).toInt().let { if (progress >= 1f) text.length else it }
	val marks = parsed.marks.sortedBy { it.start }
	// The date and time are one mark or two, depending on the language; the priority has its own.
	val dates = marks.filter { it.kind == "when" }
	val dated = dates.any { it.end <= shown }
	val timed = dates.isNotEmpty() && dates.all { it.end <= shown }
	val urgent = marks.any { it.kind != "when" && it.end <= shown }
	BuzzWhen(playing && dated)
	BuzzWhen(playing && timed)
	BuzzWhen(playing && urgent)
	BuzzWhen(playing && progress >= 1f, Buzz.Tap)
	var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
	val radius = with(LocalDensity.current) { Tokens.s6.toPx() }
	val pad = with(LocalDensity.current) { Tokens.s2.toPx() }
	Column(verticalArrangement = Arrangement.spacedBy(Tokens.s12)) {
		Text(text.take(shown) + if (shown < text.length) "|" else "", Modifier.fillMaxWidth().drawBehind {
			val result = layout ?: return@drawBehind
			for (m in marks) if (m.end <= shown) {
				val box = (m.start until m.end).map { result.getBoundingBox(it) }.reduce { a, b -> Rect(minOf(a.left, b.left), minOf(a.top, b.top), maxOf(a.right, b.right), maxOf(a.bottom, b.bottom)) }
				drawRoundRect(sceneMark, Offset(box.left - pad, box.top), androidx.compose.ui.geometry.Size(box.width + 2 * pad, box.height),
					CornerRadius(radius))
			}
		}, color = Tokens.ink, style = MaterialTheme.typography.titleMedium, onTextLayout = { layout = it })
		// On narrow phones and with large text the chips go on to a second line instead of breaking inside a word.
		FlowRow(horizontalArrangement = Arrangement.spacedBy(Tokens.s16), verticalArrangement = Arrangement.spacedBy(Tokens.s8),
			itemVerticalAlignment = Alignment.CenterVertically) {
			Chip(R.drawable.ic_calendar, stringResource(R.string.tomorrow), sceneDate, sceneDate, pop(dated))
			Chip(R.drawable.ic_alarm_clock, alarmTime(parsed), Tokens.ink, Tokens.ink, pop(timed))
			parsed.priority?.let { Chip(R.drawable.ic_flag, "P$it", sceneUrgent, Tokens.ink, pop(urgent)) }
		}
		HorizontalDivider(color = sceneLine)
		Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
			Box(Modifier.size(Tokens.s40).popped(pop(progress >= 1f)).background(Tokens.ink, CircleShape), contentAlignment = Alignment.Center) {
				Icon(painterResource(R.drawable.ic_arrow_up), null, Modifier.size(Tokens.s20), tint = sceneMark)
			}
		}
	}
}

@Composable
private fun Chip(icon: Int, text: String, tint: Color, color: Color, shown: Float) {
	Row(Modifier.popped(shown), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Tokens.s6)) {
		Icon(painterResource(icon), null, Modifier.size(Tokens.s20), tint = tint)
		Text(text, color = color, style = MaterialTheme.typography.titleMedium, maxLines = 1, softWrap = false)
	}
}

private val spoken = listOf(R.string.ui_intro_speak_example_1, R.string.ui_intro_speak_example_2, R.string.ui_intro_speak_example_3)

// A recording: the waveform moves while the voice speaks, then three tasks drop out of it one by one.
@Composable
private fun SpeakScene(playing: Boolean) {
	val progress = played(playing, 3600)
	val listening = progress < .62f && progress > 0f
	val settle = progress.between(.55f, .68f)
	Column(verticalArrangement = Arrangement.spacedBy(Tokens.s12)) {
		Row(horizontalArrangement = Arrangement.spacedBy(Tokens.s16), verticalAlignment = Alignment.CenterVertically) {
			Box(contentAlignment = Alignment.Center) {
				if (listening) Box(Modifier.size(Tokens.s48).graphicsLayer {
					val ring = (progress * 6f) % 1f
					scaleX = 1f + ring * .6f
					scaleY = 1f + ring * .6f
					alpha = 1f - ring
				}.border(Tokens.s2, Tokens.ink, CircleShape))
				Box(Modifier.size(Tokens.s48).background(sceneMark, CircleShape), contentAlignment = Alignment.Center) {
					Icon(painterResource(R.drawable.ic_mic), null, Modifier.size(Tokens.s24), tint = Tokens.ink)
				}
			}
			val ink = Tokens.ink
			Canvas(Modifier.weight(1f).height(Tokens.s48)) {
				val bars = 22
				val gap = size.width / bars
				for (i in 0 until bars) {
					val level = if (progress >= 1f || progress <= 0f) .18f
					else .12f + .84f * sin(i * 3.8f + progress * 60f).let { it * it * it * it } * (1f - settle)
					val h = size.height * level.coerceAtLeast(.1f)
					drawLine(ink, Offset(i * gap + gap / 2, (size.height - h) / 2), Offset(i * gap + gap / 2, (size.height + h) / 2),
						gap * .45f, StrokeCap.Round)
				}
			}
		}
		for (k in 0..2) {
			BuzzWhen(playing && progress >= .66f + k * .08f)
			val shown = pop(progress >= .66f + k * .08f)
			Row(Modifier.popped(shown).graphicsLayer { transformOrigin = TransformOrigin(0f, .5f) },
				horizontalArrangement = Arrangement.spacedBy(Tokens.s12), verticalAlignment = Alignment.CenterVertically) {
				Box(Modifier.size(Tokens.s20).border(Tokens.ring, sceneMuted, CircleShape))
				Text(stringResource(spoken[k]), color = Tokens.ink, style = MaterialTheme.typography.titleMedium, maxLines = 1)
			}
		}
	}
}

// Handing a task over: a pointer picks Sam, the choice lights up, and Sam's face lands on the task.
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ShareScene(playing: Boolean) {
	val (_, parsed) = example()
	val progress = played(playing, 2600)
	val travel = progress.between(.1f, .5f)
	val chosen = progress >= .55f
	BuzzWhen(playing && chosen, Buzz.Tap)
	BuzzWhen(playing && progress >= .75f)
	val density = LocalDensity.current
	Box {
		Column(verticalArrangement = Arrangement.spacedBy(Tokens.s12)) {
			Row(horizontalArrangement = Arrangement.spacedBy(Tokens.s12), verticalAlignment = Alignment.CenterVertically) {
				Box(Modifier.size(Tokens.s20).border(Tokens.ring, sceneMuted, CircleShape))
				Text(parsed.title, Modifier.weight(1f), color = Tokens.ink, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold))
				Face("S", personB, Tokens.s32, Modifier.popped(pop(progress >= .75f)))
			}
			HorizontalDivider(color = sceneLine)
			// Side by side when both fit, otherwise one below the other.
			FlowRow(horizontalArrangement = Arrangement.spacedBy(Tokens.s8), verticalArrangement = Arrangement.spacedBy(Tokens.s8)) {
				Person("Alex", personA, false, Modifier.weight(1f))
				Person("Sam", personB, chosen, Modifier.weight(1f))
			}
		}
		// The pointer comes in from the top left and stops on Sam.
		Pointer(Modifier.align(Alignment.BottomEnd).graphicsLayer {
			val dx = with(density) { Tokens.s64.toPx() * 2.2f }
			val dy = with(density) { Tokens.s64.toPx() }
			translationX = -dx * (1f - travel) - with(density) { Tokens.s24.toPx() }
			translationY = -dy * (1f - travel) + with(density) { Tokens.s8.toPx() }
			alpha = if (progress <= 0f || progress >= .9f) 0f else 1f
		})
	}
}

@Composable
private fun Face(letter: String, color: Color, size: Dp, modifier: Modifier = Modifier) {
	Box(modifier.size(size).background(color, CircleShape), contentAlignment = Alignment.Center) {
		Text(letter, color = Tokens.ink, style = MaterialTheme.typography.titleSmall)
	}
}

@Composable
private fun Person(name: String, color: Color, chosen: Boolean, modifier: Modifier) {
	val lit = pop(chosen)
	Row(modifier.clip(CircleShape).drawBehind {
		drawRect(Color(0xfff3f4f6))
		if (lit > 0f) drawCircle(sceneMark, size.width * lit.coerceAtMost(1.2f), Offset(size.width * .8f, size.height / 2))
	}.padding(Tokens.s6), horizontalArrangement = Arrangement.spacedBy(Tokens.s8), verticalAlignment = Alignment.CenterVertically) {
		Face(name.take(1), color, Tokens.s32)
		Text(name, Modifier.weight(1f), color = Tokens.ink, style = MaterialTheme.typography.titleMedium, maxLines = 1, softWrap = false)
		Icon(painterResource(R.drawable.ic_check), null, Modifier.size(Tokens.s18).popped(lit), tint = Tokens.ink)
		Spacer(Modifier.width(Tokens.s4))
	}
}

@Composable
private fun Pointer(modifier: Modifier) {
	val ink = Tokens.ink
	Canvas(modifier.size(Tokens.s24, Tokens.s32)) {
		val u = size.width / 24f
		val arrow = Path().apply {
			moveTo(2 * u, 2 * u)
			lineTo(5 * u, 30 * u)
			lineTo(12 * u, 22 * u)
			lineTo(18 * u, 32 * u)
			lineTo(23 * u, 28 * u)
			lineTo(17 * u, 19 * u)
			lineTo(27 * u, 17 * u)
			close()
		}
		drawPath(arrow, ink)
		drawPath(arrow, paper, style = Stroke(2 * u, join = StrokeJoin.Round))
	}
}

// The reminder for the example: the bell rings, a finger taps Complete, the task is struck through and done.
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RemindScene(playing: Boolean) {
	val (_, parsed) = example()
	val progress = played(playing, 2800)
	val tapped = progress >= .55f
	val strike = progress.between(.62f, .8f)
	val done = progress >= .82f
	for (swing in listOf(.022f, .067f, .112f)) BuzzWhen(playing && progress >= swing)
	BuzzWhen(playing && tapped, Buzz.Tap)
	BuzzWhen(playing && done, Buzz.Confirm)
	val ring = if (progress > 0f && progress < .45f) sin(progress * 70f) * 18f * (1f - progress / .45f) else 0f
	val ink = Tokens.ink
	Column(verticalArrangement = Arrangement.spacedBy(Tokens.s10)) {
		Row(horizontalArrangement = Arrangement.spacedBy(Tokens.s8), verticalAlignment = Alignment.CenterVertically) {
			Box(Modifier.size(Tokens.s24).background(Tokens.ink, RoundedCornerShape(Tokens.s6)), contentAlignment = Alignment.Center) {
				DrawnMark(Tokens.s20, color = sceneMark)
			}
			Text("Pairlist · ${alarmTime(parsed)}", Modifier.weight(1f), color = sceneMuted, style = MaterialTheme.typography.bodyMedium)
			Icon(painterResource(R.drawable.ic_bell), null, Modifier.size(Tokens.s24).graphicsLayer {
				rotationZ = ring
				transformOrigin = TransformOrigin(.5f, 0f)
			}, tint = Tokens.ink)
		}
		Row(horizontalArrangement = Arrangement.spacedBy(Tokens.s8), verticalAlignment = Alignment.CenterVertically) {
			if (done) Box(Modifier.size(Tokens.s24).popped(pop(true)).background(sceneDone, CircleShape), contentAlignment = Alignment.Center) {
				Icon(painterResource(R.drawable.ic_check), null, Modifier.size(Tokens.s16), tint = paper)
			}
			Text(parsed.title, Modifier.drawBehind {
				if (strike > 0f) drawLine(ink, Offset(0f, size.height * .55f), Offset(size.width * strike, size.height * .55f), size.height / 12,
					StrokeCap.Round)
			}, color = Tokens.ink, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold))
		}
		HorizontalDivider(color = sceneLine)
		FlowRow(horizontalArrangement = Arrangement.spacedBy(Tokens.s8), verticalArrangement = Arrangement.spacedBy(Tokens.s4)) {
			val lit = pop(tapped)
			Text(stringResource(R.string.complete), Modifier.clip(CircleShape).drawBehind {
				if (lit > 0f) drawRoundRect(sceneMark, alpha = lit.coerceIn(0f, 1f), cornerRadius = CornerRadius(size.height / 2))
			}.padding(horizontal = Tokens.s12, vertical = Tokens.s6), color = Tokens.ink, style = MaterialTheme.typography.titleMedium, maxLines = 1, softWrap = false)
			Text(stringResource(R.string.snooze), Modifier.padding(horizontal = Tokens.s12, vertical = Tokens.s6), color = Tokens.ink,
				style = MaterialTheme.typography.titleMedium, maxLines = 1, softWrap = false)
		}
	}
}
