package app.pairlist.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.*
import app.pairlist.*
import app.pairlist.R
import app.pairlist.shared.*
import app.pairlist.shared.State
import kotlinx.coroutines.*
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.lazy.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toJavaLocalDate

// Every view with its title and icon. Today, Inbox, Search and Browse are the bottom bar; Browse lists the rest.
internal val tabs = listOf(
	Triple(View.Search, R.string.search, R.drawable.ic_search),
	Triple(View.Inbox, R.string.inbox, R.drawable.ic_inbox),
	Triple(View.Today, R.string.today, R.drawable.ic_calendar_check),
	Triple(View.Browse, R.string.browse, R.drawable.ic_menu),
	Triple(View.Upcoming, R.string.upcoming, R.drawable.ic_calendar_days),
	Triple(View.Calendar, R.string.calendar, R.drawable.ic_calendar_range),
	Triple(View.Filters, R.string.filters, R.drawable.ic_sliders_horizontal),
	Triple(View.Completed, R.string.completed, R.drawable.ic_circle_check),
	Triple(View.Activity, R.string.activity, R.drawable.ic_history),
)
private val bar = listOf(View.Today, View.Inbox, View.Search, View.Browse)

@Composable
internal fun Glyph(id: Int, label: String?, click: () -> Unit) {
	IconButton(click) { Icon(painterResource(id), label, Modifier.size(Tokens.s22)) }
}

