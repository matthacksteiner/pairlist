package app.pairlist.ui

import androidx.compose.foundation.layout.*
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.Saver
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import app.pairlist.PairModel
import app.pairlist.shared.*
import app.pairlist.shared.State
import java.time.ZoneId
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.json.*
import kotlin.time.Clock

@Composable
internal fun ConfirmEdit(question: String, confirm: String, dismiss: () -> Unit, accept: () -> Unit) {
	AlertDialog(onDismissRequest = dismiss, text = { Text(question) }, confirmButton = {
		Button(accept) { Text(confirm) }
	}, dismissButton = { TextButton(dismiss) { Text(tr("Abbrechen", "Cancel")) } })
}

private val taskSaver = Saver<Task, String>({ it.toJson().toString() }, { json.decodeFromString<Task>(it) })

// Revert only fields previously populated from the title. Unrelated manual edits survive typing.
private fun Task.previewTitle(parsed: Parsed?, previous: Parsed?, defaults: Task): Task {
	fun field(value: String?, old: String?, fallback: String, current: String) =
		value?.takeIf { it.isNotBlank() } ?: if (old.isNullOrBlank()) current else fallback
	val hasRepeat = !parsed?.repeat.isNullOrEmpty()
	val hadRepeat = !previous?.repeat.isNullOrEmpty()
	return copy(
		p = parsed?.project ?: if (previous?.project != null) defaults.p else p,
		priority = parsed?.priority ?: if (previous?.priority != null) defaults.priority else priority,
		section = field(parsed?.section, previous?.section, defaults.section, section),
		labels = field(parsed?.labels, previous?.labels, defaults.labels, labels),
		due = field(parsed?.due, previous?.due, defaults.due, due),
		alarm = when {
			!parsed?.alarm.isNullOrEmpty() -> localAlarmMillis(parsed.alarm, TimeZone.currentSystemDefault())
			!previous?.alarm.isNullOrEmpty() -> defaults.alarm
			else -> alarm
		},
		repeat = if (done == 0) field(parsed?.repeat, previous?.repeat, defaults.repeat, repeat) else repeat,
		interval = when { hasRepeat -> parsed.interval; hadRepeat -> defaults.interval; else -> interval },
		fromDone = when { hasRepeat -> if (parsed.fromDone) 1 else 0; hadRepeat -> defaults.fromDone; else -> fromDone },
	)
}

private val marker = Regex("""(?:^|\s)([#/@])([^#/@]*)$""")

