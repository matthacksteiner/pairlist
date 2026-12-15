package app.pairlist.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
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
import kotlinx.serialization.json.*
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.lazy.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.shape.CircleShape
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

// Drawer views in Todoist's order: search first, then the task views, reports last.
private val tabs = listOf(
	Triple(View.Search, R.string.search, R.drawable.ic_search),
	Triple(View.Inbox, R.string.inbox, R.drawable.ic_inbox),
	Triple(View.Today, R.string.today, R.drawable.ic_calendar_check),
	Triple(View.Upcoming, R.string.upcoming, R.drawable.ic_calendar_days),
	Triple(View.Calendar, R.string.calendar, R.drawable.ic_calendar_range),
	Triple(View.Filters, R.string.filters, R.drawable.ic_sliders_horizontal),
	Triple(View.Completed, R.string.completed, R.drawable.ic_circle_check),
	Triple(View.Activity, R.string.activity, R.drawable.ic_history),
)

@Composable
internal fun Glyph(id: Int, label: String?, click: () -> Unit) {
	IconButton(click) { Icon(painterResource(id), label, Modifier.size(Tokens.s22)) }
}

// Web .add: a surface pill with a round ink plus.
@Composable
private fun AddPill(modifier: Modifier = Modifier, click: () -> Unit) {
	Row(modifier.clip(CircleShape).background(Tokens.surface).heightIn(min = Tokens.s48).clickable(role = Role.Button, onClick = click)
		.padding(start = Tokens.s8, end = Tokens.s16, top = Tokens.s8, bottom = Tokens.s8), verticalAlignment = Alignment.CenterVertically) {
		Icon(painterResource(R.drawable.ic_plus), null, Modifier.size(Tokens.s28).background(Tokens.ink, CircleShape).padding(Tokens.s5),
			tint = Tokens.bg)
		Text(stringResource(R.string.add_task), Modifier.padding(start = Tokens.s8), style = MaterialTheme.typography.titleMedium)
	}
}

