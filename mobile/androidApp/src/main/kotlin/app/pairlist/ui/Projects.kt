package app.pairlist.ui

import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.pairlist.*
import app.pairlist.R
import app.pairlist.shared.*
import app.pairlist.shared.State
import kotlinx.coroutines.*
import kotlinx.serialization.json.*

// The arrow that shows or hides the subprojects. Like the web: down while they are shown, right while folded.
@Composable
internal fun Fold(p: Project, folded: Boolean, run: (suspend () -> Unit) -> Unit) =
	IconButton({ run { Repo.setFolded(p.id, !folded) } }) {
		val label = if (folded) tr("Unterprojekte anzeigen", "Show subprojects") else tr("Unterprojekte ausblenden", "Hide subprojects")
		Icon(painterResource(R.drawable.ic_chevron_right), "$label: ${p.name}", Modifier.size(Tokens.s18).rotate(if (folded) 0f else 90f), tint = Tokens.muted)
	}

// "Manage projects" of Todoist: a tap edits a project. Holding it, or pulling its handle, moves it, sideways below another one.
@Composable
internal fun Projects(model: PairModel, state: State, offline: Boolean, modifier: Modifier, project: (String) -> Unit, message: (String) -> Unit) {
	val run = actionRunner(message)
	val context = LocalContext.current
	val settings by Repo.settings.collectAsStateWithLifecycle()
	val folded = remember(settings) { settings.foldedProjects() }
	// The order the user just made, shown until the server answer replaces it.
	var moved by remember { mutableStateOf<List<Project>?>(null) }
	val projects = moved ?: state.projects
	// The list moves projects like tasks, so each one gets a stand-in.
	val live = remember(projects, folded) {
		projectTree(projects, folded).filter { !it.hidden }.map { ListEntry(Task(it.project.id, it.project.name, parent = it.project.parent), "", it.depth) }
	}
	val drag = remember { Drag() }
	val list = rememberLazyListState()
	SideEffect {
		if (!drag.active) drag.rows = live
		drag.list = list
		drag.limit = { deepest(projects, it) }
	}
	DragScroll(drag, list)
	val blocked = if (offline) tr("Offline lassen sich Projekte nicht verschieben", "You're offline. Projects can't be moved right now") else null
	val move: (Drop, Long) -> Boolean = move@{ drop, id ->
		if (drag.busy || state.projects.none { it.id == id }) return@move false
		val above = drop.ids.getOrNull(drop.ids.indexOf(id) + 1)
		moved = moveProject(state.projects, id, drop.parent, above)
		drag.busy = true
		// In the ViewModel scope: leaving the screen right after the drop must not cancel the request.
		model.viewModelScope.launch {
			try {
				Repo.setFolded(drop.parent, false)
				Repo.online("moveProject", buildJsonObject {
					put("id", id)
					put("parent", drop.parent)
					above?.let { put("above", it) }
				})
			} catch (e: CancellationException) { throw e }
			catch (e: Exception) { message(errorText(context, e.message ?: "Request failed")) }
			finally {
				try { Repo.refresh() }
				catch (e: CancellationException) { throw e }
				catch (_: Exception) { /* The next poll catches up. */ }
				finally {
					moved = null
					drag.busy = false
				}
			}
		}
		true
	}
	val shift = if (drag.source != null && animationsOn(context)) tween<IntOffset>(Tokens.shift, easing = Tokens.ease) else null
	@Composable fun row(entry: Task, depth: Int, modifier: Modifier) {
		val p = projects.find { it.id == entry.id } ?: return
		Row(modifier.fillMaxWidth().clickable { project("${p.id}") }.heightIn(min = Tokens.s52)
			.padding(start = Tokens.s20 * (depth + 1)), verticalAlignment = Alignment.CenterVertically) {
			Icon(painterResource(R.drawable.ic_hash), null, Modifier.size(Tokens.s22))
			Row(Modifier.weight(1f).padding(horizontal = Tokens.s16), Arrangement.spacedBy(Tokens.s8), Alignment.CenterVertically) {
				Text(p.name, Modifier.weight(1f, false), maxLines = 1, overflow = TextOverflow.Ellipsis)
				if (p.partner != null) Icon(painterResource(R.drawable.ic_users), tr("Geteilt", "Shared"), Modifier.size(Tokens.s16), tint = Tokens.muted)
			}
			if (projects.any { it.parent == p.id }) Fold(p, p.id in folded, run)
			Box(Modifier.size(Tokens.s48), contentAlignment = Alignment.Center) {
				Icon(painterResource(R.drawable.ic_grip_vertical), null, Modifier.size(Tokens.s20), tint = Tokens.muted)
			}
		}
	}
	Box(modifier.fillMaxSize().clipToBounds()) {
		LazyColumn(Modifier.fillMaxSize().reorderable(drag, list, { blocked }, message, Tokens.s48, move), list,
			contentPadding = PaddingValues(vertical = Tokens.s8)) {
			val entries = if (drag.active) drag.entries else live
			fun line() = item(key = LINE) { DropLine(drag, Modifier.animateItem(fadeInSpec = null, placementSpec = shift, fadeOutSpec = null)) }
			entries.forEachIndexed { i, entry ->
				if (drag.active && i == drag.index) line()
				val task = entry.task ?: return@forEachIndexed
				item(key = task.id) {
					val siblings = if (blocked == null) projects.filter { it.parent == task.parent }.map { it.id } else emptyList()
					row(task, entry.depth, Modifier
						.animateItem(fadeInSpec = null, placementSpec = if (drag.source?.id == task.id) null else shift, fadeOutSpec = null)
						.graphicsLayer { alpha = drag.alpha(task.id) }.movable(task, siblings, message, move))
				}
			}
			if (drag.active && drag.index == entries.size) line()
			if (projects.isEmpty()) item {
				Text(tr("Noch keine Projekte", "No projects yet"), Modifier.padding(Tokens.s20), color = Tokens.muted)
			}
		}
		drag.source?.let { row(it, 0, Modifier.lifted(drag)) }
	}
}
