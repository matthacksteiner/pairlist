package app.pairlist.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.*
import androidx.compose.ui.text.style.TextOverflow
import app.pairlist.PairModel
import app.pairlist.R
import app.pairlist.shared.*
import app.pairlist.shared.State

// The Browse tab: account, the views behind Today/Inbox/Search, and the projects.
@Composable
internal fun Browse(model: PairModel, state: State, modifier: Modifier, account: () -> Unit, notices: () -> Unit, project: (Long) -> Unit) {
	@Composable fun row(destination: View, name: String, icon: Int) {
		val n = remember(state, destination, model.today, model.date) { count(state, destination, model.today, model.date) }
		Row(Modifier.fillMaxWidth().heightIn(min = Tokens.navItemHeight).clickable { model.view = destination }
			.padding(horizontal = Tokens.s20, vertical = Tokens.s6), verticalAlignment = Alignment.CenterVertically) {
			Icon(painterResource(icon), null, Modifier.size(Tokens.s22))
			Text(name, Modifier.weight(1f).padding(horizontal = Tokens.s16), maxLines = 1, overflow = TextOverflow.Ellipsis)
			if (n > 0) Text(n.toString(), color = Tokens.muted, style = MaterialTheme.typography.bodySmall)
		}
	}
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
		for (v in listOf(View.Upcoming, View.Calendar, View.Filters, View.Favorites, View.Completed, View.Activity)) {
			val (_, name, icon) = tabs.first { it.first == v }
			row(v, stringResource(name), icon)
		}
		Row(Modifier.padding(start = Tokens.s20, end = Tokens.s6, top = Tokens.s16), verticalAlignment = Alignment.CenterVertically) {
			Text(stringResource(R.string.projects), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
			Glyph(R.drawable.ic_plus, stringResource(R.string.new_project)) { project(0) }
		}
		state.projects.forEach { row(View.ProjectView(it.id), it.name, if (it.partner == null) R.drawable.ic_hash else R.drawable.ic_users) }
		// Room for the add button.
		Spacer(Modifier.height(Tokens.s64 + Tokens.s36))
	}
}
