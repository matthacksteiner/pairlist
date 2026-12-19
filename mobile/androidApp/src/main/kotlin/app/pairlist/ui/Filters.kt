package app.pairlist.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.*
import app.pairlist.*
import app.pairlist.shared.*
import app.pairlist.shared.State
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import app.pairlist.R

@Composable
internal fun Filters(model: PairModel, state: State, local: Boolean) {
	val f = model.filter
	val tags = remember(state) { state.tasks.flatMap { it.labels.split(" ") }.filter { it.isNotBlank() }.distinct().sorted() }
	LaunchedEffect(state.projects, tags, f) {
		model.filter = f.copy(
			scope = f.scope?.takeIf { id -> id == 0L || state.projects.any { it.id == id } },
			tag = f.tag.takeIf { it in tags }.orEmpty(),
		)
	}
	// The same chips as in the report. Each one names its choice, so it needs no label in front.
	FlowRow(Modifier.padding(horizontal = Tokens.s20), horizontalArrangement = Arrangement.spacedBy(Tokens.s8)) {
		Pick(f.scope, listOf(null to stringResource(R.string.all_projects), 0L to stringResource(R.string.inbox)) +
			state.projects.map { it.id to it.name }, stringResource(R.string.project)) { model.filter = f.copy(scope = it) }
		Pick(f.priority, listOf(null to stringResource(R.string.any_priority)) + (1..4).map { it to "P$it" },
			stringResource(R.string.priority)) { model.filter = f.copy(priority = it) }
		if (!local) Pick(f.person, listOf("" to stringResource(R.string.anyone), "me" to stringResource(R.string.assigned_to_me),
			"other" to stringResource(R.string.other_person), "none" to stringResource(R.string.unassigned)),
			stringResource(R.string.assigned_to)) { model.filter = f.copy(person = it) }
		Pick(f.tag, listOf("" to stringResource(R.string.all_labels)) + tags.map { it to it },
			stringResource(R.string.labels)) { model.filter = f.copy(tag = it) }
		Pick(f.due, listOf("" to stringResource(R.string.any_date), "overdue" to stringResource(R.string.overdue),
			"none" to stringResource(R.string.no_date)), stringResource(R.string.due_date)) { model.filter = f.copy(due = it) }
		// Only when something is filtered: with nothing chosen there is nothing to reset.
		if (f != Filter()) TextButton({ model.filter = Filter() }, Modifier.align(Alignment.CenterVertically)) { Text(stringResource(R.string.reset)) }
	}
}
