package app.pairlist.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.*
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import app.pairlist.*
import app.pairlist.R
import app.pairlist.shared.*
import app.pairlist.shared.State
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.lazy.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import java.time.LocalDate
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.isOutOfBounds
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.material3.ripple
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toJavaLocalDate

// Every view with its title and icon. The views outside the bottom bar are listed in Browse.
internal val tabs = listOf(
	Triple(View.Search, R.string.search, R.drawable.ic_search),
	Triple(View.Inbox, R.string.inbox, R.drawable.ic_inbox),
	Triple(View.Today, R.string.today, R.drawable.ic_calendar_check),
	Triple(View.Browse, R.string.browse, R.drawable.ic_menu),
	Triple(View.Upcoming, R.string.upcoming, R.drawable.ic_calendar_days),
	Triple(View.Calendar, R.string.calendar, R.drawable.ic_calendar_range),
	Triple(View.Filters, R.string.filters, R.drawable.ic_sliders_horizontal),
	Triple(View.Activity, R.string.activity, R.drawable.ic_history),
	Triple(View.Projects, R.string.projects, R.drawable.ic_hash),
)
// Completed tasks a project lists at first.
private const val finishedShown = 50
private val bar = listOf(View.Inbox, View.Today, View.Upcoming, View.Browse)

@Composable
internal fun Glyph(id: Int, label: String?, click: () -> Unit) {
	IconButton(click) { Icon(painterResource(id), label, Modifier.size(Tokens.s20)) }
}

// The top of a screen that is left with the arrow. The arrow itself lines up with the text below.
@Composable
internal fun BackTitle(title: String, enabled: Boolean, back: () -> Unit) =
	Row(Modifier.offset(x = -Tokens.s14), verticalAlignment = Alignment.CenterVertically) {
		IconButton(back, enabled = enabled) { Icon(painterResource(R.drawable.ic_arrow_left), stringResource(R.string.back), Modifier.size(Tokens.s20)) }
		Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.headlineSmall)
	}

