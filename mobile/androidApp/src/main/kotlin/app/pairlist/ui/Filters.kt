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
internal fun Filters(model: PairModel, state: State) {
	val f = model.filter
	val tags = remember(state) { state.tasks.flatMap { it.labels.split(" ") }.filter { it.isNotBlank() }.distinct().sorted() }
	LaunchedEffect(state.projects, tags, f) {
		model.filter = f.copy(
			scope = f.scope?.takeIf { id -> id == 0L || state.projects.any { it.id == id } },
			tag = f.tag.takeIf { it in tags }.orEmpty(),
		)
	}
	FlowRow(Modifier.padding(horizontal = Tokens.s14), horizontalArrangement = Arrangement.spacedBy(Tokens.s6)) {
		EditChoice(stringResource(R.string.project), f.scope,
			listOf(null to stringResource(R.string.all_projects), 0L to stringResource(R.string.inbox)) +
				state.projects.map { it.id to it.name }) { model.filter = f.copy(scope = it) }
		EditChoice(stringResource(R.string.priority), f.priority,
			listOf(null to stringResource(R.string.any_priority)) + (1..4).map { it to "P$it" }) { model.filter = f.copy(priority = it) }
		EditChoice(stringResource(R.string.assigned_to), f.person,
			listOf("" to stringResource(R.string.anyone), "me" to stringResource(R.string.assigned_to_me),
				"other" to stringResource(R.string.other_person), "none" to stringResource(R.string.unassigned))) {
			model.filter = f.copy(person = it)
		}
		EditChoice(stringResource(R.string.labels), f.tag, listOf("" to stringResource(R.string.all_labels)) +
			tags.map { it to it }) { model.filter = f.copy(tag = it) }
		EditChoice(stringResource(R.string.due_date), f.due, listOf("" to stringResource(R.string.any_date),
			"overdue" to stringResource(R.string.overdue), "none" to stringResource(R.string.no_date))) { model.filter = f.copy(due = it) }
		TextButton({ model.filter = Filter() }) { Text(stringResource(R.string.reset)) }
	}
}
