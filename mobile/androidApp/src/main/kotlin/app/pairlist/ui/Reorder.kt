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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewModelScope
import app.pairlist.Drop
import app.pairlist.PairModel
import app.pairlist.canDrop
import app.pairlist.isAfter
import app.pairlist.planDrop
import app.pairlist.siblingOf
import app.pairlist.subtreeIds
import app.pairlist.shift
import app.pairlist.taskPayload
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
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
// While dragging, the list itself shows the order the drop would give (optimistic/sections), so the other rows make room live.
internal class Drag {
	// The lifted task, from pick-up until it has glided into its slot. Its subtasks travel with it (block).
	var source by mutableStateOf<Long?>(null)
	// Finger still down.
	var active by mutableStateOf(false)
	var block: Set<Long> = emptySet()
	// Section the task came from; only another section's header is highlighted.
	var from = ""
	// Where a drop would put the task, null while it would stay put.
	var plan by mutableStateOf<Drop?>(null)
	var y by mutableFloatStateOf(0f)
	// Finger position inside the lifted row, and the card's top at release.
	private var grab = 0f
	private var anchor = 0f
	// The block's area at pick-up and how far the list has scrolled since, for "back where it was".
	private var origTop = 0f
	private var origBottom = 0f
	var scrolled = 0f
	// Measured by the card that follows the finger: its height and where each row sits in it.
	var blockHeight by mutableFloatStateOf(0f)
	val rowTop = mutableMapOf<Long, Float>()
	// Keys of the list in order, to tell whether a row that is not composed lies above or below the window.
	var keys: List<Any> = emptyList()
	// 1 while lifted, glides to 0 on release.
	var lift by mutableFloatStateOf(0f)
	// Order and sections the user just set, shown until the server answer replaces them.
	var optimistic by mutableStateOf<Map<Long, Int>>(emptyMap())
	var sections by mutableStateOf<Map<Long, String>>(emptyMap())
	var busy by mutableStateOf(false)
	// Tasks of the open list in their original order, frozen while a drag runs so a refresh cannot change the plan underneath it.
	var tasks: List<Task> = emptyList()
	// Asked in the list's own coordinates when a finger lands, so no window offset can creep in.
	val grips = mutableMapOf<Long, LayoutCoordinates>()
	var coords: LayoutCoordinates? = null
	var list: LazyListState? = null
	var haptic: HapticFeedback? = null

	fun inBlock(id: Long) = source != null && id in block

	private fun inBlockKey(key: Any?) = (key as? Long)?.let { it in block } == true

	// Top of the block's slot in list coordinates. A slot outside the window counts as just past the nearer edge.
	fun slotTop(): Float {
		val list = list ?: return 0f
		val info = list.layoutInfo
		val row = info.visibleItemsInfo.firstOrNull { inBlockKey(it.key) }
		val top = row?.let { rowTop[it.key as Long] ?: if (it.key == source) 0f else null }
		if (row != null && top != null) return row.offset - top
		val index = keys.indexOfFirst { inBlockKey(it) }
		return if (index in 0 until list.firstVisibleItemIndex) -blockHeight else info.viewportSize.height.toFloat()
	}

	// Where the card is: held by the finger, gliding to its slot after release. Read in the layer phase, so a moving finger does not recompose.
	fun cardTop(): Float {
		val slot = slotTop()
		return slot + ((if (active) y - grab else anchor) - slot) * lift
	}

	fun measured(height: Float) {
		blockHeight = height
		if (active) origBottom = origTop + height
	}

	fun begin(id: Long, at: Float, list: LazyListState) {
		val dragged = tasks.first { it.id == id }
		block = mutableSetOf(id).also { while (it.addAll(tasks.filter { t -> t.parent in it }.map { t -> t.id })) Unit }
		from = dragged.section
		val rows = list.layoutInfo.visibleItemsInfo.filter { inBlockKey(it.key) }
		val first = rows.firstOrNull { it.key == id }
		grab = at - (first?.offset ?: at.toInt())
		origTop = (first?.offset ?: at.toInt()).toFloat()
		origBottom = rows.maxOfOrNull { it.offset + it.size }?.toFloat() ?: origTop
		scrolled = 0f
		blockHeight = 0f
		rowTop.clear()
		y = at
		plan = null
		lift = 1f
		source = id
		active = true
	}

	// Pointer lifted: keep the row where the finger held it, then let it glide into its slot (or back, if the plan was dropped).
	fun land(scope: CoroutineScope, animated: Boolean) {
		anchor = y - grab
		active = false
		// On every completion, also when the scope dies with its view mid-glide; otherwise the list stays in drag mode for good.
		scope.launch {
			if (animated) animate(1f, 0f, animationSpec = tween(Tokens.shift, easing = Tokens.ease)) { v, _ -> lift = v }
		}.invokeOnCompletion {
			lift = 0f
			source = null
			// A drop that was not sent leaves no preview behind; a sent one is cleared when the server answered.
			if (!busy) {
				optimistic = emptyMap()
				sections = emptyMap()
			}
		}
	}

