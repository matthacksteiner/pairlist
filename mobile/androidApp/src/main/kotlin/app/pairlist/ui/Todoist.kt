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
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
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
	fun choice() = buildJsonObject {
		put("key", source.getValue("key"))
		put("name", name.trim())
		put("guest", guest.trim())
		put("people", buildJsonArray { for (person in assigned) add(person) })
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

private fun plural(count: Int, one: String, other: String) = "$count " + if (count == 1) one else other

@Composable
private fun ImportProject(row: ImportRow, busy: Boolean) {
	val enabled = row.selected && !busy
	HorizontalDivider()
	Row(verticalAlignment = Alignment.CenterVertically) {
		Checkbox(row.selected, { row.selected = it }, enabled = !busy && !row.duplicate)
		Text(row.source.field("name"), style = MaterialTheme.typography.titleMedium)
	}
	val sections = row.source.field("sections").toIntOrNull() ?: 0
	val comments = row.source.field("comments").toIntOrNull() ?: 0
	Text(plural(row.tasks.size, tr("Aufgabe", "task"), tr("Aufgaben", "tasks")) + " · " +
		plural(sections, tr("Abschnitt", "section"), tr("Abschnitte", "sections")) +
		(if (comments > 0) " · $comments " + tr("Projektkommentare", "project comments") else ""),
		style = MaterialTheme.typography.bodySmall)
	if (row.duplicate) {
		Text(tr("Bereits importiert", "Already imported"))
		return
	}
	TextButton({ row.sharing = !row.sharing }, enabled = enabled) {
		Text(tr("Projekt & Freigabe", "Project & sharing") + " · " + row.guest.ifBlank { tr("Privat", "Private") })
	}
	if (row.sharing && enabled) {
		PairField(row.name, { row.name = it.take(100) }, Modifier.fillMaxWidth(),
			singleLine = true, label = { Text(tr("Neuer Projektname", "New project name")) })
		PairField(row.guest, { name ->
			row.guest = name.take(32)
			if (row.guest.isBlank()) row.assigned.indices.forEach { if (row.assigned[it] == "guest") row.assigned[it] = "" }
		}, Modifier.fillMaxWidth(), singleLine = true, label = { Text(tr("Teilen mit", "Share with")) },
			placeholder = { Text(tr("Pairlist-Benutzername (optional)", "Pairlist username (optional)")) })
		Text(tr("Diese Person kann alle Aufgaben sehen und bearbeiten.", "This person can view and edit every task."))
		val options = listOf("" to tr("Nur in Notizen", "Notes only"), "me" to tr("Mir zuweisen", "Assign to me")) +
			if (row.guest.isBlank()) emptyList() else listOf("guest" to tr("Partner zuweisen", "Assign to partner"))
		row.people.forEachIndexed { index, person ->
			EditChoice(person.jsonPrimitive.content.substringBefore(" ("), row.assigned[index], options) { row.assigned[index] = it }
		}
	}
	if (row.tasks.isNotEmpty()) TextButton({ row.expanded = !row.expanded }, enabled = enabled) {
		Text(if (row.unresolved == 0) tr("Aufgaben ansehen", "View tasks")
			else plural(row.unresolved, tr("Termin prüfen", "date to review"), tr("Termine prüfen", "dates to review")))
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
	val onCloseNow by rememberUpdatedState(onClose)
	LaunchedEffect(model.finished) { if (model.finished) onCloseNow() }
	LaunchedEffect(model.error) { if (model.error.isNotEmpty()) { message(model.error); model.error = "" } }
	var confirm by rememberSaveable { mutableStateOf("") }
	val maximum = tr("Datei leer oder größer als 5 MiB", "Empty file or larger than 5 MiB")
	val badExport = tr("Ungültiger Todoist-Export. Bitte ZIP oder CSV prüfen.", "Invalid Todoist export. Check your ZIP or CSV.")
	val lost = tr("Verbindung unterbrochen. Bitte vor einem neuen Versuch die Projekte prüfen.",
		"Connection lost. Check your projects before retrying.")
	val expired = tr("Die Projekte wurden geändert oder die Zeit ist abgelaufen. Es wurde nichts entfernt.",
		"Projects changed or time expired. Nothing was removed.")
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
	val shared = selected.filter { it.guest.isNotBlank() }
	fun startImport() {
		confirm = ""
		val data = files ?: return
		perform {
			result = Repo.online("todoistImport", payload(data, JsonArray(selected.map { it.choice() }))).jsonObject
			files = null
			rows = null
			Repo.refresh()
		}
	}
	val complete = result
	val undo = tr("Rückgängig", "Undo")
	val import = tr("Importieren", "Import")
	BackHandler(enabled = busy) {}
	Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(Tokens.s16),
		verticalArrangement = Arrangement.spacedBy(Tokens.s8)) {
		BackTitle(if (complete != null) tr("Import abgeschlossen", "Import complete") else tr("Aus Todoist importieren", "Import from Todoist"), !busy) {
			if (rows != null) { rows = null; files = null } else onClose()
		}
		if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
		if (complete != null) {
			val imported = complete.getValue("imported").jsonArray
			Text("${imported.size} " + tr("Projekte", "projects") + " · " +
				imported.sumOf { it.jsonObject.getValue("count").jsonPrimitive.int } + " " + tr("Aufgaben", "tasks"))
			Text(if (cannotUndo) expired else tr("Du kannst den Import hier 15 Minuten lang rückgängig machen, solange niemand die Projekte ändert.",
				"You can undo this import here for 15 minutes if the projects remain unchanged."))
			OutlinedButton({ confirm = "undo" }, enabled = !busy && !cannotUndo, shape = RoundedCornerShape(Tokens.controlRadius)) { Text(undo) }
		} else if (rows == null) {
			Text(tr("Wähle ein Todoist-Backup (ZIP) oder exportiere einzelne Projekte über „Import und Export“ als CSV.",
				"Choose a Todoist backup (ZIP) or export individual projects as CSV using “Import & export”."))
			Text(tr("Bis 5 MiB. Pairlist liest die Dateien auf deinem Server. Erst nach der Vorschau werden Projekte angelegt.",
				"Up to 5 MiB. Pairlist reads files on your server. Projects are created only after preview."))
			PairButton({ picker.launch(arrayOf("*/*")) }, enabled = !busy) { Text(tr("Dateien auswählen", "Choose files")) }
		} else {
			LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Tokens.s8)) {
				item {
					Text(tr("Jedes gewählte Projekt wird neu und privat angelegt, sofern du es nicht ausdrücklich teilst.",
						"Each selected project is created separately and stays private unless you share it."))
					Text(tr("Uhrzeiten werden zu Erinnerungen. Offene Termine, Todoist-Erinnerungen und Aufgabenkommentare bleiben als Notizen erhalten. Für Wiederholungen bitte das vorgeschlagene nächste Datum prüfen. Anhänge werden nicht heruntergeladen.",
						"Times become reminders. Unresolved dates, Todoist reminders and task comments are kept in notes. Check the suggested next date of each recurrence. Attachments are not downloaded."),
						style = MaterialTheme.typography.bodySmall)
					val pick = projects.any { !it.duplicate && !it.selected }
					if (projects.count { !it.duplicate } > 1) TextButton({
						projects.filterNot { it.duplicate }.forEach { it.selected = pick }
					}, enabled = !busy) { Text(if (pick) tr("Alle auswählen", "Select all") else tr("Alle abwählen", "Deselect all")) }
				}
				for (row in projects) {
					item { Column { ImportProject(row, busy) } }
					if (row.expanded && row.selected) itemsIndexed(row.tasks) { index, element ->
						val task = element.jsonObject
						Column {
							Text((if (task.field("parent").isNotEmpty()) "↳ " else "") + task.field("title") + " " + task.field("due") +
								(if (task.field("due").isNotEmpty() && task.field("time").isNotEmpty()) " " + task.field("time") else ""))
							if (task.field("raw").isNotEmpty()) {
								val day = row.dates[index].orEmpty()
								FlowRow {
									var picking by remember { mutableStateOf(false) }
									if (picking) WhenPicker(tr("Datum", "Date"), dayOr(day, java.time.LocalDate.now()), null, AskTime.No, { picking = false }) { on, _, _ ->
										row.dates[index] = on.toString()
									}
									TextButton({ picking = true }, enabled = !busy) {
										Text(task.field("raw") + " · " + day.ifEmpty {
											if (task.field("repeat").isNotBlank()) tr("Nächste Wiederholung", "Next occurrence") else tr("Datum", "Date")
										})
									}
									if (day.isNotBlank()) TextButton({ row.dates.remove(index) }, enabled = !busy) { Text(tr("Entfernen", "Remove")) }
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
	if (confirm == "share") ConfirmEdit(tr("Diese Projekte teilen?", "Share these projects?") + "\n" +
		shared.joinToString("\n") { it.name + " → " + it.guest }, import, { confirm = "" }, ::startImport)
	if (confirm == "undo" && complete != null) ConfirmEdit(tr("Alle Projekte dieses Imports wieder entfernen?",
		"Remove all projects from this import?"), undo, { confirm = "" }) {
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
