package app.pairlist.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.*
import app.pairlist.*
import app.pairlist.R
import app.pairlist.shared.*
import app.pairlist.shared.State
import kotlinx.coroutines.*
import kotlinx.serialization.json.*

@Composable
internal fun ProjectDialog(project: Project?, close: () -> Unit, share: Boolean, spot: Pair<String, Long>?, select: (Long) -> Unit) {
	val focus = remember { FocusRequester() }
	if (share) LaunchedEffect(Unit) { focus.requestFocus() }
	val scope = rememberCoroutineScope()
	val context = LocalContext.current
	var name by rememberSaveable { mutableStateOf(project?.name.orEmpty()) }
	var guest by rememberSaveable { mutableStateOf(project?.guest.orEmpty()) }
	var notes by rememberSaveable { mutableStateOf(false) }
	var confirm by rememberSaveable { mutableStateOf("") }
	var busy by remember { mutableStateOf(false) }
	var error by rememberSaveable { mutableStateOf("") }
	val snapshot by Repo.state.collectAsState()
	val owner = project == null || project.owner == snapshot?.me?.id
	fun save(delete: Boolean = false) {
		if (busy || !owner) return
		busy = true
		scope.launch {
			try {
				val ids = Repo.state.value?.projects.orEmpty().map { it.id }
				Repo.online(if (delete) "deleteProject" else "project", buildJsonObject {
					project?.let { put("id", it.id) }
					if (project == null) spot?.let { (key, id) -> put(key, id) }
					if (!delete) { put("name", name.trim()); put("guest", guest.trim()) }
				})
				val fresh = Repo.refresh()
				if (project == null) fresh?.projects?.find { it.id !in ids && it.name == name.trim() }?.let { select(it.id) }
				close()
			} catch (e: CancellationException) { throw e }
			catch (e: Exception) { error = errorText(context, e.message ?: "Request failed") }
			finally { busy = false }
		}
	}
	Surface(shape = MaterialTheme.shapes.extraLarge) {
		Column(Modifier.verticalScroll(rememberScrollState()).padding(Tokens.s22), verticalArrangement = Arrangement.spacedBy(Tokens.s12)) {
			Text(stringResource(if (project == null) R.string.new_project else R.string.project_settings), style = MaterialTheme.typography.titleLarge)
			OutlinedTextField(name, { name = it.take(100) }, singleLine = true, readOnly = !owner,
				label = { Text(stringResource(R.string.project_name)) })
			if (!project?.importNotes.isNullOrBlank()) {
				TextButton({ notes = !notes }) { Text(stringResource(R.string.todoist_project_comments)) }
				if (notes) Text(project?.importNotes.orEmpty())
			}
			if (owner && project != null) {
				OutlinedTextField(guest, { guest = it.take(32) }, Modifier.focusRequester(focus), singleLine = true,
					label = { Text(stringResource(R.string.share_with)) }, placeholder = { Text(stringResource(R.string.partner_s_username)) })
				Text(stringResource(R.string.they_can_edit_all_tasks_clear_the_username_to_revoke_ac), style = MaterialTheme.typography.bodySmall)
				TextButton({ confirm = "delete" }, enabled = !busy) { Text(stringResource(R.string.text_delete), color = Tokens.danger) }
			}
			if (error.isNotEmpty()) Text(error, color = Tokens.danger)
			if (owner) YellowButton(stringResource(R.string.save), !busy && name.isNotBlank()) {
				if (project != null && guest.trim() != project.guest.orEmpty()) confirm = "share" else save()
			}
			TextButton(close) { Text(stringResource(R.string.close)) }
		}
	}
	if (confirm.isNotEmpty()) {
		val delete = confirm == "delete"
		ConfirmEdit(when {
			delete -> stringResource(R.string.delete_project_permanently)
			guest.isBlank() -> stringResource(R.string.remove_access)
			else -> stringResource(R.string.share_all_project_tasks_with).trim() + " " + guest.trim() + "?"
		}, stringResource(if (delete) R.string.text_delete else R.string.save), { confirm = "" }) {
			confirm = ""
			save(delete)
		}
	}
}

@Composable
internal fun SectionDialog(id: Long, section: String, close: () -> Unit, message: (String) -> Unit) {
	var name by rememberSaveable { mutableStateOf(section) }
	val run = actionRunner(message)
	val remove = section.isNotBlank()
	AlertDialog(onDismissRequest = close,
		title = { Text(stringResource(if (remove) R.string.remove_empty_section else R.string.add_section)) },
		text = { if (remove) Text(name) else OutlinedTextField(name, { name = it.take(80) }, singleLine = true) },
		confirmButton = {
			TextButton({
				run {
					Repo.online("section", buildJsonObject { put("p", id); put("name", name.trim()); put("remove", remove) })
					Repo.refresh()
					close()
				}
			}, enabled = name.isNotBlank()) { Text(stringResource(if (remove) R.string.text_delete else R.string.save)) }
		}, dismissButton = { TextButton(close) { Text(stringResource(R.string.cancel)) } })
}
