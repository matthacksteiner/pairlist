package app.pairlist.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.offset
import app.pairlist.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

// The quick-add sheet starts small and can be pulled up to the full height. [value] runs from 0 to 1 with the finger,
// and everything on the sheet follows it. A settling spring may leave that range for a moment.
@Stable
internal class Lift(private val scope: CoroutineScope, private val state: MutableState<Boolean>) {
	var value by mutableFloatStateOf(if (state.value) 1f else 0f)
	// How far the small sheet is pulled down, in px, on its way to being closed.
	var pull by mutableFloatStateOf(0f)
	val large get() = state.value
	// Heights in px, as last laid out.
	var low = 0
	var full = 0
	var height = 0
	// How much taller the scrolling part is than the room it has, negative when there is room left.
	var content = 0
	private var settling: Job? = null

	// Progress of one part, which comes in between [from] and [to] of the way.
	fun stage(from: Float, to: Float) = ((value - from) / (to - from)).coerceIn(0f, 1f)

	fun hold() { settling?.cancel() }

	fun drag(delta: Float) {
		if (pull > 0f || (value <= 0f && delta > 0f)) pull = (pull + delta).coerceAtLeast(0f)
		else value = (value - delta / (full - low).coerceAtLeast(1)).coerceIn(0f, 1f)
	}

	fun settle(large: Boolean, velocity: Float = 0f) {
		state.value = large
		settling?.cancel()
		settling = scope.launch {
			launch { animate(pull, 0f, animationSpec = spring(Tokens.sheetDamping, Tokens.sheetStiffness)) { v, _ -> pull = v.coerceAtLeast(0f) } }
			animate(value, if (large) 1f else 0f, -velocity / (full - low).coerceAtLeast(1), spring(Tokens.sheetDamping, Tokens.sheetStiffness)) { v, _ ->
				value = v
				// What was typed meanwhile changes the small height, so the way down ends at the new one.
				if (!large) (height + content).coerceIn(0, full).let { low = if (low == 0) it else low + ((it - low) * .35f).roundToInt() }
			}
		}
	}
}

@Composable
internal fun rememberLift(): Lift {
	val scope = rememberCoroutineScope()
	val large = rememberSaveable { mutableStateOf(false) }
	return remember { Lift(scope, large) }
}

// Fields and the scrolling part pass their drags on: the sheet moves first, and once it is up, they scroll.
private class Pulling(private val lift: Lift, private val drag: (Float) -> Unit, private val release: (Float) -> Unit) : NestedScrollConnection {
	private val between get() = lift.pull > 0f || (lift.value > 0f && lift.value < 1f)

	override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
		if (source != NestedScrollSource.UserInput || !(between || (available.y < 0 && lift.value < 1f))) return Offset.Zero
		drag(available.y)
		return Offset(0f, available.y)
	}

	override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
		if (source != NestedScrollSource.UserInput || available.y <= 0) return Offset.Zero
		drag(available.y)
		return Offset(0f, available.y)
	}

	override suspend fun onPreFling(available: Velocity): Velocity {
		if (!between) return Velocity.Zero
		release(available.y)
		return available
	}
}

// The height between small and full, and the drag that changes it. Pulled down from small it calls [close].
@Composable
internal fun Modifier.lifted(lift: Lift, enabled: Boolean, close: () -> Unit): Modifier {
	val haptics = LocalHapticFeedback.current
	val density = LocalDensity.current.density
	val leave by rememberUpdatedState(close)
	val active by rememberUpdatedState(enabled)
	val drag = { delta: Float ->
		if (active) {
			lift.hold()
			val before = lift.value > .5f
			lift.drag(delta)
			// Felt where letting go changes its mind.
			if (before != lift.value > .5f) haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
		}
	}
	val release = { velocity: Float ->
		val fast = 400 * density
		if (lift.pull > 56 * density || (lift.pull > 0f && velocity > fast)) {
			lift.settle(false)
			leave()
		} else lift.settle(if (velocity < -fast) true else if (velocity > fast) false else lift.value > .5f, velocity)
	}
	val pulling = remember { Pulling(lift, drag, release) }
	return offset { IntOffset(0, lift.pull.roundToInt()) }
		.nestedScroll(pulling)
		.draggable(rememberDraggableState(drag), Orientation.Vertical, enabled, onDragStarted = { lift.hold() }, onDragStopped = { release(it) })
		.layout { sheet, room ->
			lift.full = room.maxHeight
			val part = lift.value.coerceAtMost(1f)
			val height = if (part <= 0f) null else (lift.low + (lift.full - lift.low) * part).roundToInt().coerceIn(0, room.maxHeight)
			val placed = sheet.measure(if (height == null) room else room.copy(minHeight = height, maxHeight = height))
			if (height == null) lift.low = placed.height
			lift.height = placed.height
			layout(placed.width, placed.height) { placed.place(0, 0) }
		}
}