	// Row or section header under the pointer decides the plan.
	fun update(list: LazyListState) {
		val dragged = tasks.firstOrNull { it.id == source } ?: return
		// Back over the block's original area: no change, whatever the reordered list shows there now.
		if (y >= origTop - scrolled && y < origBottom - scrolled) return show(null, dragged)
		val items = list.layoutInfo.visibleItemsInfo
		val item = items.firstOrNull { y >= it.offset && y < it.offset + it.size } ?: return
		val row = (item.key as? Long)?.let { key -> tasks.firstOrNull { it.id == key } }
		val section = (item.key as? String)?.takeIf { it.startsWith(SECTION) }?.removePrefix(SECTION)
		val target: Task?
		val after: Boolean
		when {
			row != null -> {
				// The lifted block itself keeps the current target.
				if (row.id in block) return
				// Any row of another task's subtree counts for that task, judged by the middle of its visible rows.
				target = siblingOf(tasks, dragged, row) ?: return
				val ids = subtreeIds(tasks, target.id)
				val rows = items.filter { (it.key as? Long)?.let { k -> k in ids } == true }
				after = isAfter(y, rows.minOf { it.offset }.toFloat(), rows.maxOf { it.offset + it.size }.toFloat())
			}
			section != null -> {
				target = null
				after = false
			}
			else -> return
		}
		val header = if (target == null) section else null
		val next = planDrop(tasks, dragged, target, header, after)
		// Unchanged resets to the original order, a spot that is not allowed keeps the last valid one.
		if (next == null && !canDrop(dragged, target, header)) return
		show(next, dragged)
	}

	fun show(next: Drop?, dragged: Task? = tasks.firstOrNull { it.id == source }) {
		if (next == plan) return
		plan = next
		haptic?.performHapticFeedback(HapticFeedbackType.SegmentTick)
		// A list anchors on the first visible key, so a moving row would drag the viewport along. Keep the viewport still.
		val list = list
		val index = list?.firstVisibleItemIndex ?: 0
		val offset = list?.firstVisibleItemScrollOffset ?: 0
		optimistic = next?.ids?.withIndex()?.associate { it.value to it.index }.orEmpty()
		sections = if (next != null && next.section != dragged?.section) block.associateWith { next.section } else emptyMap()
		list?.requestScrollToItem(index, offset)
	}
}

// The tinted slot behind the lifted rows. It belongs to the list, not to a row, so it stays under every row of a block.
@Composable
internal fun Modifier.slot(drag: Drag): Modifier {
	val tint = Tokens.partner.copy(alpha = .16f)
	val density = LocalDensity.current
	val inset = with(density) { Tokens.s8.toPx() }
	val pad = with(density) { Tokens.s2.toPx() }
	val radius = with(density) { Tokens.rowRadius.toPx() }
	return drawBehind {
		if (drag.source == null) return@drawBehind
		val top = drag.slotTop() + pad
		drawRoundRect(tint, Offset(inset, top), Size(size.width - 2 * inset, (drag.blockHeight - 2 * pad).coerceAtLeast(0f)), CornerRadius(radius))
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
				if (moved != null) Repo.write("save", taskPayload(task.copy(section = moved)))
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
	val scope = rememberCoroutineScope()
	val context = LocalContext.current
	drag.haptic = LocalHapticFeedback.current
	return onGloballyPositioned { drag.coords = it }.pointerInput(Unit) {
		awaitEachGesture {
			val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
			if (drag.busy || drag.source != null) return@awaitEachGesture
			val area = drag.coords ?: return@awaitEachGesture
			val id = drag.grips.entries.firstOrNull { it.value.isAttached && area.localBoundingBoxOf(it.value, false).contains(down.position) }?.key
				?: return@awaitEachGesture
			if (drag.tasks.none { it.id == id }) return@awaitEachGesture
			down.consume()
			drag.begin(id, down.position.y, list)
			drag.haptic?.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
			drag.update(list)
			var dropped = false
			try {
				while (true) {
					val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
					// An up that someone else already consumed is a system cancel, not a drop.
					val cancelled = !change.pressed && change.isConsumed
					change.consume()
					if (cancelled) break
					drag.y = change.position.y
					drag.update(list)
					if (!change.pressed) {
						dropped = true
						break
					}
				}
			} finally {
				// Also runs when the gesture coroutine is cancelled mid-drag, so DragScroll stops and the row glides home.
				val plan = drag.plan.takeIf { dropped }
				if (plan != null && latest(plan.ids, id, plan.section)) drag.haptic?.performHapticFeedback(HapticFeedbackType.Confirm)
				else drag.show(null)
				drag.land(scope, animationsOn(context))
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
	LaunchedEffect(drag.active) {
		if (!drag.active) return@LaunchedEffect
		while (isActive) {
			withFrameNanos { }
			val height = list.layoutInfo.viewportSize.height.toFloat()
			val edge = minOf(zone, height / 4)
			val distance = minOf(drag.y, height - drag.y)
			if (distance < edge) {
				val speed = minOf(fastest, ceil((edge - distance) / 3))
				drag.scrolled += list.scrollBy(if (drag.y < height / 2) -speed else speed)
				drag.update(list)
			}
		}
	}
}

@Composable
internal fun Reorder(task: Task, siblings: List<Long>, drag: Drag, ghost: Boolean, move: (List<Long>, Long, String?) -> Boolean) {
	val id = task.id
	val from = siblings.indexOf(id)
	val up = tr("Nach oben", "Move up")
	val down = tr("Nach unten", "Move down")
	// The card that follows the finger only shows the grip; the row's own grip stays the one that is hit-tested.
	if (!ghost) DisposableEffect(id) { onDispose { drag.grips.remove(id) } }
	Box(Modifier.size(Tokens.s48).then(if (ghost) Modifier else Modifier.onGloballyPositioned { drag.grips[id] = it }
		.semantics(mergeDescendants = true) {
			customActions = listOf(CustomAccessibilityAction(up) { shift(siblings, id, from - 1)?.let { move(it, id, null) } ?: false },
				CustomAccessibilityAction(down) { shift(siblings, id, from + 1)?.let { move(it, id, null) } ?: false })
		}), contentAlignment = Alignment.Center) {
		Icon(painterResource(R.drawable.ic_grip_vertical), stringResource(R.string.reorder),
			tint = if (drag.source == id) Tokens.partner else Tokens.muted)
	}
}
