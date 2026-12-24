package app.pairlist.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.*
import app.pairlist.*
import app.pairlist.R
import app.pairlist.shared.*
import app.pairlist.shared.State
import kotlinx.coroutines.*
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import java.time.*
import java.time.format.*
import kotlinx.datetime.toJavaLocalDate

@Composable
internal fun Avatar(name: String, me: Boolean) {
	Box(Modifier.size(Tokens.s28).background(if (me) Tokens.accent else Tokens.partner, CircleShape),
		contentAlignment = Alignment.Center) {
		Text(name.take(1).uppercase(), color = if (me) Tokens.onAccent else Tokens.onPartner, style = MaterialTheme.typography.labelLarge)
	}
}

@Composable
internal fun priorityColor(priority: Int) = when (priority) {
	1 -> Tokens.danger
	2 -> Tokens.p2
	3 -> Tokens.p3
	else -> Tokens.check
}

// The same where the priority is written, like "p2".
@Composable
internal fun priorityText(priority: Int) = if (priority == 2) Tokens.p2Text else priorityColor(priority)

// The check circle shows the priority twice: by its color and by how thick its ring is.
internal fun priorityRing(priority: Int) = when (priority) {
	1 -> Tokens.ringHigh
	2 -> Tokens.ringMedium
	else -> Tokens.ring
}

// The same circle as an image, for the widget.
internal fun priorityCircle(priority: Int) = when (priority) {
	1 -> R.drawable.ic_ring_high
	2 -> R.drawable.ic_ring_medium
	else -> R.drawable.ic_circle
}

// Three bars wherever a priority is chosen. As many are filled as it is urgent.
internal fun priorityIcon(priority: Int) = when (priority) {
	1 -> R.drawable.ic_priority_high
	2 -> R.drawable.ic_priority_medium
	3 -> R.drawable.ic_priority_low
	else -> R.drawable.ic_priority_none
}

