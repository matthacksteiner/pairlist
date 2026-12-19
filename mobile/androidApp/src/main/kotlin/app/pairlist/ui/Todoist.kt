package app.pairlist.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.pairlist.R
import app.pairlist.Repo
import app.pairlist.readDocument
import app.pairlist.shared.ApiError
import app.pairlist.shared.State
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*

private fun JsonObject.field(key: String) = get(key)?.jsonPrimitive?.contentOrNull.orEmpty()

class ImportRow(val source: JsonObject) {
	val duplicate = source.field("duplicate") == "true"
	val tasks = source.getValue("tasks").jsonArray
	val people = source.getValue("people").jsonArray
	val assigned = mutableStateListOf<String>().apply { repeat(people.size) { add("") } }
	// A repetition starts on its next date from today unless the user picks another one.
	val dates = mutableStateMapOf<Int, String>().apply {
		tasks.forEachIndexed { index, task -> task.jsonObject.field("next").takeIf { it.isNotEmpty() }?.let { put(index, it) } }
	}
	val unresolved = tasks.count { it.jsonObject.field("raw").isNotBlank() }
	var selected by mutableStateOf(!duplicate)
	var sharing by mutableStateOf(false)
	var expanded by mutableStateOf(false)
	var name by mutableStateOf(source.field("name"))
	var guest by mutableStateOf("")
	fun choice(local: Boolean) = buildJsonObject {
		put("key", source.getValue("key"))
		put("name", name.trim())
		if (!local) {
			put("guest", guest.trim())
			put("people", buildJsonArray { for (person in assigned) add(person) })
		}
		put("dates", buildJsonObject { for ((index, day) in dates) put(index.toString(), day) })
	}
}

// Survives rotation and theme or locale changes, and is dropped with the screen.
class TodoistState : ViewModel() {
	var files by mutableStateOf<JsonArray?>(null)
	var rows by mutableStateOf<List<ImportRow>?>(null)
	var result by mutableStateOf<JsonObject?>(null)
	var cannotUndo by mutableStateOf(false)
	var busy by mutableStateOf(false)
	var error by mutableStateOf("")
	var finished by mutableStateOf(false)

	// The Base64 files can be several MB; they must not outlive the screen.
	override fun onCleared() {
		files = null
		rows = null
	}

	// Runs in the ViewModel scope, so a rotation cannot cancel a request whose result the user needs (the undo handle).
	fun perform(mapError: (Exception) -> String, action: suspend () -> Unit) {
		if (busy) return
		busy = true
		error = ""
		viewModelScope.launch {
			try {
				action()
			} catch (e: CancellationException) {
				throw e
			} catch (e: Exception) {
				if (e.message == "Project name taken") rows?.filter { it.selected }?.forEach { it.sharing = true }
				error = mapError(e)
			} finally { busy = false }
		}
	}
}


@Composable
private fun ImportProject(row: ImportRow, busy: Boolean, local: Boolean) {
	val enabled = row.selected && !busy
	HorizontalDivider()
	Row(verticalAlignment = Alignment.CenterVertically) {
		Checkbox(row.selected, { row.selected = it }, enabled = !busy && !row.duplicate)
		Text(row.source.field("name"), style = MaterialTheme.typography.titleMedium)
	}
	val sections = row.source.field("sections").toIntOrNull() ?: 0
	val comments = row.source.field("comments").toIntOrNull() ?: 0
	Text(pluralStringResource(R.plurals.ui_count_tasks, row.tasks.size, row.tasks.size) + " · " +
		pluralStringResource(R.plurals.ui_count_sections, sections, sections) +
		(if (comments > 0) " · " + pluralStringResource(R.plurals.ui_count_project_comments, comments, comments) else ""),
		style = MaterialTheme.typography.bodySmall)
	if (row.duplicate) {
		Text(stringResource(R.string.error_already_imported))
		return
	}
	if (!local) TextButton({ row.sharing = !row.sharing }, enabled = enabled) {
		Text(stringResource(R.string.project_sharing) + " · " + row.guest.ifBlank { stringResource(R.string.text_private) })
	}
	if (local || row.sharing && enabled) {
		PairField(row.name, { row.name = it.take(100) }, Modifier.fillMaxWidth(), enabled = enabled,
			singleLine = true, label = { Text(stringResource(R.string.new_project_name)) })
	}
	if (!local && row.sharing && enabled) {
		PairField(row.guest, { name ->
			row.guest = name.take(32)
			if (row.guest.isBlank()) row.assigned.indices.forEach { if (row.assigned[it] == "guest") row.assigned[it] = "" }
		}, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.share_with)) },
			placeholder = { Text(stringResource(R.string.pairlist_username_optional)) })
		Text(stringResource(R.string.this_person_can_view_and_edit_every_task))
		val options = listOf("" to stringResource(R.string.notes_only), "me" to stringResource(R.string.assign_to_me)) +
			if (row.guest.isBlank()) emptyList() else listOf("guest" to stringResource(R.string.assign_to_partner))
		row.people.forEachIndexed { index, person ->
			EditChoice(person.jsonPrimitive.content.substringBefore(" ("), row.assigned[index], options) { row.assigned[index] = it }
		}
	}
	if (row.tasks.isNotEmpty()) TextButton({ row.expanded = !row.expanded }, enabled = enabled) {
		Text(if (row.unresolved == 0) stringResource(R.string.view_tasks)
			else pluralStringResource(R.plurals.ui_count_dates_to_review, row.unresolved, row.unresolved))
	}
}

