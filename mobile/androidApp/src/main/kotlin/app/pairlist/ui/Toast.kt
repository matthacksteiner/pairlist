package app.pairlist.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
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
import kotlinx.serialization.json.*

@Composable
internal fun actionRunner(message: (String) -> Unit): (suspend () -> Unit) -> Unit {
	val scope = rememberCoroutineScope()
	val context = LocalContext.current
	return { action ->
		scope.launch {
			try { action() }
			catch (e: CancellationException) { throw e }
			catch (e: Exception) { message(errorText(context, e.message ?: "Request failed")) }
		}
	}
}

@Composable
internal fun subtaskCount(n: Int): String = pluralStringResource(R.plurals.ui_count_subtasks, n, n)

@Composable
internal fun deleteQuestion(state: State, task: Task): String {
	val n = remember(state.tasks, task.id) { descendants(state.tasks, task.id).size }
	if (n == 0) return stringResource(R.string.delete_task_permanently)
	val count = subtaskCount(n)
	return stringResource(R.string.ui_delete_task_with, count)
}

// Confirms a completion, names the subtasks that went along and offers to undo it.
// A new message replaces the one on screen.
@Composable
internal fun CompletedMessage(model: PairModel, host: SnackbarHostState, message: (String) -> Unit) {
	val completed = model.completed
	val scope = rememberCoroutineScope()
	val below = completed?.second ?: 0
	val count = subtaskCount(below)
	val text = if (below > 0) stringResource(R.string.ui_completed_with, count) else stringResource(R.string.completed)
	val action = stringResource(R.string.undo)
	LaunchedEffect(completed) {
		val (id) = completed ?: return@LaunchedEffect
		model.completed = null
		host.currentSnackbarData?.dismiss()
		scope.launch {
			if (host.showSnackbar(text, action, duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) model.change(message) { reopen(id) }
		}
	}
}

// Says where a new task went and opens it on request, but only if the current view does not show it.
@Composable
internal fun AddedMessage(model: PairModel, state: State, host: SnackbarHostState, open: (Task) -> Unit) {
	val added = model.added
	val scope = rememberCoroutineScope()
	val project = state.projects.find { it.id == added?.p }?.name ?: stringResource(R.string.inbox)
	val text = if (model.lost) stringResource(R.string.ui_task_added_but_not_all_images)
		else stringResource(R.string.ui_added_to_project, project)
	val action = stringResource(R.string.ui_open)
	LaunchedEffect(added) {
		if (added == null) return@LaunchedEffect
		model.added = null
		if (!model.lost && shows(state, added, model.view, model.today, model.date, model.filter, model.query)) return@LaunchedEffect
		host.currentSnackbarData?.dismiss()
		scope.launch { if (host.showSnackbar(text, action, duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) open(added) }
	}
}
