package app.pairlist.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.res.*
import app.pairlist.*
import app.pairlist.R
import app.pairlist.shared.*
import app.pairlist.shared.State
import kotlinx.coroutines.*
import kotlinx.serialization.json.*

@Composable
internal fun ProjectDialog(project: Project?, close: () -> Unit, share: Boolean, select: (Long) -> Unit) {
	val settings by Repo.settings.collectAsState()
	val focus = remember { FocusRequester() }
	val scope = rememberCoroutineScope()
	val context = LocalContext.current
	var name by rememberSaveable { mutableStateOf(project?.name.orEmpty()) }
	// The members as the dialog found them, and as typed: names separated by commas.
	val before = rememberSaveable { project?.people().orEmpty().drop(1).joinToString(", ") { it.name } }
	var members by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue(before, TextRange(before.length))) }
	var notes by rememberSaveable { mutableStateOf(false) }
	var confirm by rememberSaveable { mutableStateOf("") }
	var busy by remember { mutableStateOf(false) }
	var error by rememberSaveable { mutableStateOf("") }
	val snapshot by Repo.state.collectAsState()
	val owner = project == null || project.owner == snapshot?.me?.id
	val canShare = owner && !settings.local && project != null
	if (share && canShare) LaunchedEffect(Unit) { focus.requestFocus() }
	val projects = snapshot?.projects.orEmpty()
	val above = rememberSaveable { project?.parent ?: 0 }
	var parent by rememberSaveable { mutableLongStateOf(above) }
	fun names(text: String) = text.split(",").map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }
	fun missing(from: List<String>, names: List<String>) = names.filter { name -> from.none { it.equals(name, ignoreCase = true) } }
	val added = missing(names(before), names(members.text))
	val removed = missing(names(members.text), names(before))
	val changed = canShare && (added.isNotEmpty() || removed.isNotEmpty())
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
							if (changed) put("members", buildJsonArray { names(members.text).forEach { add(it) } }) else put("members", JsonNull)
							put("guest", (if (changed) names(members.text) else names(before)).firstOrNull().orEmpty())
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
	fun submit() { if (changed) confirm = "share" else save() }
	val ready = !busy && name.isNotBlank()
	val parents = listOf(0L to stringResource(R.string.ui_no_parent)) +
		parentChoices(projects, project?.id ?: 0).map { it.project.id to "\u2003".repeat(it.depth) + it.project.name }
	if (project == null) {
		// A new project is a name and a place: a sheet above the keyboard, like a new task.
		val field = remember { FocusRequester() }
		LaunchedEffect(Unit) { field.requestFocus() }
		SheetScreen(close, !busy) {
			Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Tokens.s8)) {
				PairField(name, { name = it.take(100) }, Modifier.weight(1f).focusRequester(field), singleLine = true,
					placeholder = { Text(stringResource(R.string.project_name)) },
					keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
					keyboardActions = KeyboardActions(onDone = { if (ready) save() }))
				SendButton(stringResource(R.string.new_project), ready) { save() }
			}
			EditChoice(stringResource(R.string.ui_parent_project), parent, parents) { parent = it }
			if (error.isNotEmpty()) Text(error, color = Tokens.danger)
		}
	} else FormScreen(stringResource(R.string.project_settings), close, stringResource(R.string.save), ready, ::submit, !busy) {
		PairField(name, { name = it.take(100) }, Modifier.fillMaxWidth(), singleLine = true, readOnly = !owner, title = stringResource(R.string.project_name))
		EditChoice(stringResource(R.string.ui_parent_project), parent, parents) { parent = it }
		if (!project.importNotes.isNullOrBlank()) {
			TextButton({ notes = !notes }, Modifier.offset(x = -Tokens.s12)) { Text(stringResource(R.string.todoist_project_comments)) }
			if (notes) Text(project.importNotes.orEmpty())
		}
		if (canShare) {
			PairField(members, { members = it }, Modifier.fillMaxWidth().focusRequester(focus), singleLine = true, title = stringResource(R.string.share_with),
				placeholder = { Text(stringResource(R.string.usernames_separated_by_commas)) })
				// People from the other projects. Tapping one keeps the keyboard up for the next name.
				FlowRow(horizontalArrangement = Arrangement.spacedBy(Tokens.s6)) {
					for (person in memberSuggestions(projects, snapshot?.me?.id ?: 0, members.text)) SuggestionChip({
						val text = pickMember(members.text, person)
						members = TextFieldValue(text, TextRange(text.length))
					}, { Text(person) })
				}
			Text(stringResource(R.string.they_can_edit_all_tasks_remove_a_name), color = Tokens.muted, style = MaterialTheme.typography.bodySmall)
		}
		if (error.isNotEmpty()) Text(error, color = Tokens.danger)
		// Moved by the inner edge of the button, so its text starts where the fields do.
		if (owner) TextButton({ confirm = "delete" }, Modifier.padding(top = Tokens.s12).offset(x = -Tokens.s12), enabled = !busy) {
			Text(stringResource(R.string.text_delete), color = Tokens.danger)
		}
	}
	if (confirm == "delete" || (confirm == "share" && canShare)) {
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
	fun send() = run {
		Repo.online("section", buildJsonObject { put("p", id); put("name", name.trim()); put("remove", remove) })
		Repo.refresh()
		close()
	}
	if (remove) PairDialog(onDismissRequest = close,
		title = { Text(stringResource(R.string.remove_empty_section)) },
		text = { Text(name) },
		confirmButton = { TextButton(::send) { Text(stringResource(R.string.text_delete)) } },
		dismissButton = { TextButton(close) { Text(stringResource(R.string.cancel)) } })
	else {
		val field = remember { FocusRequester() }
		LaunchedEffect(Unit) { field.requestFocus() }
		InputSheet(close) {
			Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Tokens.s8)) {
				PairField(name, { name = it.take(80) }, Modifier.weight(1f).focusRequester(field), singleLine = true,
					placeholder = { Text(stringResource(R.string.add_section)) },
					keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
					keyboardActions = KeyboardActions(onDone = { if (name.isNotBlank()) send() }))
				SendButton(stringResource(R.string.add_section), name.isNotBlank()) { send() }
			}
		}
	}
}
