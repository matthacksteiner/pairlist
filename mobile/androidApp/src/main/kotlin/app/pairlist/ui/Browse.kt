package app.pairlist.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.*
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.pairlist.*
import app.pairlist.R
import app.pairlist.shared.*
import app.pairlist.shared.State
import kotlinx.serialization.json.*

// The Browse tab: account, search, the views without a tab of their own, and the projects.
@Composable
internal fun Browse(model: PairModel, state: State, modifier: Modifier, account: () -> Unit, notices: () -> Unit, project: (String) -> Unit,
	message: (String) -> Unit) {
	val run = actionRunner(message)
	// Every row is as high as a button, so the ones with an arrow are no higher than the others.
	@Composable fun row(destination: View, name: String, icon: Int, depth: Int = 0, shared: Boolean = false, end: (@Composable () -> Unit)? = null) {
		val n = remember(state, destination, model.today, model.date) { count(state, destination, model.today, model.date) }
		Row(Modifier.fillMaxWidth().heightIn(min = Tokens.s48).clickable { if (destination == View.Activity) model.showReport() else model.view = destination }
			.padding(start = Tokens.s20 + Tokens.s24 * depth, end = if (end == null) Tokens.s20 else Tokens.s6), verticalAlignment = Alignment.CenterVertically) {
			Icon(painterResource(icon), null, Modifier.size(Tokens.s22))
			// The small icon of a shared project stands after the name, like in Manage projects.
			Row(Modifier.weight(1f).padding(horizontal = Tokens.s16), Arrangement.spacedBy(Tokens.s8), Alignment.CenterVertically) {
				Text(name, Modifier.weight(1f, false), maxLines = 1, overflow = TextOverflow.Ellipsis)
				if (shared) Icon(painterResource(R.drawable.ic_users), stringResource(R.string.ui_shared), Modifier.size(Tokens.s16), tint = Tokens.muted)
			}
			if (n > 0) Text(n.toString(), color = Tokens.muted, style = MaterialTheme.typography.bodySmall)
			end?.invoke()
		}
	}
	val settings by Repo.settings.collectAsStateWithLifecycle()
	val folded = remember(settings) { settings.foldedProjects() }
	// The arrow stands below the plus of the heading. The rows without one keep its room, so the numbers line up.
	val arrows = state.projects.any { it.parent != 0L }
	@Composable fun link(p: Project, depth: Int = 0, parent: Boolean = false, tree: Boolean = false) = row(View.ProjectView(p.id), p.name,
		R.drawable.ic_hash, depth, p.shared, if (parent) { { Fold(p, p.id in folded, run) } }
		else if (tree && arrows) { { Spacer(Modifier.size(Tokens.s48)) } } else null)
	Column(modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
		Row(Modifier.fillMaxWidth().padding(start = Tokens.s20, end = Tokens.s6, top = Tokens.s8), verticalAlignment = Alignment.CenterVertically) {
			Row(Modifier.weight(1f).clickable(onClick = account).heightIn(min = Tokens.s48), verticalAlignment = Alignment.CenterVertically) {
				if (settings.local) Icon(painterResource(R.drawable.ic_sliders_horizontal), null, Modifier.size(Tokens.s24))
				else Avatar(state.me.name, true)
				Text(if (settings.local) stringResource(R.string.ui_settings) else state.me.name, Modifier.padding(start = Tokens.s12),
					maxLines = 1, overflow = TextOverflow.Ellipsis,
					style = MaterialTheme.typography.titleMedium)
			}
			BadgedBox(badge = { if (state.notices.isNotEmpty()) Badge { Text(state.notices.size.toString()) } }) {
				Glyph(R.drawable.ic_bell, stringResource(R.string.notifications), notices)
			}
		}
		Spacer(Modifier.height(Tokens.s8))
		for (v in listOf(View.Search, View.Calendar, View.Filters, View.Activity)) {
			val (_, name, icon) = tabs.first { it.first == v }
			row(v, stringResource(name), icon)
		}
		// Favorite projects come first in a group of their own and stay in the full list.
		val favorites = state.projects.filter { it.favorite != 0 }
		if (favorites.isNotEmpty()) {
			Text(stringResource(R.string.favorites), Modifier.padding(start = Tokens.s20, top = Tokens.s28, bottom = Tokens.s12),
				style = MaterialTheme.typography.titleMedium)
			favorites.forEach { key(it.id) { link(it) } }
		}
		Row(Modifier.padding(start = Tokens.s20, end = Tokens.s6, top = Tokens.s16), verticalAlignment = Alignment.CenterVertically) {
			Text(stringResource(R.string.projects), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
			Glyph(R.drawable.ic_plus, stringResource(R.string.new_project)) { project("0") }
		}
		projectTree(state.projects, folded).filter { !it.hidden }.forEach { (p, depth) ->
			key(p.id) { link(p, depth, state.projects.any { it.parent == p.id }, true) }
		}
		row(View.Projects, stringResource(R.string.ui_manage_projects), R.drawable.ic_pencil)
		// Room for the add button.
		Spacer(Modifier.height(Tokens.s64 + Tokens.s36))
	}
}

internal suspend fun favorite(p: Project, on: Boolean) {
	Repo.online("favoriteProject", buildJsonObject { put("id", p.id); put("enabled", on) })
	Repo.refresh()
}
