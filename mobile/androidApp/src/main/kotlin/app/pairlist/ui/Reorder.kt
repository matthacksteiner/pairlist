package app.pairlist.ui

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import app.pairlist.DEEPEST
import app.pairlist.Drop
import app.pairlist.ListEntry
import app.pairlist.PairModel
import app.pairlist.R
import app.pairlist.Repo
import app.pairlist.behind
import app.pairlist.depths
import app.pairlist.planDrop
import app.pairlist.shared.State
import app.pairlist.shared.Task
import app.pairlist.shift
import app.pairlist.subtreeIds
import app.pairlist.taskPayload
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.sign

// Keys of the list's lines. Tasks use their id.
internal const val SECTION = "section:"
internal const val LINE = "line"
internal fun keyOf(entry: ListEntry): Any = entry.task?.id ?: (SECTION + entry.section)

// Drag state of the open list: holding a task lifts a copy of it that floats beside the finger, and the list
// shows a line where it would land. Moving sideways indents. The gesture lives on the list, so a row that scrolls away cannot end it.
internal class Drag {
	// The lifted task, from pick-up until it has glided into its place.
	var source by mutableStateOf<Task?>(null)
	// The task and its subtasks, which stay hidden until it has landed.
	private var block: Set<Long> = emptySet()
	// Finger still down. Meanwhile the list shows [entries] and the line instead of the live tasks.
	var active by mutableStateOf(false)
	// What the list shows, kept by the list itself while nothing is dragged.
	var rows: List<ListEntry> = emptyList()
	// The same without the lifted task and its subtasks, frozen so a refresh cannot change the plan underneath the finger.
	var entries: List<ListEntry> = emptyList()
	// The gap the line stands in, and its indentation.
	var index by mutableIntStateOf(0)
	var depth by mutableIntStateOf(0)
	private var home = 0
	private var homeDepth = 0
	// The indentation the finger asked for. The neighbours may allow less, but only for as long as the line is between them.
	private var wanted = 0
	// How deep a project may go, which depends on the levels below it.
	var limit: ((Long) -> Int)? = null
	private var deepest = DEEPEST
	// Held by its handle, which is at the edge already.
	private var pulled = false

	private var x by mutableFloatStateOf(0f)
	var y by mutableFloatStateOf(0f)
	private var downX = 0f
	private var downY = 0f
	// Where the finger last changed the depth or turned around.
	private var stepX = 0f
	private var turnY = 0f
	// -1 up, 1 down, 0 until the finger has really moved.
	var direction = 0f
	// The lifted row at pick-up.
	private var top = 0f
	private var height = 0f
	// 1 while lifted: 0 to 1 on pick-up, back to 0 on release.
	var lift by mutableFloatStateOf(0f)
	private var lifting: Job? = null
	// Where the copy was on release, and how far it was lifted by then.
	private var anchorX = 0f
	private var anchorY = 0f
	private var released = 1f

	// Order, sections and parent the user just set, shown until the server answer replaces them.
	var optimistic by mutableStateOf<Map<Long, Int>>(emptyMap())
	var sections by mutableStateOf<Map<Long, String>>(emptyMap())
	var parents by mutableStateOf<Map<Long, Long>>(emptyMap())
	var busy by mutableStateOf(false)
	var list: LazyListState? = null
	var haptic: HapticFeedback? = null
	var density = Density(1f)

	private val unit get() = with(density) { Tokens.indent.toPx() }

	// The task's own row waits for the copy to arrive, its subtasks fade in meanwhile. Read in the layer phase.
	fun alpha(id: Long): Float = when {
		source == null || id !in block -> 1f
		id == source?.id -> 0f
		else -> 1f - lift
	}

	fun preview(state: State): State =
		if (optimistic.isEmpty() && sections.isEmpty() && parents.isEmpty()) state
		else state.copy(tasks = state.tasks.map { t ->
			t.copy(pos = optimistic[t.id] ?: t.pos, section = sections[t.id] ?: t.section, parent = parents[t.id] ?: t.parent)
		})

	fun settled() {
		optimistic = emptyMap()
		sections = emptyMap()
		parents = emptyMap()
	}

	// The copy sits beside the finger and a third of its height above it, so the line stays visible. Both are read in the layer phase,
	// so a moving finger does not recompose.
	fun cardX(): Float {
		if (active) return homeDepth * unit + x - downX + with(density) { Tokens.s64.toPx() } * lift
		val place = depth * unit
		return place + (anchorX - place) * lift / released
	}

