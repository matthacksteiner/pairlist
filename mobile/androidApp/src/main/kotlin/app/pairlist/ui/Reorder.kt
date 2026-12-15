package app.pairlist.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewModelScope
import app.pairlist.Drop
import app.pairlist.PairModel
import app.pairlist.planDrop
import app.pairlist.sectionPayload
import app.pairlist.shift
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import app.pairlist.R
import app.pairlist.Repo
import app.pairlist.shared.Task
import kotlinx.coroutines.isActive
import kotlinx.serialization.json.*
import kotlin.math.ceil

// Drag state of the open list. The gesture lives on the list, not on a row, so scrolling the row out of the window cannot end it.
internal class Drag {
	var source by mutableStateOf<Long?>(null)
	var target by mutableStateOf<Long?>(null)
	// Section header under the pointer; a drop there puts the task on top of that section.
	var header by mutableStateOf<String?>(null)
	var after by mutableStateOf(false)
	var drop: Drop? = null
	var y by mutableFloatStateOf(0f)
	// Order and sections the user just set, shown until the server answer replaces them.
	var optimistic by mutableStateOf<Map<Long, Int>>(emptyMap())
	var sections by mutableStateOf<Map<Long, String>>(emptyMap())
	var busy by mutableStateOf(false)
	// Tasks of the open list in shown order, empty while dragging is off.
	var tasks: List<Task> = emptyList()
	val grips = mutableMapOf<Long, Rect>()
	var origin = Offset.Zero
	var list: LazyListState? = null
	var haptic: HapticFeedback? = null

	// Row or section header under the pointer, if dropping there would move the dragged task.
	fun mark(list: LazyListState) {
		val before = Triple(target, header, after)
		find(list)
		// A tick each time the drop spot moves, like a detent under the finger.
		if (drop != null && Triple(target, header, after) != before) haptic?.performHapticFeedback(HapticFeedbackType.SegmentTick)
	}

	private fun find(list: LazyListState) {
		target = null
		header = null
		drop = null
		val dragged = tasks.firstOrNull { it.id == source } ?: return
		val item = list.layoutInfo.visibleItemsInfo.firstOrNull { y >= it.offset && y < it.offset + it.size } ?: return
		val row = (item.key as? Long)?.let { key -> tasks.firstOrNull { it.id == key } }
		val section = (item.key as? String)?.takeIf { it.startsWith(SECTION) }?.removePrefix(SECTION)
		val below = row == null || y > item.offset + item.size / 2f
		drop = when {
			row != null -> planDrop(tasks, dragged, row, null, below)
			section != null -> planDrop(tasks, dragged, null, section, true)
			else -> null
		} ?: return
		after = below
		target = row?.id
		header = if (row == null) section else null
	}
}

// List key prefix of a section header, so a drag can drop onto it.
internal const val SECTION = "section:"


@Composable
// Takes the new order of the moved task's group and, when it changes, its new section.
internal fun reorderer(drag: Drag, model: PairModel, message: (String) -> Unit): (List<Long>, Long, String?) -> Boolean {
	val context = LocalContext.current.applicationContext
	val syncFirst = stringResource(R.string.error_sync_first)
	return move@{ next, id, section ->
		val state = Repo.state.value
		val owner = state?.me?.id
		val task = state?.tasks?.firstOrNull { it.id == id }
		if (owner == null || task == null || drag.busy || id !in next) return@move false
		if (next.any { it <= 0 }) {
			message(syncFirst)
			return@move false
		}
		val moved = section?.takeIf { it != task.section }
		// A list anchors on the first visible key, so the moved row would drag the viewport along. Keep the viewport still.
		val list = drag.list
		val index = list?.firstVisibleItemIndex ?: 0
		val offset = list?.firstVisibleItemScrollOffset ?: 0
		drag.optimistic = next.withIndex().associate { it.value to it.index }
		if (moved != null) {
			// Subtasks follow their parent into the new section.
			val tree = mutableSetOf(id)
			while (tree.addAll(state.tasks.filter { it.parent in tree }.map { it.id })) Unit
			drag.sections = tree.associateWith { moved }
		}
		list?.requestScrollToItem(index, offset)
		drag.busy = true
		message("Position ${next.indexOf(id) + 1} / ${next.size}")
		// In the ViewModel scope: opening a task right after the drop must not cancel the request.
		model.viewModelScope.launch {
			try {
				if (moved != null) Repo.write("save", sectionPayload(task, moved))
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
					drag.optimistic = emptyMap()
					drag.sections = emptyMap()
					drag.busy = false
				}
			}
		}
		true
	}
}