@Composable
fun Editor(model: PairModel, state: State, task: Task?, initial: Task, onClose: () -> Unit, onOpen: (Task) -> Unit, message: (String) -> Unit) =
	key(state.me.id, task?.id, initial.parent) {
		val context = LocalContext.current
		val original = rememberSaveable(saver = taskSaver) { task ?: initial }
		var defaults by rememberSaveable(stateSaver = taskSaver) { mutableStateOf(original) }
		var draft by rememberSaveable(stateSaver = taskSaver) { mutableStateOf(original) }
		var literal by rememberSaveable { mutableStateOf(task != null) }
		val busy = model.saving
		LaunchedEffect(model.saveDone) { if (model.saveDone) { model.saveDone = false; onClose() } }
		LaunchedEffect(model.saveError) { if (model.saveError.isNotEmpty()) { message(model.saveError); model.saveError = "" } }
		BackHandler(enabled = busy) {}
		var confirm by remember { mutableStateOf("") }
		val focus = remember { FocusRequester() }
		fun parse(raw: String) = parseTask(raw, state.projects, Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()),
			state.sections, defaults.p)
		var candidate by remember { mutableStateOf(parse(draft.title)) }
		val parsed = candidate.takeUnless { literal }
		fun update(next: Task) {
			val project = state.projects.find { it.id == next.p }
			val parent = state.tasks.find { it.id == next.parent && it.p == next.p }
			draft = next.copy(
				parent = parent?.id ?: 0,
				assigned = if (project?.partner != null && next.assigned in listOf(project.owner, project.partner)) next.assigned else 0,
				section = if (next.p == 0L) "" else parent?.section ?: next.section,
			)
		}
		fun preview(raw: String, exact: Boolean = literal) {
			candidate = parse(raw)
			literal = exact
			update(draft.copy(title = raw).previewTitle(candidate.takeUnless { exact }, parsed, defaults))
		}
		val name = (parsed?.title ?: draft.title).trim()
		val invalid = tr("Datum, Uhrzeit oder Intervall prüfen", "Check date, time or interval")
		val problem = when {
			!parsed?.section.isNullOrBlank() && draft.p == 0L -> tr("Projekt für diesen Abschnitt wählen", "Select a project for this section")
			parsed?.invalid == true || (draft.repeat.isNotEmpty() && draft.interval !in 1..365) -> invalid
			name.isEmpty() -> tr("Aufgabennamen eingeben", "Enter a task name")
			draft.repeat.isNotBlank() && draft.due.isEmpty() -> tr("Fälligkeitsdatum für die Wiederholung wählen", "Choose a due date for repetition")
			else -> null
		}
		val future = tr("Erinnerung in der Zukunft wählen", "Choose a future reminder")
		fun submit(delete: Boolean = false) {
			if (busy) return
			val moving = confirm == "move"
			confirm = ""
			if (!delete) {
				if (problem != null) return message(problem)
				if (task != null && original.p != draft.p && !moving) {
					confirm = "move"
					return
				}
				if (draft.alarm != 0L && draft.alarm != original.alarm && draft.alarm <= System.currentTimeMillis()) return message(future)
			}
			val payload = buildJsonObject {
				if (task != null) { put("id", original.id); put("v", original.v) }
				if (!delete) {
					put("title", name)
					put("notes", draft.notes)
					put("labels", draft.labels.split(Regex("""[\s,]+""")).filter(String::isNotBlank)
						.map { "@" + it.trimStart('@') }.distinct().joinToString(" "))
					put("p", draft.p)
					put("section", draft.section)
					put("parent", draft.parent)
					put("assigned", draft.assigned)
					put("priority", draft.priority)
					put("due", draft.due)
					put("alarm", draft.alarm)
					put("repeat", draft.repeat)
					put("interval", if (draft.repeat.isBlank()) 1 else draft.interval)
					put("fromDone", draft.fromDone)
					put("zone", if (original.repeat.isNotBlank() && original.alarm == draft.alarm) original.zone else ZoneId.systemDefault().id)
				}
			}
			model.save(if (delete) "delete" else "save", payload)
		}

		val save = tr("Speichern", "Save")
		val delete = tr("Löschen", "Delete")
		Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(horizontal = Tokens.s16)) {
			Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
				TextButton(onClose, enabled = !busy) { Text(tr("Abbrechen", "Cancel")) }
				Button({ submit() }, enabled = !busy) { Text(save) }
			}
			Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = Tokens.s12),
				verticalArrangement = Arrangement.spacedBy(Tokens.s8)) {
				Text(when {
					task != null -> tr("Aufgabe bearbeiten", "Edit task")
					original.parent != 0L -> tr("Unteraufgabe hinzufügen", "Add subtask")
					else -> tr("Neue Aufgabe", "New task")
				}, style = MaterialTheme.typography.headlineSmall)
				OutlinedTextField(draft.title, { preview(it.take(300)) }, Modifier.fillMaxWidth().focusRequester(focus),
					label = { Text(tr("Aufgabenname", "Task name")) }, singleLine = true,
					placeholder = { Text(tr("Morgen 8 Uhr Tee kochen", "Tomorrow 8am Make tea")) })
				OutlinedTextField(draft.notes, { draft = draft.copy(notes = it.take(4000)) }, Modifier.fillMaxWidth(),
					label = { Text(tr("Beschreibung", "Description")) })
				if (draft.title.isNotBlank() && (candidate.invalid || candidate.title != draft.title.trim().replace(Regex("""\s+"""), " "))) {
					if (parsed != null) {
						if (parsed.invalid) Text(invalid, color = Tokens.danger)
						else Text(tr("Titel", "Title") + " · " + parsed.title)
					}
					Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
						Checkbox(literal, { preview(draft.title, it) })
						Text(tr("Titel exakt übernehmen", "Use exact title"))
					}
				}
				if (!literal) marker.find(draft.title)?.let { match ->
					val (prefix, query) = match.destructured
					val options = when (prefix) {
						"#" -> state.projects.map { it.name }
						"/" -> state.sections.filter { it.p == draft.p }.map { it.name }
						else -> state.tasks.flatMap { it.labels.split(" ") }.map { it.removePrefix("@") }.distinct()
					}
					FlowRow {
						for (option in options.filter { it.isNotEmpty() && it.startsWith(query, true) && it != query }.take(5)) {
							TextButton({ preview((draft.title.dropLast(query.length) + option + " ").take(300)); focus.requestFocus() }) {
								Text(prefix + option)
							}
						}
					}
				}
				Chips(state, draft, original.parent, ::update)
				if (draft.alarm != 0L) EnableReminders()
				EditChoice(tr("Projekt", "Project"), draft.p, listOf(0L to tr("Eingang", "Inbox")) + state.projects.map { it.id to it.name }) {
					defaults = defaults.copy(p = it, section = "")
					update(draft.copy(p = it, section = ""))
					preview(draft.title)
				}
				if (draft.p != 0L) {
					OutlinedTextField(draft.section, { draft = draft.copy(section = it.take(80)) }, Modifier.fillMaxWidth(),
						label = { Text(tr("Abschnitt", "Section")) }, singleLine = true, readOnly = draft.parent != 0L)
					if (draft.parent == 0L) FlowRow {
						for (section in state.sections.filter { it.p == draft.p && it.name.startsWith(draft.section, true) }.take(5)) {
							TextButton({ draft = draft.copy(section = section.name) }) { Text(section.name) }
						}
					}
				}
				if (task != null) {
					FlowRow {
						TextButton({ onOpen(Task(0, p = original.p, parent = original.id, section = original.section)) }, enabled = !busy) {
							Text(tr("Unteraufgabe hinzufügen", "Add subtask"))
						}
						TextButton({ confirm = "delete" }, enabled = !busy) { Text(delete, color = Tokens.danger) }
					}
					if (original.id > 0) Discussion(original.id, state.me.id, message)
				}
			}
		}
		LaunchedEffect(Unit) { if (task == null) focus.requestFocus() }
		if (confirm == "delete") ConfirmEdit(tr("Aufgabe endgültig löschen?", "Delete task permanently?"), delete, { confirm = "" }) { submit(true) }
		if (confirm == "move") ConfirmEdit(tr("Aufgabe inklusive Kommentaren und Dateien verschieben und Sichtbarkeit ändern?",
			"Move the task, comments and files and change who can see them?"), save, { confirm = "" }) { submit() }
	}