// [nested] is a subtask listed in its open parent: the project is clear there.
// [count] says how many of its subtasks are done. With [fold] they follow in the list and can be hidden.
// While tasks are being selected, [picked] says whether this one is, and a tap calls [pick] instead.
@Composable
internal fun TaskRow(modifier: Modifier, t: Task, depth: Int, state: State, model: PairModel, open: (Task) -> Unit,
	message: (String) -> Unit, divider: Boolean = true, nested: Boolean = false,
	count: String = "", folded: Boolean = false, fold: (() -> Unit)? = null, picked: Boolean? = null, pick: () -> Unit = {}) {
	val project = state.projects.find { it.id == t.p }
	val context = LocalContext.current
	val haptics = LocalHapticFeedback.current
	val pending = t.id in model.toggling
	val checked = t.done != 0 || pending
	val color = priorityColor(t.priority)
	val target = if (checked) Tokens.accent else Tokens.accent.copy(alpha = 0f)
	// The fill animates only for the user's own tap, a remote change just appears.
	val animated by animateColorAsState(target, tween(Tokens.fast, easing = Tokens.ease))
	val circle = if (pending) animated else target
	// Completing by tap: the circle swells as it fills, a ring goes out from it and thins away,
	// and the tick appears from its start while the circle settles. Timed like .ticking in style.css.
	val ticking = t.id in model.ticking
	// They rest at the start, so the first frame of a tick already shows it, even before the effect runs.
	val swell = remember { Animatable(1f) }
	val burst = remember { Animatable(0f) }
	val drawn = remember { Animatable(0f) }
	LaunchedEffect(ticking) {
		if (!ticking) {
			burst.snapTo(0f)
			drawn.snapTo(0f)
			return@LaunchedEffect
		}
		launch {
			swell.animateTo(1.2f, tween(140, easing = Tokens.ease))
			swell.animateTo(1f, tween(Tokens.tick - 140, easing = Tokens.ease))
		}
		launch { delay(80); burst.animateTo(1f, tween(Tokens.normal, easing = Tokens.ease)) }
		launch { delay(120); drawn.animateTo(1f, tween(250, easing = Tokens.ease)) }
	}
	val ringColor = if (LocalDark.current) Tokens.accent else Tokens.ink
	// Flat rows, the divider starts below the circle and follows the indentation.
	// The circle sits on the first line of the title, 8 dp before it.
	val indent = Tokens.indent * depth.coerceAtMost(5)
	val line = Tokens.line
	Row(modifier.fillMaxWidth().drawBehind {
		if (divider) drawRect(line, Offset((Tokens.s20 + indent).toPx(), size.height - Tokens.s1.toPx()), Size(size.width, Tokens.s1.toPx()))
	}.then(if (picked == null) Modifier.clickable { open(t) } else Modifier.toggleable(picked, role = Role.Checkbox) { pick() })
		.padding(start = Tokens.s6 + indent, end = Tokens.s20),
		verticalAlignment = Alignment.Top) {
		// Larger system text moves the first line down, and the circle follows it.
		val firstLine = with(LocalDensity.current) { LocalTextStyle.current.lineHeight.toDp() / 2 }
		val boxed = Modifier.padding(top = (Tokens.s12 + firstLine - Tokens.s24).coerceAtLeast(Tokens.gapNone))
		// A square box, so selected does not look like completed. It takes exactly the room of the check button.
		if (picked != null) Box(boxed.minimumInteractiveComponentSize().size(Tokens.s40), Alignment.Center) { Checkbox(picked, null) }
		else IconButton({
			// Completing is the main moment of the app and answers clearly; reopening only lightly.
			haptics.performHapticFeedback(if (t.done == 0) HapticFeedbackType.Confirm else HapticFeedbackType.ToggleOff)
			model.toggle(t, context, message)
		}, boxed, enabled = !pending) {
			Box(Modifier.size(Tokens.s20).drawBehind {
				// Within the 40 dp of the button: 20 dp grow to 38 dp.
				val p = burst.value
				if (!ticking || p == 0f || p == 1f) return@drawBehind
				val stroke = (Tokens.s4 - Tokens.s2 * p).toPx()
				drawCircle(ringColor.copy(alpha = 0.6f * (1 - p)), size.minDimension / 2 * (1 + 0.9f * p) - stroke / 2,
					style = androidx.compose.ui.graphics.drawscope.Stroke(stroke))
			}.graphicsLayer { if (ticking) { scaleX = swell.value; scaleY = swell.value } }
				.background(circle, CircleShape)
				.border(if (checked) Tokens.ring else priorityRing(t.priority), if (checked) Tokens.accent else color, CircleShape), contentAlignment = Alignment.Center) {
				Icon(painterResource(if (checked) R.drawable.ic_check else R.drawable.ic_circle),
					stringResource(if (checked) R.string.reopen else R.string.complete),
					Modifier.size(Tokens.s12).drawWithContent {
						if (!ticking) drawContent()
						else clipRect(right = size.width * drawn.value) { this@drawWithContent.drawContent() }
					}, tint = if (checked) Tokens.onAccent else circle)
			}
		}
		// The touch area of the check reaches 6 dp under the title, so the text keeps 8 dp to the circle.
		Column(Modifier.weight(1f).offset(x = -Tokens.s6).padding(vertical = Tokens.s12)) {
			// Just ticked, the line runs through the title from its start, on every line at once.
			var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
			val muted = Tokens.muted
			val em = with(LocalDensity.current) { LocalTextStyle.current.fontSize.toPx() }
			Text(t.title, Modifier.drawWithContent {
				drawContent()
				val lines = layout ?: return@drawWithContent
				if (!ticking) return@drawWithContent
				for (i in 0 until lines.lineCount) {
					val left = lines.getLineLeft(i)
					val y = lines.getLineBaseline(i) - em * 0.3f
					drawLine(muted, Offset(left, y), Offset(left + (lines.getLineRight(i) - left) * drawn.value, y), Tokens.s1.toPx())
				}
			}, color = if (t.done != 0 || ticking) Tokens.muted else Tokens.ink,
				textDecoration = if (checked && !ticking) TextDecoration.LineThrough else null, onTextLayout = { layout = it })
			FlowRow(horizontalArrangement = Arrangement.spacedBy(Tokens.s6), verticalArrangement = Arrangement.spacedBy(Tokens.s2)) {
				// What has a sign in the title shows it here too, "p2" or "@phone", and needs no icon.
				@Composable fun sign(text: String, tint: androidx.compose.ui.graphics.Color = Tokens.muted, weight: FontWeight? = null) =
					Text(text, color = tint, fontWeight = weight, style = MaterialTheme.typography.bodySmall)
				@Composable fun meta(icon: Int, text: String = "", tint: androidx.compose.ui.graphics.Color = Tokens.muted) {
					Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Tokens.s4)) {
						Icon(painterResource(icon), null, Modifier.size(Tokens.s14), tint = tint)
						if (text.isNotBlank()) Text(text, color = tint, style = MaterialTheme.typography.bodySmall)
					}
				}
				if (t.done != 0 && t.doneAt > 0) meta(R.drawable.ic_check, stringResource(R.string.completed) + " " +
					mediumDate(Instant.ofEpochMilli(t.doneAt).atZone(ZoneId.systemDefault()).toLocalDate().toString()))
				if (t.priority < 4) sign("p${t.priority}", priorityText(t.priority), FontWeight.SemiBold)
				val locale = LocalConfiguration.current.locales[0]
				if (t.due.isNotEmpty()) {
					val due = shortDate(t.due, model.today.toJavaLocalDate())
					// A completed task's date is past, so it gets no tone.
					val tone = (if (t.done == 0) dueTone(t, ZonedDateTime.now()).color() else Color.Unspecified)
					sign(due, if (tone.isSpecified) tone else Tokens.muted)
				}
				if (t.alarm > 0) {
					val whenDue = Instant.ofEpochMilli(t.alarm).atZone(ZoneId.systemDefault())
					sign("!" + whenDue.format((if (whenDue.toLocalDate().toString() == t.due)
						DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT) else DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT)).withLocale(locale)))
				}
				placeOf(t)?.let { meta(R.drawable.ic_map_pin, it.name.substringBefore(",")) }
				if (t.repeat.isNotEmpty()) meta(R.drawable.ic_repeat, repeatText(t))
				cardOf(t)?.let { meta(R.drawable.ic_link, hostOf(it.url)) }
				if (t.notes.isNotEmpty()) meta(R.drawable.ic_align_left)
				if (count.isNotEmpty() && fold == null) meta(R.drawable.ic_list_plus, count)
				// A subtask below its parent shares its project, which the parent already names.
				if (nested || depth > 0) Unit
				else if (project != null && model.view != View.ProjectView(t.p))
					sign("#" + project.name + if (t.section.isEmpty()) "" else " /${t.section}")
				// Below the open tasks it stands outside its section.
				else if (t.done != 0 && depth == 0 && t.section.isNotEmpty()) meta(R.drawable.ic_gallery_vertical, t.section)
				if (t.commentCount > 0) meta(R.drawable.ic_message_circle, t.commentCount.toString())
				if (t.fileCount > 0) meta(R.drawable.ic_paperclip, t.fileCount.toString())
				if (t.labels.isNotBlank()) sign(t.labels)
			}
		}
		if (fold != null) {
			val label = (if (folded) stringResource(R.string.ui_show_subtasks) else stringResource(R.string.ui_hide_subtasks)) + " ($count): " + t.title
			Row(Modifier.clip(CircleShape).clickable(role = Role.Button, onClick = fold).semantics { contentDescription = label }
				.heightIn(min = Tokens.s48).padding(horizontal = Tokens.s10), Arrangement.spacedBy(Tokens.s4), Alignment.CenterVertically) {
				Text(count, color = Tokens.muted, style = MaterialTheme.typography.bodySmall)
				// Like the web: down while they are shown, right while folded.
				Icon(painterResource(R.drawable.ic_chevron_right), null, Modifier.size(Tokens.s18).rotate(if (folded) 0f else 90f), tint = Tokens.muted)
			}
		}
		if (t.assigned != 0L) {
			val me = t.assigned == state.me.id
			Avatar(if (me) state.me.name else project?.people()?.find { it.id == t.assigned }?.name.orEmpty(), me)
		}
	}
}
