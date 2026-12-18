package app.pairlist.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.shape.RoundedCornerShape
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
internal fun ProjectDialog(project: Project?, close: () -> Unit, share: Boolean, select: (Long) -> Unit) {
	val focus = remember { FocusRequester() }
	if (share) LaunchedEffect(Unit) { focus.requestFocus() }
	val scope = rememberCoroutineScope()
	val context = LocalContext.current
	var name by rememberSaveable { mutableStateOf(project?.name.orEmpty()) }
	// The members as the dialog found them, and as typed: names separated by commas.
	val before = rememberSaveable { project?.people().orEmpty().drop(1).joinToString(", ") { it.name } }
	var members by rememberSaveable { mutableStateOf(before) }
	var notes by rememberSaveable { mutableStateOf(false) }
	var confirm by rememberSaveable { mutableStateOf("") }
	var busy by remember { mutableStateOf(false) }
	var error by rememberSaveable { mutableStateOf("") }
	val snapshot by Repo.state.collectAsState()
	val owner = project == null || project.owner == snapshot?.me?.id
	val projects = snapshot?.projects.orEmpty()
	val above = rememberSaveable { project?.parent ?: 0 }
	var parent by rememberSaveable { mutableLongStateOf(above) }
	fun names(text: String) = text.split(",").map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }
	fun missing(from: List<String>, names: List<String>) = names.filter { name -> from.none { it.equals(name, ignoreCase = true) } }
	val added = missing(names(before), names(members))
	val removed = missing(names(members), names(before))
	val changed = owner && project != null && (added.isNotEmpty() || removed.isNotEmpty())
	fun save(delete: Boolean = false) {
		if (busy) return
		busy = true
		scope.launch {
			try {
				val ids = Repo.state.value?.projects.orEmpty().map { it.id }
				if (delete || owner || parent != above) Repo.online(if (delete) "deleteProject" else if (owner) "project" else "moveProject", buildJsonObject {
					project?.let { put("id", it.id) }
					// Left alone it stays out: it may have moved on another device.
					if (!delete && (project == null || parent != above)) put("parent", parent)
					if (!delete && owner) {
						put("name", name.trim())
						// Sent only when changed, so renaming keeps whoever joined meanwhile. A server from before
						// members reads the one partner from "guest" instead and needs it on every save.
						if (project != null) {
							if (changed) put("members", buildJsonArray { names(members).forEach { add(it) } }) else put("members", JsonNull)
							put("guest", (if (changed) names(members) else names(before)).firstOrNull().orEmpty())
						}
					}
				})
				// Show where it went.
				if (!delete) generateSequence(parent) { at -> projects.find { it.id == at }?.parent }.takeWhile { it != 0L }.forEach { Repo.setFolded(it, false) }
				val fresh = Repo.refresh()
				if (project == null) fresh?.projects?.find { it.id !in ids && it.name == name.trim() }?.let { select(it.id) }
				close()
			} catch (e: CancellationException) { throw e }
			catch (e: Exception) { error = errorText(context, e.message ?: "Request failed") }
			finally { busy = false }
		}
	}
	// The measure and the action row of PairDialog, inside the dialog the navigation opens.
	Surface(shape = RoundedCornerShape(Tokens.dialogRadius), color = MaterialTheme.colorScheme.surfaceContainerHigh, contentColor = Tokens.ink) {
		Column(Modifier.verticalScroll(rememberScrollState()).padding(Tokens.dialogPadding), verticalArrangement = Arrangement.spacedBy(Tokens.s12)) {
			Text(stringResource(if (project == null) R.string.new_project else R.string.project_settings), style = MaterialTheme.typography.titleLarge)
			PairField(name, { name = it.take(100) }, singleLine = true, readOnly = !owner,
				label = { Text(stringResource(R.string.project_name)) })
			EditChoice(tr("Hauptprojekt", "Parent project"), parent, listOf(0L to tr("Kein Hauptprojekt", "No parent")) +
				parentChoices(projects, project?.id ?: 0).map { it.project.id to "\u2003".repeat(it.depth) + it.project.name }) { parent = it }
			if (!project?.importNotes.isNullOrBlank()) {
				TextButton({ notes = !notes }) { Text(stringResource(R.string.todoist_project_comments)) }
				if (notes) Text(project?.importNotes.orEmpty())
			}
			if (owner && project != null) {
				PairField(members, { members = it }, Modifier.focusRequester(focus), singleLine = true,
					label = { Text(stringResource(R.string.share_with)) }, placeholder = { Text(stringResource(R.string.usernames_separated_by_commas)) })
				Text(stringResource(R.string.they_can_edit_all_tasks_remove_a_name), style = MaterialTheme.typography.bodySmall)
				TextButton({ confirm = "delete" }, enabled = !busy) { Text(stringResource(R.string.text_delete), color = Tokens.danger) }
			}
			if (error.isNotEmpty()) Text(error, color = Tokens.danger)
			// Wraps like the actions of PairDialog when large text leaves no room for both.
			FlowRow(Modifier.fillMaxWidth().padding(top = Tokens.s4), Arrangement.spacedBy(Tokens.s8, Alignment.End), Arrangement.spacedBy(Tokens.s4),
				itemVerticalAlignment = Alignment.CenterVertically) {
				TextButton(close) { Text(stringResource(R.string.close)) }
				Button({ if (changed) confirm = "share" else save() }, enabled = !busy && name.isNotBlank()) { Text(stringResource(R.string.save)) }
			}
		}
	}
	if (confirm.isNotEmpty()) {
		val delete = confirm == "delete"
		val share = stringResource(R.string.share_all_project_tasks_with).trim()
		val revoke = stringResource(R.string.remove_access_for).trim()
		ConfirmEdit(if (delete) deleteQuestion(project, snapshot) else listOfNotNull(
			added.takeIf { it.isNotEmpty() }?.let { "$share ${it.joinToString(", ")}?" },
			removed.takeIf { it.isNotEmpty() }?.let { "$revoke ${it.joinToString(", ")}?" },
		).joinToString("\n"), stringResource(if (delete) R.string.text_delete else R.string.save), { confirm = "" }) {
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
	PairDialog(onDismissRequest = close,
		title = { Text(stringResource(if (remove) R.string.remove_empty_section else R.string.add_section)) },
		text = { if (remove) Text(name) else PairField(name, { name = it.take(80) }, singleLine = true) },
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