// Takes its room and fades in with [by], sliding up into place.
internal fun Modifier.grown(by: () -> Float) = graphicsLayer {
	alpha = by()
	clip = by() < 1f
}.layout { part, room ->
	val placed = part.measure(room)
	val shown = by()
	layout(placed.width, (placed.height * shown).roundToInt()) { placed.place(0, ((1 - shown) * Tokens.s12.toPx()).roundToInt()) }
}

// Makes room for the check circle in front.
internal fun Modifier.indented(by: () -> Float) = layout { part, room ->
	val start = ((Tokens.s24 + Tokens.s12).toPx() * by()).roundToInt()
	val placed = part.measure(room.offset(horizontal = -start))
	layout(placed.width + start, placed.height) { placed.placeRelative(start, 0) }
}

// The handle. It bends into an arrow that points down once the sheet is up.
@Composable
internal fun Grip(lift: Lift, modifier: Modifier) {
	val name = stringResource(if (lift.large) R.string.ui_sheet_smaller else R.string.ui_sheet_larger)
	val color = Tokens.check
	Box(modifier.size(Tokens.s56 + Tokens.s24, Tokens.s20).clip(RoundedCornerShape(Tokens.controlRadius))
		.clickable(role = Role.Button) { lift.settle(!lift.large) }.semantics { contentDescription = name }.drawBehind {
			val half = Tokens.s16.toPx()
			val bend = Tokens.s4.toPx() * lift.value
			val line = Path().apply {
				moveTo(center.x - half, center.y - bend / 2)
				lineTo(center.x, center.y + bend / 2)
				lineTo(center.x + half, center.y - bend / 2)
			}
			drawPath(line, color, style = Stroke(Tokens.s4.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
		})
}

// The check circle of the task being typed. It shows the priority like in the list.
@Composable
internal fun NewCheck(priority: Int, modifier: Modifier) {
	val ring by animateDpAsState(priorityRing(priority), spring(.5f, 500f), label = "ring")
	val color by animateColorAsState(priorityColor(priority), tween(Tokens.normal), label = "ring color")
	Box(modifier.size(Tokens.s24).border(ring.coerceAtLeast(Tokens.s1), color, CircleShape))
}

// Subtasks typed along with a new task, one per line. Empty lines do not count.
@Composable
internal fun NewSubtasks(lines: List<String>, enabled: Boolean, change: (List<String>) -> Unit) {
	// The line that gets the cursor once it is there.
	var next by remember { mutableIntStateOf(-1) }
	fun add(at: Int) {
		change(lines.take(at) + "" + lines.drop(at))
		next = at
	}
	val style = MaterialTheme.typography.bodyLarge
	Column(Modifier.fillMaxWidth()) {
		lines.forEachIndexed { i, text ->
			val focus = remember { FocusRequester() }
			val shown = remember { MutableTransitionState(false).apply { targetState = true } }
			LaunchedEffect(next) {
				if (next != i) return@LaunchedEffect
				focus.requestFocus()
				next = -1
			}
			AnimatedVisibility(shown, enter = fadeIn(tween(Tokens.normal)) + expandVertically(spring(Tokens.sheetDamping, Tokens.sheetStiffness))) {
				Row(Modifier.fillMaxWidth().heightIn(min = Tokens.s44), Arrangement.spacedBy(Tokens.s8), Alignment.CenterVertically) {
					Box(Modifier.size(Tokens.s20).border(Tokens.ring, Tokens.check, CircleShape))
					BasicTextField(text, { new -> change(lines.toMutableList().also { it[i] = new.replace('\n', ' ').take(300) }) }, Modifier.weight(1f).focusRequester(focus),
						enabled = enabled, singleLine = true, textStyle = style.copy(color = Tokens.ink), cursorBrush = SolidColor(Tokens.ink),
						keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
						keyboardActions = KeyboardActions(onNext = { if (text.isNotBlank()) add(i + 1) })) { field ->
						Box {
							if (text.isEmpty()) Text(stringResource(R.string.ui_subtask), color = Tokens.muted, style = style)
							field()
						}
					}
					Glyph(R.drawable.ic_x, stringResource(R.string.remove)) { change(lines.filterIndexed { at, _ -> at != i }) }
				}
			}
		}
		Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(Tokens.controlRadius)).clickable(enabled, role = Role.Button) {
			val empty = lines.indexOfFirst(String::isBlank)
			if (empty < 0) add(lines.size) else next = empty
		}.heightIn(min = Tokens.s44), Arrangement.spacedBy(Tokens.s8), Alignment.CenterVertically) {
			Icon(painterResource(R.drawable.ic_plus), null, Modifier.size(Tokens.s20), tint = Tokens.muted)
			Text(stringResource(R.string.add_subtask), color = Tokens.muted)
		}
	}
}