@Composable
fun Main(model: PairModel, state: State, open: (Task) -> Unit, project: (String) -> Unit,
	account: () -> Unit, host: SnackbarHostState, message: (String) -> Unit) {
	val status by Repo.status.collectAsStateWithLifecycle()
	val view = model.view
	val p = state.projects.find { it.id == (view as? View.ProjectView)?.id }
	val title = p?.name ?: stringResource(tabs.find { it.first == view }?.second ?: R.string.inbox)
	// Views opened from Browse go back to it; the three tabs keep the system's back.
	val tab = view != View.Browse && view in bar
	BackHandler(!tab && view != View.Browse) { model.goBack() }
	val manual = p != null || view == View.Inbox
	val run = actionRunner(message)
	val haptics = LocalHapticFeedback.current
	val drag = remember { Drag() }
	val reorder = reorderer(drag, model, message)
	// A dropped task shows in its new place at once, like the web, until the server answer replaces it.
	val dropped = remember(state, drag.optimistic, drag.sections, drag.parents) { drag.preview(state) }
	// A task being ticked off stays open in the list until the tick has played, then leaves.
	val ticking = model.ticking.toList()
	val shown = remember(dropped, ticking) {
		if (ticking.isEmpty()) dropped
		else dropped.copy(tasks = dropped.tasks.map { if (it.id in ticking && it.done != 0) it.copy(done = 0, doneAt = 0) else it })
	}
	val settings by Repo.settings.collectAsStateWithLifecycle()
	val withDone = settings.showsDone(view)
	val tasks = remember(shown, view, model.today, model.date, model.filter, model.query, withDone) {
		sorted(visible(shown, view, model.today, model.date, model.filter, model.query, withDone), manual)
	}
	val siblings = remember(tasks, manual) {
		if (manual) tasks.filter { it.done == 0 }.groupBy({ Triple(it.p, it.parent, it.section) }, { it.id }) else emptyMap()
	}
	// Completed tasks of a project, the inbox or Today follow below all open ones. A completed subtask stays with its open parent.
	val (finished, unfinished) = remember(tasks, view) { tree(tasks).partition { doneKey(view) != null && it.task.done != 0 } }
	// Saved, so a rotation does not fold away selected tasks.
	var allDone by rememberSaveable(view) { mutableStateOf(false) }
	val groups = remember(unfinished, p, state.sections) {
		val nodes = unfinished
		if (p == null) listOf("" to nodes) else grouped(state, p.id, nodes)
	}
	// Upcoming stands in one group per due day, headed by the day instead of a section name. The order stays as sorted.
	val days = view == View.Upcoming
	val folded = remember(settings) { settings.foldedTasks() }
	// Also the subtasks this view does not list.
	val counts = remember(shown.tasks) { shown.tasks.groupBy { it.parent }.mapValues { progress(it.value) } }
	// The tasks with subtasks below them here.
	val above = remember(finished, unfinished) {
		fun List<Node>.above(): List<Long> = flatMap { if (it.children.isEmpty()) emptyList() else it.children.above() + it.task.id }
		(finished + unfinished).above().toSet()
	}
	fun fold(id: Long): (() -> Unit)? = if (id in above) { { run { Repo.setTaskFolded(id, id !in folded) } } } else null
	val live = remember(groups, days, folded) {
		(if (days) unfinished.groupBy { it.task.due }.toList() else groups).flatMap { (name, nodes) ->
			(if (name.isBlank()) emptyList() else listOf(ListEntry(null, name))) + nodes.flatMap { n -> flat(n, 0, folded).map { (t, depth) -> ListEntry(t, t.section, depth) } }
		}
	}
	val selection = model.selected
	val selecting = selection != null
	BackHandler(selecting) { model.selected = null }
	val done = remember(finished, allDone, folded) {
		finished.take(if (allDone) finished.size else finishedShown).flatMap { flat(it, 0, folded) }
	}
	// The tasks the list shows, the only ones that can be selected.
	val listed = remember(view, live, done) {
		if (view == View.Activity) emptyList() else live.mapNotNull { it.task?.id } + done.map { it.first.id }
	}
	// Not during an action: the list already hides tasks whose write may still be refused.
	val acting = model.acting
	LaunchedEffect(listed, selecting, acting) { if (!acting) model.selected?.let { model.selected = kept(it, listed) } }
	val focus = LocalFocusManager.current
	val select: (() -> Unit)? = if (listed.isEmpty()) null else { { focus.clearFocus(); model.selected = emptySet() } }
	// Not during an action, which ends the selection only if it is still the one it started from.
	fun pick(id: Long) { if (!model.acting) model.selected = model.selected?.let { toggled(it, id) } }
	SideEffect { if (!drag.active) drag.rows = if (view == View.Activity) emptyList() else live }
	// Why holding a task does not lift it here.
	val events = if (view == View.Activity) rememberEvents(model, state, status.offline, message) else null
	val unordered = stringResource(R.string.ui_completed_tasks_have_no_order_of)
	val blocked = if (!manual) stringResource(R.string.cannot_reorder_here) else if (status.offline) stringResource(R.string.cannot_reorder_offline) else null
	LaunchedEffect(p, view) { if (p == null && view is View.ProjectView) model.view = View.Inbox }
	var notices by rememberSaveable { mutableStateOf(false) }
	var section by rememberSaveable { mutableStateOf<String?>(null) }
	val update = rememberUpdate(settings)
	var offered by rememberSaveable { mutableStateOf("") }
	if (offered.isNotEmpty()) UpdateSheet(offered, state, settings.local) { offered = "" }
	val insets = WindowInsets.ime
	val density = LocalDensity.current
	// Derived, because the inset changes with every frame while the keyboard moves.
	val ime by remember(insets, density) { derivedStateOf { insets.getBottom(density) > 0 } }
	val animated = animationsOn(LocalContext.current)
	// Rows make room while dragging; otherwise only the user's own changes animate.
	val move = if (drag.source != null) (if (animated) tween<IntOffset>(Tokens.shift, easing = Tokens.ease) else null)
		else if (model.animate) tween<IntOffset>(Tokens.normal, easing = Tokens.ease) else null
	// A task the user just completed fades out of the list while the others close up, and fades back in when it is reopened.
	val rowFade = if (drag.source == null && model.animate) tween<Float>(Tokens.normal, easing = Tokens.ease) else null
	Scaffold(contentWindowInsets = WindowInsets.safeDrawing, snackbarHost = {
		// The plus button stands in this slot too, so a message sits next to it instead of above it, over the list.
		val adding = !selecting && view != View.Search && view != View.Activity && view != View.Projects
		Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
			// As high as the button with its margins, which centers a short message on it. A longer one grows upwards.
			Box(Modifier.weight(1f).heightIn(min = if (adding) Tokens.s60 + Tokens.s32 else Tokens.gapNone), Alignment.Center) { SnackbarHost(host) }
			if (adding) Box(Modifier.padding(end = Tokens.s16, bottom = Tokens.s16)) {
				AddButton(state.voice, model.voice.isNotEmpty(), { open(model.newTask()) }, model::letGoVoice, model::cancelVoice) {
					model.voiceOrigin = it; model.voiceNext = true; open(model.newTask())
				}
			}
		}
	}, bottomBar = {
		// The keyboard takes the tabs' place, like it takes the screen's. The actions on a selection stay above it.
		if (selection != null) SelectionBar(model, state, kept(selection, listed), message)
		else if (!ime) NavigationBar {
			for (v in bar) {
				val (_, name, icon) = tabs.first { it.first == v }
				// "Boîte de réception" does not fit under an icon.
				val label = if (v == View.Inbox) R.string.inbox_tab else name
				val selected = if (v == View.Browse) !tab else view == v
				NavigationBarItem(selected, { model.view = v }, { Icon(painterResource(icon), null, Modifier.size(Tokens.s22)) },
					label = { Text(stringResource(label), maxLines = 1, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal) })
			}
		}
	}, topBar = {
		if (view != View.Browse) Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
			if (selection != null) SelectionTitle(selection.size, { if (!model.acting) model.selected = allOrNone(selection, listed) }, { model.selected = null })
			else Row(Modifier.fillMaxWidth().heightIn(min = Tokens.s48).padding(horizontal = Tokens.s6), verticalAlignment = Alignment.CenterVertically) {
				if (tab) Spacer(Modifier.width(Tokens.s14))
				else Glyph(R.drawable.ic_arrow_left, stringResource(R.string.back)) { model.goBack() }
				Text(title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
					style = MaterialTheme.typography.headlineSmall)
				if (p?.shared == true) {
					Avatar(state.me.name, true)
					for (other in p.people()) if (other.id != state.me.id) Avatar(other.name, false)
				}
				if (p != null) IconToggleButton(p.favorite != 0, { on ->
					haptics.performHapticFeedback(if (on) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
					run { favorite(p, on) }
				}) {
					Icon(painterResource(R.drawable.ic_star), stringResource(R.string.favorite), Modifier.size(Tokens.s22),
						tint = if (p.favorite != 0) Tokens.p2 else Tokens.muted)
				}
				if (state.notices.isNotEmpty()) Glyph(R.drawable.ic_bell, stringResource(R.string.notifications)) { notices = true }
				if (p != null) key(p.id) { ProjectMenu(p, model, state, project, run, message, { section = "" }, select) }
				else if (view == View.Projects) Glyph(R.drawable.ic_plus, stringResource(R.string.new_project)) { project("0") }
				else if (view == View.Inbox || view == View.Today || select != null) key(view) { ViewMenu(view, title, model, state, run, message, select) }
			}
			Column(Modifier.padding(horizontal = Tokens.s20, vertical = Tokens.s8)) {
				val progress = if (view == View.Today) todayProgress(state, model.today, TimeZone.currentSystemDefault()) else null
				val locale = LocalConfiguration.current.locales[0]
				var text = viewDate(model.today.toJavaLocalDate(), locale)
				if (progress != null) text += " · " + pluralStringResource(R.plurals.ui_count_done, progress.done, progress.done) +
					", " + pluralStringResource(R.plurals.ui_count_open, progress.open, progress.open)
				else if (view == View.Projects) text = pluralStringResource(R.plurals.ui_count_projects, state.projects.size, state.projects.size)
				else if (view != View.Activity) {
					val open = tasks.count { it.done == 0 }
					text += " · " + pluralStringResource(R.plurals.ui_count_open, open, open)
				}
				Text(text, style = MaterialTheme.typography.bodyMedium, color = Tokens.muted)
				if (progress != null && progress.done + progress.open > 0) {
					// Web: ink fill in light, accent in dark, plain pill track without a stop dot.
					LinearProgressIndicator({ progress.done.toFloat() / (progress.done + progress.open) },
						Modifier.padding(top = Tokens.s16).fillMaxWidth().height(Tokens.progressHeight).clip(CircleShape),
						color = if (LocalDark.current) Tokens.accent else Tokens.ink, trackColor = Tokens.line,
						gapSize = Tokens.gapNone, drawStopIndicator = {})
				}
				Banner(status, message, drag.busy) { if (update != null) UpdateHint(update, settings.notesSeen) { offered = settings.published } }
				if (view == View.Search) Search(model)
			}
			HorizontalDivider(color = Tokens.line)
		}
	}) { padding ->
		if (view == View.Browse) Pull(model, message, Modifier.padding(padding)) {
			Browse(model, state, Modifier.fillMaxSize(), account, { notices = true }, project, message)
		}
		else if (view == View.Projects) Pull(model, message, Modifier.padding(padding)) {
			Projects(model, state, status.offline, Modifier.fillMaxSize(), project, message)
		}
		else Pull(model, message, Modifier.padding(padding).clipToBounds()) { key(view) {
			val list = rememberLazyListState()
			// A view switch is always the user's own action, so the new list fades in.
			val fade = remember { Animatable(0f) }
			LaunchedEffect(Unit) { fade.animateTo(1f, tween(Tokens.normal, easing = Tokens.ease)) }
			SideEffect { drag.list = list }
			DragScroll(drag, list)
			// The calendar and the filters are an item of their own above the tasks.
			val head = if (view == View.Calendar || view == View.Filters) 1 else 0
			Reveal(model, list, live.indexOfFirst { it.task?.id == model.reveal }.let { if (it < 0) it else it + head }, animated)
			// Nothing is lifted while selecting. A long press released in place toggles the row like a tap.
			val lift = if (selecting) Modifier else Modifier.reorderable(drag, list, { id -> blocked ?: if (tasks.any { it.id == id && it.done != 0 }) unordered else null }, message, move = reorder)
			LazyColumn(Modifier.fillMaxSize().graphicsLayer { alpha = fade.value }.then(lift), state = list,
				contentPadding = PaddingValues(bottom = Tokens.s64 + Tokens.s36)) {
				when (view) {
					View.Calendar -> item { Calendar(model, state) }
					View.Filters -> item { Filters(model, state, settings.local) }
					View.Activity -> if (events != null) report(events, model, state, status.offline, open) { run { events.load(older = true) } }
					else -> Unit
				}
				if (view != View.Activity) {
					// While a task is held, the line takes its place and the others move aside for it.
					val entries = if (drag.active) drag.entries else live
					fun line() = item(key = LINE) { DropLine(drag, Modifier.animateItem(fadeInSpec = null, placementSpec = move, fadeOutSpec = null)) }
					entries.forEachIndexed { i, entry ->
						if (drag.active && i == drag.index) line()
						val divider = !drag.active || i + 1 != drag.index
						val task = entry.task
						item(key = keyOf(entry)) {
							val lifted = drag.source?.id == task?.id && task != null
							val placed = Modifier.animateItem(fadeInSpec = if (task == null) null else rowFade, placementSpec = if (lifted) null else move, fadeOutSpec = if (task == null) null else rowFade)
							if (task == null && days) DayHeader(entry.section, model.today.toJavaLocalDate(), placed)
							else if (task == null) SectionHeader(entry.section, divider, placed, !selecting, { open(model.newTask(entry.section)) }, { section = entry.section })
							else TaskRow(placed.graphicsLayer { alpha = drag.alpha(task.id) }
								.then(if (selecting) Modifier else Modifier.movable(task, if (blocked != null || task.done != 0) emptyList() else siblings[Triple(task.p, task.parent, task.section)].orEmpty(), message, reorder)),
								task, entry.depth, state, model, open, message, divider, count = counts[task.id].orEmpty(), folded = task.id in folded, fold = fold(task.id),
								picked = selection?.contains(task.id), pick = { pick(task.id) })
						}
					}
					if (drag.active && drag.index == entries.size) line()
					if (finished.isNotEmpty()) {
						item(key = "finished") {
							FinishedHeader(finished.size, Modifier.animateItem(fadeInSpec = null, placementSpec = move, fadeOutSpec = null)) {
								run { Repo.setShowsDone(view, false) }
							}
						}
						for ((task, depth) in done) {
							// Completed elsewhere while a task is held, it still stands among the frozen entries.
							if (drag.active && entries.any { it.task?.id == task.id }) continue
							item(key = task.id) {
								TaskRow(Modifier.animateItem(fadeInSpec = rowFade, placementSpec = move, fadeOutSpec = rowFade), task, depth, state, model, open, message,
									count = counts[task.id].orEmpty(), folded = task.id in folded, fold = fold(task.id),
									picked = selection?.contains(task.id), pick = { pick(task.id) })
							}
						}
						if (!allDone && finished.size > finishedShown) item(key = "allDone") {
							TextButton({ allDone = true }, Modifier.padding(horizontal = Tokens.s8)) { Text(stringResource(R.string.ui_show_all)) }
						}
					}
					if (tasks.isEmpty()) item { Empty(view) }
				}
			}
			drag.source?.let { DragCard(it, state, model, message, drag) }
		} }
	}
	if (notices) Notices(state, { notices = false }, open, message)
	section?.let { name -> if (p != null) SectionDialog(p.id, name, { section = null }, message) }
}

