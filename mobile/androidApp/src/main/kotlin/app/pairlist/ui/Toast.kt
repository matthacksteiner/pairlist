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
internal fun subtaskCount(n: Int): String = "$n " + if (n == 1) tr("Unteraufgabe", "subtask") else tr("Unteraufgaben", "subtasks")

@Composable
internal fun deleteQuestion(state: State, task: Task): String {
	val n = remember(state.tasks, task.id) { descendants(state.tasks, task.id).size }
	if (n == 0) return stringResource(R.string.delete_task_permanently)
	val count = subtaskCount(n)
	return tr("Aufgabe mit $count endgültig löschen?", "Delete task with $count permanently?")
}

// Says that subtasks were completed along with their task, and offers to undo it.
@Composable
internal fun CompletedMessage(model: PairModel, host: SnackbarHostState, message: (String) -> Unit) {
	val completed = model.completed
	val scope = rememberCoroutineScope()
	val count = subtaskCount(completed?.second ?: 0)
	val text = tr("Mit $count erledigt", "Completed with $count")
	val action = tr("Rückgängig", "Undo")
	LaunchedEffect(completed) {
		val (id) = completed ?: return@LaunchedEffect
		model.completed = null
		host.currentSnackbarData?.dismiss()
		scope.launch {
			if (host.showSnackbar(text, action, duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) model.change(message) { reopen(id) }
		}
	}
}

// Says where a new task went and opens it on request. Like in Todoist, only if the current view does not show it.
@Composable
internal fun AddedMessage(model: PairModel, state: State, host: SnackbarHostState, open: (Task) -> Unit) {
	val added = model.added
	val scope = rememberCoroutineScope()
	val project = state.projects.find { it.id == added?.p }?.name ?: stringResource(R.string.inbox)
	val text = if (model.lost) tr("Aufgabe hinzugefügt, aber nicht alle Bilder.", "Task added, but not all images.")
		else tr("Zu „$project“ hinzugefügt", "Added to “$project”")
	val action = tr("Öffnen", "Open")
	LaunchedEffect(added) {
		if (added == null) return@LaunchedEffect
		model.added = null
		if (!model.lost && shows(state, added, model.view, model.today, model.date, model.filter, model.query)) return@LaunchedEffect
		host.currentSnackbarData?.dismiss()
		scope.launch { if (host.showSnackbar(text, action, duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) open(added) }
	}
}