@Composable
fun Todoist(state: State, onClose: () -> Unit, message: (String) -> Unit, model: TodoistState = viewModel()) {
	val context = LocalContext.current
	val appContext = context.applicationContext
	var files by model::files
	var rows by model::rows
	var result by model::result
	var cannotUndo by model::cannotUndo
	val busy = model.busy
	val settings by Repo.settings.collectAsStateWithLifecycle()
	val local = settings.local
	val onCloseNow by rememberUpdatedState(onClose)
	LaunchedEffect(model.finished) { if (model.finished) onCloseNow() }
	LaunchedEffect(model.error) { if (model.error.isNotEmpty()) { message(model.error); model.error = "" } }
	var confirm by rememberSaveable { mutableStateOf("") }
	val maximum = stringResource(R.string.empty_file_or_larger_than_5_mib)
	val badExport = stringResource(R.string.invalid_todoist_export_check_your_zip_or_csv)
	val lost = stringResource(R.string.connection_lost_check_your_projects_before_retrying)
	val expired = stringResource(R.string.projects_changed_or_time_expired_nothing_was_removed)
	val zone = remember { ZoneId.systemDefault().id }

	fun perform(action: suspend () -> Unit) = model.perform({ e ->
		when (e.message) {
			"Empty file or larger than 5 MiB" -> maximum
			"Server unreachable" -> lost
			"Invalid Todoist export" -> badExport
			else -> errorText(appContext, e.message ?: "Request failed")
		}
	}, action)
	val account = state.me.id
	fun payload(data: JsonArray, selected: JsonArray? = null) = buildJsonObject {
		put("accountId", account)
		put("zone", zone)
		put("files", data)
		if (selected != null) put("selected", selected)
	}
	val picker = rememberLauncherForActivityResult(OpenMultipleDocuments()) { uris ->
		if (uris.isNotEmpty()) perform {
			val data = withContext(Dispatchers.IO) {
				var remaining = 5 * 1024 * 1024
				val entries = uris.map { uri ->
					val file = readDocument(appContext, uri, remaining, allowEmpty = true)
					remaining -= file.size
					// The server decides by extension, and some providers hand out display names without one.
					val name = if (file.name.substringAfterLast('.', "").lowercase() in setOf("zip", "csv")) file.name
						else file.name + if (file.data.startsWith("UEsD")) ".zip" else ".csv"
					buildJsonObject { put("name", name); put("data", file.data) }
				}
				JsonArray(entries)
			}
			val preview = Repo.online("todoistPreview", payload(data)).jsonObject
			rows = preview.getValue("projects").jsonArray.map { ImportRow(it.jsonObject) }
			files = data
		}
	}
	val projects = rows.orEmpty()
	val selected = projects.filter { it.selected }
	val shared = if (local) emptyList() else selected.filter { it.guest.isNotBlank() }
	fun startImport() {
		confirm = ""
		val data = files ?: return
		perform {
			result = Repo.online("todoistImport", payload(data, JsonArray(selected.map { it.choice(local) }))).jsonObject
			files = null
			rows = null
			Repo.refresh()
		}
	}
	val complete = result
	val undo = stringResource(R.string.undo)
	val import = stringResource(R.string.text_import)
	BackHandler(enabled = busy) {}
	Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(horizontal = Tokens.s20, vertical = Tokens.s16),
		verticalArrangement = Arrangement.spacedBy(Tokens.s8)) {
		BackTitle(if (complete != null) stringResource(R.string.import_complete) else stringResource(R.string.import_from_todoist), !busy) {
			if (rows != null) { rows = null; files = null } else onClose()
		}
		if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
		if (complete != null) {
			val imported = complete.getValue("imported").jsonArray
			val tasks = imported.sumOf { it.jsonObject.getValue("count").jsonPrimitive.int }
			Text(pluralStringResource(R.plurals.ui_count_projects, imported.size, imported.size) + " · " + pluralStringResource(R.plurals.ui_count_tasks, tasks, tasks))
			Text(if (cannotUndo) expired else stringResource(R.string.you_can_undo_this_import_here_for_15_minutes_if_the_pro))
			OutlinedButton({ confirm = "undo" }, enabled = !busy && !cannotUndo, shape = RoundedCornerShape(Tokens.controlRadius)) { Text(undo) }
		} else if (rows == null) {
			Text(stringResource(R.string.choose_a_todoist_backup_zip_or_export_individual_projec))
			Text(stringResource(if (local) R.string.ui_todoist_reads_files_on_device
				else R.string.up_to_5_mib_pairlist_reads_files_on_your_server_project))
			PairButton({ picker.launch(arrayOf("*/*")) }, enabled = !busy) { Text(stringResource(R.string.choose_files)) }
		} else {
			LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Tokens.s8)) {
				item {
					Text(stringResource(if (local) R.string.ui_todoist_projects_stay_private
						else R.string.each_selected_project_is_created_separately_and_stays_p))
					Text(stringResource(R.string.unresolved_dates_times_reminders_and_task_comments_are_),
						style = MaterialTheme.typography.bodySmall)
					val pick = projects.any { !it.duplicate && !it.selected }
					if (projects.count { !it.duplicate } > 1) TextButton({
						projects.filterNot { it.duplicate }.forEach { it.selected = pick }
					}, enabled = !busy) { Text(if (pick) stringResource(R.string.select_all) else stringResource(R.string.deselect_all)) }
				}
				for (row in projects) {
					item { Column { ImportProject(row, busy, local) } }
					if (row.expanded && row.selected) itemsIndexed(row.tasks) { index, element ->
						val task = element.jsonObject
						Column {
							Text((if (task.field("parent").isNotEmpty()) "↳ " else "") + task.field("title") + " " + task.field("due") +
								(if (task.field("due").isNotEmpty() && task.field("time").isNotEmpty()) " " + task.field("time") else ""))
							if (task.field("raw").isNotEmpty()) {
								val day = row.dates[index].orEmpty()
								FlowRow {
									var picking by remember { mutableStateOf(false) }
									if (picking) WhenPicker(stringResource(R.string.date), dayOr(day, java.time.LocalDate.now()), null, AskTime.No, { picking = false }) { on, _, _ ->
										row.dates[index] = on.toString()
									}
									TextButton({ picking = true }, enabled = !busy) {
										Text(task.field("raw") + " · " + day.ifEmpty {
											if (task.field("repeat").isNotBlank()) stringResource(R.string.next_occurrence) else stringResource(R.string.date)
										})
									}
									if (day.isNotBlank()) TextButton({ row.dates.remove(index) }, enabled = !busy) { Text(stringResource(R.string.remove)) }
								}
							}
						}
					}
				}
			}
			PairButton({ if (shared.isNotEmpty()) confirm = "share" else startImport() }, enabled = !busy && selected.isNotEmpty() &&
				selected.all { it.name.isNotBlank() }) { Text("$import (${selected.size})") }
		}
	}
	if (!local && confirm == "share") ConfirmEdit(stringResource(R.string.share_these_projects) + "\n" +
		shared.joinToString("\n") { it.name + " → " + it.guest }, import, { confirm = "" }, ::startImport)
	if (confirm == "undo" && complete != null) ConfirmEdit(stringResource(R.string.remove_all_projects_from_this_import), undo, { confirm = "" }) {
		confirm = ""
		perform {
			try {
				Repo.online("todoistUndo", buildJsonObject { put("accountId", account); put("batch", complete.getValue("batch")) })
			} catch (e: ApiError) {
				if (e.status != 409) throw e
				cannotUndo = true
				return@perform
			}
			Repo.refresh()
			model.finished = true
		}
	}
}