	fun cardY(): Float {
		if (active) return top + y - downY - height / 3 * lift
		val place = placeY()
		return place + (anchorY - place) * lift / released
	}

	// Top of the task's place in the list. A place outside the window counts as just past the nearer edge.
	private fun placeY(): Float {
		val list = list ?: return 0f
		val info = list.layoutInfo
		val row = info.visibleItemsInfo.firstOrNull { it.key == source?.id } ?: info.visibleItemsInfo.firstOrNull { it.key == LINE }
		if (row != null) return row.offset.toFloat()
		val at = rows.indexOfFirst { it.task?.id == source?.id }
		return if (at in 0 until list.firstVisibleItemIndex) -height else info.viewportSize.height.toFloat()
	}

	fun begin(id: Long, at: Offset, scope: CoroutineScope, animated: Boolean, pulled: Boolean): Boolean {
		val from = rows.indexOfFirst { it.task?.id == id }
		val item = list?.layoutInfo?.visibleItemsInfo?.firstOrNull { it.key == id }
		if (from < 0 || item == null) return false
		this.pulled = pulled
		deepest = limit?.invoke(id) ?: DEEPEST
		block = subtreeIds(rows.mapNotNull { it.task }, id)
		entries = rows.filter { it.task == null || it.task.id !in block }
		home = from
		homeDepth = rows[from].depth
		index = home
		depth = homeDepth
		wanted = homeDepth
		top = item.offset.toFloat()
		height = item.size.toFloat()
		x = at.x
		y = at.y
		downX = x
		downY = y
		stepX = x
		turnY = y
		direction = 0f
		source = rows[from].task
		active = true
		lift = if (animated) 0f else 1f
		if (animated) lifting = scope.launch { animate(0f, 1f, animationSpec = tween(Tokens.shift, easing = Tokens.ease)) { v, _ -> lift = v } }
		return true
	}

	fun move(to: Offset, slop: Float) {
		x = to.x
		y = to.y
		if (abs(y - turnY) > slop) {
			direction = sign(y - turnY)
			turnY = y
		}
		update()
		val width = list?.layoutInfo?.viewportSize?.width ?: return
		val steps = ((x - stepX) / unit).toInt()
		val edge = if (pulled) unit / 4 else unit
		when {
			steps != 0 -> indent(steps)
			// No room left to pull further.
			x < edge -> indent(-1)
			x > width - edge -> indent(1)
		}
	}

	private fun indent(steps: Int) {
		stepX = x
		val next = (depth + steps).coerceIn(depths(entries, index, deepest))
		wanted = next
		if (next == depth) return
		depth = next
		haptic?.performHapticFeedback(HapticFeedbackType.SegmentTick)
	}

	// The middle of the line under the finger decides between the gap above and below it.
	fun update() {
		val list = list ?: return
		val items = list.layoutInfo.visibleItemsInfo
		val item = items.firstOrNull { y < it.offset + it.size } ?: items.lastOrNull { it.key != LINE } ?: return
		val at = entries.indexOfFirst { keyOf(it) == item.key }
		if (at < 0) return
		val next = if (y < item.offset + item.size / 2f) at else at + 1
		// Only with the finger's direction, or the list closing the gap at pick-up would already move the line.
		if (next == index || sign((next - index).toFloat()) != direction) return
		val range = depths(entries, next, deepest)
		// No place here for a project with that many levels below it.
		if (limit != null && range.first > deepest) return
		// A list anchors on the first visible key, so a moving line would drag the viewport along. Keep the viewport still.
		list.requestScrollToItem(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset)
		index = next
		depth = wanted.coerceIn(range)
		stepX = x
		haptic?.performHapticFeedback(HapticFeedbackType.SegmentTick)
	}

	// Null while the task would stay where it is.
	fun plan(): Drop? = source?.takeIf { index != home || depth != homeDepth }?.let { planDrop(entries, it, index, depth) }

	// Pointer lifted: the list shows the tasks again and the copy glides from where it was held into its place.
	fun land(scope: CoroutineScope, animated: Boolean, dropped: Boolean) {
		anchorX = cardX()
		anchorY = cardY()
		lifting?.cancel()
		released = lift.coerceAtLeast(.01f)
		if (!dropped) depth = homeDepth
		active = false
		// On every completion, also when the scope dies with its view mid-glide; otherwise the list stays in drag mode for good.
		scope.launch {
			if (animated) animate(lift, 0f, animationSpec = tween(Tokens.shift, easing = Tokens.ease)) { v, _ -> lift = v }
		}.invokeOnCompletion {
			lift = 0f
			source = null
		}
	}
}