// Scrolls to the task just added unless it is in sight. The list holds on to its first visible row, so a task
// that comes in above it would stay hidden. [index] is its item in the list, -1 while the list does not have it.
@Composable
private fun Reveal(model: PairModel, list: LazyListState, index: Int, animated: Boolean) {
	val id = model.reveal
	val at by rememberUpdatedState(index)
	LaunchedEffect(id) {
		if (id == 0L) return@LaunchedEffect
		try {
			// A view that does not show the task never gets it.
			withTimeoutOrNull(Tokens.ownTimeout) { snapshotFlow { at }.first { it >= 0 } } ?: return@LaunchedEffect
			// The new row has to be laid out first.
			withFrameNanos { }
			withFrameNanos { }
			val layout = list.layoutInfo
			val bottom = layout.viewportEndOffset - layout.afterContentPadding
			if (layout.visibleItemsInfo.any { it.key == id && it.offset >= 0 && it.offset + it.size <= bottom }) return@LaunchedEffect
			// With some rows above it, so its place in the list shows.
			val above = -layout.viewportSize.height / 3
			if (animated) list.animateScrollToItem(at.coerceAtLeast(0), above) else list.scrollToItem(at.coerceAtLeast(0), above)
		} finally { if (model.reveal == id) model.reveal = 0 }
	}
}

