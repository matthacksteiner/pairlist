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
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewModelScope
import app.pairlist.PairModel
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
	var after by mutableStateOf(false)
	var y by mutableFloatStateOf(0f)
	// Order the user just set, shown until the server answer replaces it.
	var optimistic by mutableStateOf<Map<Long, Int>>(emptyMap())
	var busy by mutableStateOf(false)
	var groups: Map<Long, List<Long>> = emptyMap()
	val grips = mutableMapOf<Long, Rect>()
	var origin = Offset.Zero
	var list: LazyListState? = null

	// Row under the pointer, if it belongs to the same sibling group as the dragged one.
	fun mark(list: LazyListState) {
		val id = source ?: return
		val ids = groups[id] ?: return
		val item = list.layoutInfo.visibleItemsInfo.firstOrNull { y >= it.offset && y < it.offset + it.size }
		val key = item?.key as? Long
		if (item == null || key == null || key == id || key !in ids) {
			target = null
			return
		}
		target = key
		after = y > item.offset + item.size / 2f
	}
}

@Composable
internal fun reorderer(drag: Drag, model: PairModel, message: (String) -> Unit): (List<Long>, Long, Int) -> Boolean {
	val context = LocalContext.current.applicationContext
	val syncFirst = stringResource(R.string.error_sync_first)
	return move@{ ids, id, to ->
		val owner = Repo.state.value?.me?.id
		val from = ids.indexOf(id)
		if (owner == null || drag.busy || from < 0 || to == from || to !in ids.indices) return@move false
		if (ids.any { it <= 0 }) {
			message(syncFirst)
			return@move false
		}
		val next = ids.toMutableList()
		next.add(to, next.removeAt(from))
		// A list anchors on the first visible key, so the moved row would drag the viewport along. Keep the viewport still.
		val list = drag.list
		val index = list?.firstVisibleItemIndex ?: 0
		val offset = list?.firstVisibleItemScrollOffset ?: 0
		drag.optimistic = next.withIndex().associate { it.value to it.index }
		list?.requestScrollToItem(index, offset)
		drag.busy = true
		message("Position ${to + 1} / ${ids.size}")
		// In the ViewModel scope: opening a task right after the drop must not cancel the request.
		model.viewModelScope.launch {
			try {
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
					drag.busy = false
				}
			}
		}
		true
	}
}

// Press on a grip starts the drag at once, like the web's pointerdown. The rest of the row keeps scrolling normally.
@Composable
internal fun Modifier.reorderable(drag: Drag, list: LazyListState, move: (List<Long>, Long, Int) -> Boolean): Modifier {
	val latest by rememberUpdatedState(move)
	return onGloballyPositioned { drag.origin = it.positionInWindow() }.pointerInput(Unit) {
		awaitEachGesture {
			val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
			if (drag.busy) return@awaitEachGesture
			val window = down.position + drag.origin
			val id = drag.grips.entries.firstOrNull { it.value.contains(window) }?.key ?: return@awaitEachGesture
			if (drag.groups[id] == null) return@awaitEachGesture
			down.consume()
			drag.source = id
			drag.y = down.position.y
			drag.mark(list)
			var dropped = false
			var drop: Triple<Long, Long, Boolean>? = null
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
				val target = if (dropped) drag.target else null
				val after = drag.after
				drag.source = null
				drag.target = null
				drop = target?.let { Triple(id, it, after) }
			}
			val ids = drag.groups[id]
			val (_, target, after) = drop ?: return@awaitEachGesture
			if (ids != null) {
				val from = ids.indexOf(id)
				val index = ids.indexOf(target)
				latest(ids, id, index + (if (after) 1 else 0) - (if (from < index) 1 else 0))
			}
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
internal fun Reorder(task: Task, siblings: List<Long>, drag: Drag, move: (List<Long>, Long, Int) -> Boolean) {
	val id = task.id
	val from = siblings.indexOf(id)
	val up = tr("Nach oben", "Move up")
	val down = tr("Nach unten", "Move down")
	DisposableEffect(id) { onDispose { drag.grips.remove(id) } }
	Box(Modifier.size(Tokens.s48).onGloballyPositioned { drag.grips[id] = it.boundsInWindow() }
		.semantics(mergeDescendants = true) {
			customActions = listOf(CustomAccessibilityAction(up) { move(siblings, id, from - 1) },
				CustomAccessibilityAction(down) { move(siblings, id, from + 1) })
		}, contentAlignment = Alignment.Center) {
		Icon(painterResource(R.drawable.ic_grip_vertical), stringResource(R.string.reorder),
			tint = if (drag.source == id) Tokens.partner else Tokens.muted)
	}
}