// The drop indicator: a thin line that starts with a dot, in the accent color, indented like the task would be.
@Composable
internal fun DropLine(drag: Drag, modifier: Modifier) {
	// Bright accents disappear on white; there the theme's dark counterpart takes over.
	val accent = Tokens.accent
	val color = if (!LocalDark.current && accent.luminance() > .5f) Tokens.brand else accent
	val start by animateDpAsState(Tokens.s20 + Tokens.indent * drag.depth, tween(Tokens.fast, easing = Tokens.ease))
	Box(modifier.fillMaxWidth().height(Tokens.s12).graphicsLayer { alpha = drag.lift }.drawBehind {
		val left = start.toPx()
		val middle = size.height / 2
		drawLine(color, Offset(left + middle, middle), Offset(size.width, middle), Tokens.s2.toPx())
		drawCircle(color, middle, Offset(left + middle, middle))
	})
}

// Sends the moved task's new siblings, after its section and parent when those change.
@Composable
internal fun reorderer(drag: Drag, model: PairModel, message: (String) -> Unit): (Drop, Long) -> Boolean {
	val context = LocalContext.current.applicationContext
	val syncFirst = stringResource(R.string.error_sync_first)
	return move@{ drop, id ->
		val state = Repo.state.value
		val owner = state?.me?.id
		val task = state?.tasks?.firstOrNull { it.id == id }
		// The list does not show the subtasks of a folded task, so the new one goes behind them.
		val unfold = task != null && drop.parent != task.parent && drop.parent in Repo.settings.value.foldedTasks()
		val next = if (unfold) behind(state.tasks, drop.parent, id) else drop.ids
		if (owner == null || task == null || drag.busy || id !in next) return@move false
		if (drop.parent < 0 || next.any { it <= 0 }) {
			message(syncFirst)
			return@move false
		}
		val section = drop.section != task.section
		// A list anchors on the first visible key, so the moved row would drag the viewport along. Keep the viewport still.
		val list = drag.list
		val index = list?.firstVisibleItemIndex ?: 0
		val offset = list?.firstVisibleItemScrollOffset ?: 0
		drag.optimistic = next.withIndex().associate { it.value to it.index }
		// Subtasks follow their parent into the new section.
		if (section) drag.sections = subtreeIds(state.tasks, id).associateWith { drop.section }
		drag.parents = mapOf(id to drop.parent)
		list?.requestScrollToItem(index, offset)
		drag.busy = true
		// In the ViewModel scope: opening a task right after the drop must not cancel the request.
		model.viewModelScope.launch {
			try {
				if (unfold) Repo.setTaskFolded(drop.parent, false)
				if (section || drop.parent != task.parent)
					Repo.write("save", taskPayload(task.copy(section = drop.section, parent = drop.parent)))
				Repo.online("order", buildJsonObject {
					put("accountId", owner)
					put("ids", JsonArray(next.map { JsonPrimitive(it) }))
				})
			} catch (e: CancellationException) {
				throw e
			} catch (e: Exception) {
				message(errorText(context, e.message ?: "Request failed"))
			} finally {
				try {
					Repo.refresh()
				} catch (e: CancellationException) {
					throw e
				} catch (_: Exception) {
					// The next poll catches up; a failed refresh must not crash the app.
				} finally {
					drag.settled()
					drag.busy = false
				}
			}
		}
		true
	}
}