@Composable
fun Main(model: PairModel, state: State, open: (Task) -> Unit, project: (Long) -> Unit,
	account: () -> Unit, message: (String) -> Unit) {
	val drawer = rememberDrawerState(DrawerValue.Closed)
	val scope = rememberCoroutineScope()
	val status by Repo.status.collectAsStateWithLifecycle()
	val view = model.view
	val p = state.projects.find { it.id == (view as? View.ProjectView)?.id }
	val title = p?.name ?: stringResource(if (view == View.Favorites) R.string.favorites else tabs.find { it.first == view }?.second ?: R.string.inbox)
	val manual = p != null || view == View.Inbox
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
	SideEffect { drag.tasks = draggable }
	val groups = remember(tasks, p, state.sections) {
		val nodes = tree(tasks)
		if (p == null) listOf("" to nodes) else grouped(state, p.id, nodes)
	}
	LaunchedEffect(p, view) { if (p == null && view is View.ProjectView) model.view = View.Inbox }
	var notices by rememberSaveable { mutableStateOf(false) }
	var section by rememberSaveable { mutableStateOf<String?>(null) }
	fun hide() { scope.launch { drawer.close() } }
	@Composable fun link(destination: View, name: String, icon: Int) {
		val n = remember(state, destination, model.today, model.date) { count(state, destination, model.today, model.date) }
		NavigationDrawerItem(
			label = { Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
			selected = view == destination, onClick = { model.view = destination; hide() },
			icon = { Icon(painterResource(icon), null, Modifier.size(Tokens.s20)) },
			badge = { if (n > 0) Text(n.toString()) },
			modifier = Modifier.height(Tokens.navItemHeight),
		)
	}
	ModalNavigationDrawer(drawerState = drawer, drawerContent = {
		ModalDrawerSheet(Modifier.width(Tokens.drawerWidth), drawerContainerColor = Tokens.bg) {
			Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = Tokens.s12)) {
				// Brand and notifications share the top row, the account stays at the bottom.
				Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(Tokens.s12)) {
					Image(painterResource(R.drawable.ic_logo), null, Modifier.size(Tokens.s34))
					Text("Pairlist", Modifier.padding(start = Tokens.s10).weight(1f), style = MaterialTheme.typography.titleLarge)
					BadgedBox(badge = { if (state.notices.isNotEmpty()) Badge { Text(state.notices.size.toString()) } }) {
						Glyph(R.drawable.ic_bell, stringResource(R.string.notifications)) { hide(); notices = true }
					}
				}
				AddPill(Modifier.fillMaxWidth().padding(bottom = Tokens.s16)) { hide(); open(model.newTask()) }
				tabs.forEach { (v, name, icon) -> link(v, stringResource(name), icon) }
				// Favorites stands apart, like Todoist's favorites.
				Spacer(Modifier.height(Tokens.s16))
				link(View.Favorites, stringResource(R.string.favorites), R.drawable.ic_star)
				Spacer(Modifier.height(Tokens.s16))
				Row(Modifier.padding(start = Tokens.s16), verticalAlignment = Alignment.CenterVertically) {
					Text(stringResource(R.string.projects), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
					Glyph(R.drawable.ic_plus, stringResource(R.string.new_project)) { hide(); project(0) }
				}
				state.projects.forEach { link(View.ProjectView(it.id), it.name,
					if (it.partner == null) R.drawable.ic_hash else R.drawable.ic_users) }
				HorizontalDivider(color = Tokens.line)
				NavigationDrawerItem(label = { Text(state.me.name) }, selected = false,
					icon = { Icon(painterResource(R.drawable.ic_circle_user_round), null, Modifier.size(Tokens.s20)) },
					modifier = Modifier.height(Tokens.navItemHeight),
					onClick = { hide(); account() })
			}
		}
	}) {
		Scaffold(floatingActionButton = {
			if (view != View.Search && view != View.Completed && view != View.Activity) AddPill(Modifier.shadow(Tokens.s4, CircleShape)) { open(model.newTask()) }
		}, topBar = {
			Column {
				Row(Modifier.fillMaxWidth().padding(horizontal = Tokens.s6), verticalAlignment = Alignment.CenterVertically) {
					Glyph(R.drawable.ic_menu, stringResource(R.string.menu)) { scope.launch { drawer.open() } }
					Text(title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
						style = MaterialTheme.typography.headlineSmall)
					if (p?.partner != null) {
						Avatar(state.me.name, true)
						Avatar(if (p.owner == state.me.id) p.guest.orEmpty() else p.creator, false)
					}
					if (p != null && (p.owner == state.me.id || !p.importNotes.isNullOrBlank()))
						Glyph(R.drawable.ic_users, stringResource(R.string.project_settings)) { project(p.id) }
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
			key(view) {
				val list = rememberLazyListState()
				// A view switch is always the user's own action, so the new list fades in.
				val fade = remember { Animatable(0f) }
				LaunchedEffect(Unit) { fade.animateTo(1f, tween(Tokens.normal, easing = Tokens.ease)) }
				val move = if (model.animate) tween<IntOffset>(Tokens.normal, easing = Tokens.ease) else null
				SideEffect { drag.list = list }
				DragScroll(drag, list)
				LazyColumn(Modifier.fillMaxSize().padding(padding).graphicsLayer { alpha = fade.value }.reorderable(drag, list, reorder), state = list,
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
								val mark = Tokens.partner
								val markHeight = with(LocalDensity.current) { Tokens.s3.toPx() }
								Row(Modifier.fillMaxWidth().background(Tokens.surface).drawBehind {
									if (drag.header == name) drawRect(mark, Offset(0f, size.height - markHeight), Size(size.width, markHeight))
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
										TaskRow(Modifier.animateItem(fadeInSpec = null, placementSpec = move, fadeOutSpec = null), node.task, depth, state, model, open, message,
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
			}
		}
	}
	if (notices) Notices(state, { notices = false }, open, message)
	section?.let { name -> if (p != null) SectionDialog(p.id, name, { section = null }, message) }
}