// Pull down at the top of a list to send pending changes and load the latest state. A tick says the pull is far
// enough to sync on release; as the spinner stops, a light click says it went through, a firmer buzz that it did not.
@Composable
private fun Pull(model: PairModel, message: (String) -> Unit, modifier: Modifier, content: @Composable BoxScope.() -> Unit) {
	val offline = stringResource(R.string.ui_offline_changes_will_sync_later)
	val pull = rememberPullToRefreshState()
	val haptics = LocalHapticFeedback.current
	LaunchedEffect(pull) {
		// Only the finger's pull: the indicator also moves while it settles after a sync.
		snapshotFlow { pull.distanceFraction > 1f && !pull.isAnimating }.collect { far -> if (far && !model.pulling) haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate) }
	}
	PullToRefreshBox(model.pulling, {
		model.pull(offline, message) { synced -> haptics.performHapticFeedback(if (synced) HapticFeedbackType.ContextClick else HapticFeedbackType.Reject) }
	}, modifier.fillMaxSize(), pull, indicator = {
		PullToRefreshDefaults.Indicator(pull, model.pulling, Modifier.align(Alignment.TopCenter),
			containerColor = Tokens.surface, color = if (LocalDark.current) Tokens.accent else Tokens.ink)
	}, content = content)
}