@Composable
fun Main(model: PairModel, state: State, open: (Task) -> Unit, project: (String) -> Unit,
	account: () -> Unit, host: SnackbarHostState, message: (String) -> Unit) {
	val status by Repo.status.collectAsStateWithLifecycle()
	val view = model.view
	val p = state.projects.find { it.id == (view as? View.ProjectView)?.id }
	val title = p?.name ?: stringResource(tabs.find { it.first == view }?.second ?: R.string.inbox)
	// Views opened from Browse go back to it; the three tabs keep the system's back.
	val tab = view == View.Today || view == View.Inbox || view == View.Search
	BackHandler(!tab && view != View.Browse) { model.view = View.Browse }
	val manual = p != null || view == View.Inbox
	val run = actionRunner(message)
	val drag = remember { Drag() }
	val reorder = reorderer(drag, model, message)
	// The dragged order shows at once, like the web, until the server answer replaces it.
	val shown = remember(state, drag.optimistic, drag.sections) {
		if (drag.optimistic.isEmpty() && drag.sections.isEmpty()) state
		else state.copy(tasks = state.tasks.map { t ->
			t.copy(pos = drag.optimistic[t.id] ?: t.pos, section = drag.sections[t.id] ?: t.section)
		})
	}
	val tasks = remember(shown, view, model.today, model.date, model.filter, model.query) {
		sorted(visible(shown, view, model.today, model.date, model.filter, model.query), manual)
	}
	val siblings = remember(tasks, manual) {
		if (manual) tasks.groupBy({ Triple(it.p, it.parent, it.section) }, { it.id }) else emptyMap()
	}
	val draggable = if (status.offline || !manual) emptyList() else tasks
	// A refresh during a drag must not change the plan underneath it.
	SideEffect { if (drag.source == null) drag.tasks = draggable }
	val groups = remember(tasks, p, state.sections) {
		val nodes = tree(tasks)
		if (p == null) listOf("" to nodes) else grouped(state, p.id, nodes)
	}
	SideEffect { drag.keys = groups.flatMap { (name, nodes) -> (if (name.isBlank()) emptyList() else listOf<Any>(SECTION + name)) + nodes.flatMap { n -> flat(n, 0).map { it.first.id } } } }
	LaunchedEffect(p, view) { if (p == null && view is View.ProjectView) model.view = View.Inbox }
	var notices by rememberSaveable { mutableStateOf(false) }
	var section by rememberSaveable { mutableStateOf<String?>(null) }
	val ime = WindowInsets.ime.getBottom(LocalDensity.current) > 0
	val animated = animationsOn(LocalContext.current)
	// Rows make room while dragging; otherwise only the user's own changes animate.
	val move = if (drag.source != null) (if (animated) tween<IntOffset>(Tokens.shift, easing = Tokens.ease) else null)
		else if (model.animate) tween<IntOffset>(Tokens.normal, easing = Tokens.ease) else null
	Scaffold(contentWindowInsets = WindowInsets.safeDrawing, snackbarHost = { SnackbarHost(host) }, floatingActionButton = {
		if (view != View.Search && view != View.Completed && view != View.Activity)
			FloatingActionButton({ open(model.newTask()) }, Modifier.size(Tokens.s60), shape = RoundedCornerShape(Tokens.s18),
				containerColor = Tokens.accent, contentColor = Tokens.onAccent) {
				Icon(painterResource(R.drawable.ic_plus), stringResource(R.string.add_task), Modifier.size(Tokens.s28))
			}
	}, bottomBar = {
		// The keyboard takes the bar's place, like it takes the screen's.
		if (!ime) NavigationBar {
			for (v in bar) {
				val (_, name, icon) = tabs.first { it.first == v }
				val selected = if (v == View.Browse) !tab else view == v
				NavigationBarItem(selected, { model.view = v }, { Icon(painterResource(icon), null, Modifier.size(Tokens.s22)) },
					label = { Text(stringResource(name), maxLines = 1, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal) })
			}
		}
	}, topBar = {
		if (view != View.Browse) Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
			Row(Modifier.fillMaxWidth().heightIn(min = Tokens.s48).padding(horizontal = Tokens.s6), verticalAlignment = Alignment.CenterVertically) {
				if (tab) Spacer(Modifier.width(Tokens.s14))
				else Glyph(R.drawable.ic_arrow_left, stringResource(R.string.back)) { model.view = View.Browse }
				Text(title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
					style = MaterialTheme.typography.headlineSmall)
				if (p?.partner != null) {
					Avatar(state.me.name, true)
					Avatar(if (p.owner == state.me.id) p.guest.orEmpty() else p.creator, false)
				}
				if (p != null) IconToggleButton(p.favorite != 0, { on -> run { favorite(p, on) } }) {
					Icon(painterResource(R.drawable.ic_star), stringResource(R.string.favorite), Modifier.size(Tokens.s22),
						tint = if (p.favorite != 0) Tokens.p2 else Tokens.muted)
				}
				if (p != null && (p.owner == state.me.id || !p.importNotes.isNullOrBlank()))
					Glyph(R.drawable.ic_users, stringResource(R.string.project_settings)) { project("${p.id}") }
				if (state.notices.isNotEmpty()) Glyph(R.drawable.ic_bell, stringResource(R.string.notifications)) { notices = true }
			}
			Column(Modifier.padding(horizontal = Tokens.s20, vertical = Tokens.s8)) {
				val progress = if (view == View.Today) todayProgress(state, model.today, TimeZone.currentSystemDefault()) else null
				val locale = LocalConfiguration.current.locales[0]
				var text = viewDate(model.today.toJavaLocalDate(), locale)
				if (progress != null) text += " · ${progress.done} " + stringResource(R.string.done) + ", ${progress.open} " + stringResource(R.string.open)
				else if (view != View.Completed && view != View.Activity)
					text += " · ${tasks.count { it.done == 0 }} " + stringResource(R.string.open)
				Text(text, style = MaterialTheme.typography.bodyMedium, color = Tokens.muted)
				if (progress != null && progress.done + progress.open > 0) {
					// Web: ink fill in light, accent in dark, plain pill track without a stop dot.
					LinearProgressIndicator({ progress.done.toFloat() / (progress.done + progress.open) },
						Modifier.padding(top = Tokens.s16).fillMaxWidth().height(Tokens.progressHeight).clip(CircleShape),
						color = if (LocalDark.current) Tokens.accent else Tokens.ink, trackColor = Tokens.line,
						gapSize = Tokens.gapNone, drawStopIndicator = {})
				}
				Banner(status, message)
				if (view == View.Search) Search(model)
			}
			HorizontalDivider(color = Tokens.line)
		}
	}) { padding ->
		if (view == View.Browse) Browse(model, state, Modifier.padding(padding), account, { notices = true }, project, open, message)
		else Box(Modifier.fillMaxSize().padding(padding).clipToBounds()) { key(view) {
			val list = rememberLazyListState()
			// A view switch is always the user's own action, so the new list fades in.
			val fade = remember { Animatable(0f) }
			LaunchedEffect(Unit) { fade.animateTo(1f, tween(Tokens.normal, easing = Tokens.ease)) }
			SideEffect { drag.list = list }
			DragScroll(drag, list)
			LazyColumn(Modifier.fillMaxSize().graphicsLayer { alpha = fade.value }.reorderable(drag, list, reorder).slot(drag), state = list,
				contentPadding = PaddingValues(top = if (LocalDark.current) Tokens.s8 else Tokens.gapNone, bottom = Tokens.s64 + Tokens.s36)) {
				when (view) {
					View.Calendar -> item { Calendar(model, state) }
					View.Filters -> item { Filters(model, state) }
					View.Activity -> activity(state, open)
					else -> Unit
				}
				if (view != View.Activity) {
					for ((name, nodes) in groups) {
						if (name.isNotBlank()) item(key = SECTION + name) {
							val tint = Tokens.partner.copy(alpha = .22f)
							Row(Modifier.fillMaxWidth().animateItem(fadeInSpec = null, placementSpec = move, fadeOutSpec = null)
								.background(Tokens.surface).drawBehind {
									// The section the dragged task would land in, when it is another one.
									if (drag.source != null && drag.plan?.section == name && drag.from != name) drawRect(tint)
								}.padding(start = Tokens.s20),
								verticalAlignment = Alignment.CenterVertically) {
								Text(name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
								Glyph(R.drawable.ic_plus, stringResource(R.string.add_task)) { open(model.newTask(name)) }
								Glyph(R.drawable.ic_trash2, stringResource(R.string.text_delete)) { section = name }
							}
						}
						fun rows(nodes: List<Node>, depth: Int) {
							nodes.forEach { node ->
								item(key = node.task.id) {
									TaskRow(Modifier.animateItem(fadeInSpec = null, placementSpec = if (drag.inBlock(node.task.id)) null else move, fadeOutSpec = null), node.task, depth, state, model, open, message,
										if (status.offline) emptyList() else node.task.let {
											siblings[Triple(it.p, it.parent, it.section)].orEmpty()
										}, drag, reorder)
								}
								rows(node.children, depth + 1)
							}
						}
						rows(nodes, 0)
					}
					if (p != null) item { TextButton({ section = "" }) { Text("+ " + stringResource(R.string.add_section)) } }
					if (tasks.isEmpty()) item { Empty(view) }
				}
			}
			val lifted = drag.source?.let { id -> groups.firstNotNullOfOrNull { (_, nodes) -> find(nodes, id) } }
			if (lifted != null) DragCard(flat(lifted.first, lifted.second), state, model, message, drag)
		} }
	}
	if (notices) Notices(state, { notices = false }, open, message)
	section?.let { name -> if (p != null) SectionDialog(p.id, name, { section = null }, message) }
}

private fun find(nodes: List<Node>, id: Long, depth: Int = 0): Pair<Node, Int>? =
	nodes.firstNotNullOfOrNull { if (it.task.id == id) it to depth else find(it.children, id, depth + 1) }

private fun flat(node: Node, depth: Int): List<Pair<Task, Int>> = listOf(node.task to depth) + node.children.flatMap { flat(it, depth + 1) }