// Press on a grip starts the drag at once, like the web's pointerdown. The rest of the row keeps scrolling normally.
@Composable
internal fun Modifier.reorderable(drag: Drag, list: LazyListState, move: (List<Long>, Long, String?) -> Boolean): Modifier {
	val latest by rememberUpdatedState(move)
	drag.haptic = LocalHapticFeedback.current
	return onGloballyPositioned { drag.origin = it.positionInWindow() }.pointerInput(Unit) {
		awaitEachGesture {
			val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
			if (drag.busy) return@awaitEachGesture
			val window = down.position + drag.origin
			val id = drag.grips.entries.firstOrNull { it.value.contains(window) }?.key ?: return@awaitEachGesture
			if (drag.tasks.none { it.id == id }) return@awaitEachGesture
			down.consume()
			drag.source = id
			drag.y = down.position.y
			drag.haptic?.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
			drag.mark(list)
			var dropped = false
			var drop: Drop? = null
			try {
				while (true) {
					val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
					// An up that someone else already consumed is a system cancel, not a drop.
					val cancelled = !change.pressed && change.isConsumed
					change.consume()
					if (cancelled) break
					drag.y = change.position.y
					drag.mark(list)
					if (!change.pressed) {
						dropped = true
						break
					}
				}
			} finally {
				// Also runs when the gesture coroutine is cancelled mid-drag, so DragScroll stops.
				if (dropped) drop = drag.drop
				drag.source = null
				drag.target = null
				drag.header = null
				drag.drop = null
			}
			val plan = drop ?: return@awaitEachGesture
			if (latest(plan.ids, id, plan.section)) drag.haptic?.performHapticFeedback(HapticFeedbackType.Confirm)
		}
	}
}

// Web autoscroll: within an edge zone the list scrolls, faster the closer the finger is to the edge.
@Composable
internal fun DragScroll(drag: Drag, list: LazyListState) {
	val density = LocalDensity.current
	val zone = with(density) { Tokens.s64.toPx() }
	val fastest = with(density) { Tokens.s20.toPx() }
	LaunchedEffect(drag.source != null) {
		if (drag.source == null) return@LaunchedEffect
		while (isActive) {
			withFrameNanos { }
			val height = list.layoutInfo.viewportSize.height.toFloat()
			val edge = minOf(zone, height / 4)
			val distance = minOf(drag.y, height - drag.y)
			if (distance < edge) {
				val speed = minOf(fastest, ceil((edge - distance) / 3))
				list.scrollBy(if (drag.y < height / 2) -speed else speed)
				drag.mark(list)
			}
		}
	}
}

@Composable
internal fun Reorder(task: Task, siblings: List<Long>, drag: Drag, move: (List<Long>, Long, String?) -> Boolean) {
	val id = task.id
	val from = siblings.indexOf(id)
	val up = tr("Nach oben", "Move up")
	val down = tr("Nach unten", "Move down")
	DisposableEffect(id) { onDispose { drag.grips.remove(id) } }
	Box(Modifier.size(Tokens.s48).onGloballyPositioned { drag.grips[id] = it.boundsInWindow() }
		.semantics(mergeDescendants = true) {
			customActions = listOf(CustomAccessibilityAction(up) { shift(siblings, id, from - 1)?.let { move(it, id, null) } ?: false },
				CustomAccessibilityAction(down) { shift(siblings, id, from + 1)?.let { move(it, id, null) } ?: false })
		}, contentAlignment = Alignment.Center) {
		Icon(painterResource(R.drawable.ic_grip_vertical), stringResource(R.string.reorder),
			tint = if (drag.source == id) Tokens.partner else Tokens.muted)
	}
}
