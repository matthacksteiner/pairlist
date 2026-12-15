package app.pairlist.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.*
import androidx.compose.ui.text.style.TextOverflow
import app.pairlist.*
import app.pairlist.R
import app.pairlist.shared.*
import app.pairlist.shared.State
import kotlinx.serialization.json.*

// The Browse tab: account, the views behind Today/Inbox/Search, and the projects.
@Composable
internal fun Browse(model: PairModel, state: State, modifier: Modifier, account: () -> Unit, notices: () -> Unit, project: (String) -> Unit,
	open: (Task) -> Unit, message: (String) -> Unit) {
	val run = actionRunner(message)
	var delete by rememberSaveable { mutableStateOf<Long?>(null) }
	var activity by remember { mutableStateOf<Pair<String, List<History>>?>(null) }
	@Composable fun row(destination: View, name: String, icon: Int, menu: @Composable () -> Unit = {}) {
		val n = remember(state, destination, model.today, model.date) { count(state, destination, model.today, model.date) }
		Row(Modifier.fillMaxWidth().heightIn(min = Tokens.navItemHeight).clickable { model.view = destination }
			.padding(horizontal = Tokens.s20, vertical = Tokens.s6), verticalAlignment = Alignment.CenterVertically) {
			Icon(painterResource(icon), null, Modifier.size(Tokens.s22))
			Text(name, Modifier.weight(1f).padding(horizontal = Tokens.s16), maxLines = 1, overflow = TextOverflow.Ellipsis)
			if (n > 0) Text(n.toString(), color = Tokens.muted, style = MaterialTheme.typography.bodySmall)
			menu()
		}
	}
	@Composable fun menu(p: Project) = Box {
		var expanded by remember { mutableStateOf(false) }
		Glyph(R.drawable.ic_ellipsis, stringResource(R.string.project_options, p.name)) { expanded = true }
		DropdownMenu(expanded, { expanded = false }) {
			@Composable fun item(name: Int, icon: Int, color: Color = Tokens.ink, action: () -> Unit) =
				DropdownMenuItem({ Text(stringResource(name), color = color) }, { expanded = false; action() },
					leadingIcon = { Icon(painterResource(icon), null, Modifier.size(Tokens.s20), tint = color) })
			val own = p.owner == state.me.id
			item(R.string.project_above, R.drawable.ic_arrow_up) { project("0?above=${p.id}") }
			item(R.string.project_below, R.drawable.ic_arrow_down) { project("0?below=${p.id}") }
			HorizontalDivider(color = Tokens.line)
			if (own) item(R.string.project_edit, R.drawable.ic_pencil) { project("${p.id}") }
			val on = p.favorite != 0
			item(if (on) R.string.favorite_remove else R.string.favorite_add, if (on) R.drawable.ic_star_off else R.drawable.ic_star) {
				run { favorite(p, !on) }
			}
			if (own) item(R.string.share, R.drawable.ic_user_plus) { project("${p.id}?share=1") }
			HorizontalDivider(color = Tokens.line)
			item(R.string.project_activity, R.drawable.ic_history) {
				run { activity = p.name to json.decodeFromJsonElement<List<History>>(Repo.online("projectActivity", buildJsonObject { put("id", p.id) })) }
			}
			if (own) {
				HorizontalDivider(color = Tokens.line)
				item(R.string.text_delete, R.drawable.ic_trash2, Tokens.danger) { delete = p.id }
			}
		}
	}
	@Composable fun link(p: Project) = row(View.ProjectView(p.id), p.name, if (p.partner == null) R.drawable.ic_hash else R.drawable.ic_users) { menu(p) }
	Column(modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
		Row(Modifier.fillMaxWidth().padding(start = Tokens.s20, end = Tokens.s6, top = Tokens.s8), verticalAlignment = Alignment.CenterVertically) {
			Row(Modifier.weight(1f).clickable(onClick = account).heightIn(min = Tokens.s48), verticalAlignment = Alignment.CenterVertically) {
				Avatar(state.me.name, true)
				Text(state.me.name, Modifier.padding(start = Tokens.s12), maxLines = 1, overflow = TextOverflow.Ellipsis,
					style = MaterialTheme.typography.titleMedium)
			}
			BadgedBox(badge = { if (state.notices.isNotEmpty()) Badge { Text(state.notices.size.toString()) } }) {
				Glyph(R.drawable.ic_bell, stringResource(R.string.notifications), notices)
			}
		}
		Spacer(Modifier.height(Tokens.s8))
		for (v in listOf(View.Upcoming, View.Calendar, View.Filters, View.Completed, View.Activity)) {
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
		state.projects.forEach { key(it.id) { link(it) } }
		// Room for the add button.
		Spacer(Modifier.height(Tokens.s64 + Tokens.s36))
	}
	delete?.let { id ->
		ConfirmEdit(stringResource(R.string.delete_project_permanently), stringResource(R.string.text_delete), { delete = null }) {
			delete = null
			run {
				Repo.online("deleteProject", buildJsonObject { put("id", id) })
				Repo.refresh()
			}
		}
	}
	activity?.let { (name, history) ->
		AlertDialog(onDismissRequest = { activity = null }, title = { Text(name) },
			text = { LazyColumn { activity(state.copy(history = history)) { activity = null; open(it) } } },
			confirmButton = { TextButton({ activity = null }) { Text(stringResource(R.string.close)) } })
	}
}

internal suspend fun favorite(p: Project, on: Boolean) {
	Repo.online("favoriteProject", buildJsonObject { put("id", p.id); put("enabled", on) })
	Repo.refresh()
}