// The heading of a day in Upcoming. Today and tomorrow are named first, the year shows only outside the current one.
@Composable
private fun DayHeader(value: String, today: LocalDate, modifier: Modifier) {
	val locale = LocalConfiguration.current.locales[0]
	// A date that cannot be read stands as it is, like in the row below it.
	val day = runCatching { LocalDate.parse(value) }.getOrNull()
	val date = day?.format(datePattern(locale, if (day.year == today.year) "EEEEdMMMM" else "EEEEdMMMMyyyy")) ?: value
	val text = when (day) {
		today -> stringResource(R.string.today) + " · " + date
		today.plusDays(1) -> stringResource(R.string.tomorrow) + " · " + date
		else -> date
	}
	Text(text, modifier.fillMaxWidth().padding(start = Tokens.s20, top = Tokens.s16, end = Tokens.s20).semantics { heading() },
		style = MaterialTheme.typography.titleMedium)
}

// Bold on the plain background, set apart by the space above and a full-width divider.
@Composable
private fun SectionHeader(name: String, divider: Boolean, modifier: Modifier, buttons: Boolean, add: () -> Unit, delete: () -> Unit) {
	val line = Tokens.line
	Row(modifier.fillMaxWidth().drawBehind {
		if (divider) drawRect(line, Offset(0f, size.height - Tokens.s1.toPx()), Size(size.width, Tokens.s1.toPx()))
	}.padding(start = Tokens.s20, end = Tokens.s6, top = Tokens.s16), verticalAlignment = Alignment.CenterVertically) {
		Text(name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
		if (buttons) {
			Glyph(R.drawable.ic_plus, stringResource(R.string.add_task), add)
			Glyph(R.drawable.ic_trash2, stringResource(R.string.text_delete), delete)
		} else Spacer(Modifier.height(Tokens.s48)) // As high as with them, so the list does not shift.
	}
}

@Composable
private fun FinishedHeader(count: Int, modifier: Modifier, hide: () -> Unit) =
	Row(modifier.fillMaxWidth().padding(start = Tokens.s20, end = Tokens.s8, top = Tokens.s24), Arrangement.spacedBy(Tokens.s8), Alignment.CenterVertically) {
		Text(stringResource(R.string.completed), style = MaterialTheme.typography.titleMedium)
		Text("$count", Modifier.weight(1f), color = Tokens.muted, style = MaterialTheme.typography.bodyMedium)
		TextButton(hide) { Text(stringResource(R.string.ui_hide), color = Tokens.muted) }
	}

private fun flat(node: Node, depth: Int, folded: Set<Long>): List<Pair<Task, Int>> =
	listOf(node.task to depth) + if (node.task.id in folded) emptyList() else node.children.flatMap { flat(it, depth + 1, folded) }

// The plus button. Holding it starts voice input, once the server has a speech service: it gives way under the finger,
// turns into a microphone when the hold counts, and the recording screen grows out of it.
@Composable
// Holding starts voice input with [speak]. Letting go of that hold calls [letGo], sliding the finger off the button [slideOff].
private fun AddButton(voice: Boolean, listening: Boolean, add: () -> Unit, letGo: () -> Unit, slideOff: () -> Unit, speak: (Offset) -> Unit) {
	val haptics = LocalHapticFeedback.current
	val shape = RoundedCornerShape(Tokens.surfaceRadius)
	val press = remember { MutableInteractionSource() }
	val pressed by press.collectIsPressedAsState()
	var held by remember { mutableStateOf(false) }
	LaunchedEffect(pressed) { if (!pressed) held = false }
	// Set when a hold started voice input and read when the finger lifts, apart from [held], which the icon follows a frame later.
	var holding by remember { mutableStateOf(false) }
	val context = LocalContext.current
	val timeout = LocalViewConfiguration.current.longPressTimeoutMillis.toInt()
	// While the finger stays down the ticks grow stronger until the hold counts. Letting go first stops them.
	// Read from the presses themselves, so a release stops the ramp at once and not a frame later.
	LaunchedEffect(press, voice, timeout) {
		if (!voice) return@LaunchedEffect
		var ramp: Job? = null
		try {
			press.interactions.collect { interaction ->
				if (interaction is PressInteraction.Press) {
					holding = false
					ramp?.cancel()
					ramp = launch { delay(rampStart.toLong()); startRamp(context, timeout - rampStart) }
				} else if (interaction is PressInteraction.Release || interaction is PressInteraction.Cancel) {
					ramp?.cancel()
					stopRamp(context)
					if (holding && interaction is PressInteraction.Release) letGo()
					holding = false
				}
			}
		} finally { stopRamp(context) }
	}
	val scale by animateFloatAsState(if (pressed && voice) .9f else 1f, spring(stiffness = Spring.StiffnessMediumLow), label = "press")
	var middle by remember { mutableStateOf(Offset.Zero) }
	val view = LocalView.current
	Surface(Modifier.size(Tokens.s60).graphicsLayer { scaleX = scale; scaleY = scale }
		// On the screen, as the recording screen is a window of its own. The window's place plus the middle in it.
		.onGloballyPositioned { at -> middle = IntArray(2).also(view::getLocationOnScreen).let { Offset(it[0].toFloat(), it[1].toFloat()) } + at.boundsInWindow().center }
		.clip(shape)
		// After the long press the click follows the finger anywhere until it lifts, so leaving the button is watched here.
		.pointerInput(voice) {
			if (!voice) return@pointerInput
			awaitEachGesture {
				awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
				do {
					val event = awaitPointerEvent(PointerEventPass.Initial)
					if (holding && event.changes.any { it.pressed && it.isOutOfBounds(size, Size.Zero) }) { holding = false; slideOff() }
				} while (event.changes.any { it.pressed })
			}
		}
		.combinedClickable(press, ripple(), role = Role.Button, onClick = { haptics.performHapticFeedback(HapticFeedbackType.VirtualKey); add() },
			onLongClickLabel = if (voice) stringResource(R.string.speak_tasks) else null,
			onLongClick = if (voice) ({ held = true; holding = true; stopRamp(context); haptics.performHapticFeedback(HapticFeedbackType.LongPress); speak(middle) }) else null,
			// The click above comes after the ramp has stopped; the built-in one could come while it still plays.
			hapticFeedbackEnabled = false),
		shape = shape, color = Tokens.accent, contentColor = Tokens.onAccent, shadowElevation = 6.dp) {
		Crossfade(held || listening, Modifier.fillMaxSize(), tween(Tokens.fast), label = "icon") { mic ->
			Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
				if (mic) Icon(painterResource(R.drawable.ic_mic), null, Modifier.size(Tokens.s28))
				else Icon(painterResource(R.drawable.ic_plus), stringResource(R.string.add_task), Modifier.size(Tokens.s28))
			}
		}
	}
}