// Holding a task anywhere lifts it; a tap still opens it and a swipe still scrolls. A [handle] at the end of the rows, this wide, lifts at once.
@Composable
internal fun Modifier.reorderable(drag: Drag, list: LazyListState, blocked: (Long) -> String?, message: (String) -> Unit,
	handle: Dp = 0.dp, move: (Drop, Long) -> Boolean): Modifier {
	val latest by rememberUpdatedState(move)
	val reason by rememberUpdatedState(blocked)
	val tell by rememberUpdatedState(message)
	val scope = rememberCoroutineScope()
	val context = LocalContext.current
	drag.haptic = LocalHapticFeedback.current
	drag.density = LocalDensity.current
	return pointerInput(Unit) {
		awaitEachGesture {
			val down = awaitFirstDown(requireUnconsumed = false)
			if (drag.busy || drag.source != null) return@awaitEachGesture
			val pulled = down.position.x > size.width - handle.toPx()
			val press = if (pulled) down else awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
			val at = press.position
			val id = list.layoutInfo.visibleItemsInfo.firstOrNull { at.y >= it.offset && at.y < it.offset + it.size }?.key as? Long
				?: return@awaitEachGesture
			val why = reason(id)
			if (why != null) tell(why)
			else if (!drag.begin(id, at, scope, animationsOn(context), pulled)) return@awaitEachGesture
			else drag.haptic?.performHapticFeedback(HapticFeedbackType.LongPress)
			var dropped = false
			try {
				while (true) {
					// Taken before the rows see it, so letting go neither opens the task nor scrolls the list.
					val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
					// An up that someone else already consumed is a system cancel, not a drop.
					val cancelled = !change.pressed && change.isConsumed
					change.consume()
					if (cancelled) break
					if (why == null) drag.move(change.position, viewConfiguration.touchSlop)
					if (!change.pressed) {
						dropped = true
						break
					}
				}
			} finally {
				// Also runs when the gesture coroutine is cancelled mid-drag, so DragScroll stops and the row glides home.
				if (why == null) {
					val plan = if (dropped) drag.plan() else null
					val sent = plan != null && latest(plan, id)
					if (sent) drag.haptic?.performHapticFeedback(HapticFeedbackType.Confirm)
					drag.land(scope, animationsOn(context), sent)
				}
			}
		}
	}
}

// Within an edge zone the list scrolls, faster the closer the finger is to the edge, as long as the finger moves that way.
@Composable
internal fun DragScroll(drag: Drag, list: LazyListState) {
	val density = LocalDensity.current
	val zone = with(density) { Tokens.s64.toPx() }
	val fastest = with(density) { Tokens.s20.toPx() }
	LaunchedEffect(drag.active) {
		if (!drag.active) return@LaunchedEffect
		while (isActive) {
			withFrameNanos { }
			val height = list.layoutInfo.viewportSize.height.toFloat()
			val edge = minOf(zone, height / 4)
			val distance = minOf(drag.y, height - drag.y)
			val way = if (drag.y < height / 2) -1f else 1f
			if (distance < edge && drag.direction == way) {
				list.scrollBy(way * minOf(fastest, ceil((edge - distance) / 3)))
				drag.update()
			}
		}
	}
}

// Screen readers cannot hold and drag, so they get the two steps as actions.
@Composable
internal fun Modifier.movable(task: Task, siblings: List<Long>, message: (String) -> Unit, move: (Drop, Long) -> Boolean): Modifier {
	val up = stringResource(R.string.ui_move_up)
	val down = stringResource(R.string.ui_move_down)
	val resources = LocalResources.current
	if (siblings.isEmpty() || task.id <= 0) return this
	val from = siblings.indexOf(task.id)
	// Without the line to look at, the new position is said out loud.
	fun step(to: Int): Boolean {
		val next = shift(siblings, task.id, to) ?: return false
		return move(Drop(next, task.section, task.parent), task.id).also { if (it) message(resources.getString(R.string.position, to + 1, next.size)) }
	}
	return semantics {
		customActions = listOf(CustomAccessibilityAction(up) { step(from - 1) }, CustomAccessibilityAction(down) { step(from + 1) })
	}
}

// What makes a row the lifted copy.
@Composable
internal fun Modifier.lifted(drag: Drag): Modifier {
	// Lighter than the list in dark, where a shadow alone does not show.
	val raised = if (LocalDark.current) Tokens.ink.copy(alpha = .08f).compositeOver(Tokens.surface) else Tokens.bg
	val raise = with(LocalDensity.current) { Tokens.s8.toPx() }
	return this
		// Nothing under the card may react while it is held.
		.pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() } } }
		.clearAndSetSemantics {}
		.graphicsLayer {
			translationX = drag.cardX()
			translationY = drag.cardY()
			shadowElevation = raise * drag.lift
			shape = RoundedCornerShape(Tokens.s8)
			clip = true
		}.drawBehind { drawRect(raised, alpha = drag.lift) }
}

// The lifted copy. The list keeps the task's own row, so the copy never depends on it being composed.
@Composable
internal fun DragCard(task: Task, state: State, model: PairModel, message: (String) -> Unit, drag: Drag) {
	TaskRow(Modifier.lifted(drag), task, 0, state, model, {}, message, divider = false)
}
