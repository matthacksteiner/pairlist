package app.pairlist.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import app.pairlist.R
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import app.pairlist.shared.State
import app.pairlist.shared.Task
import java.time.*
import kotlinx.datetime.TimeZone
import app.pairlist.shared.encoded
import app.pairlist.shared.localAlarmMillis
import app.pairlist.shared.placeOf

internal fun pickDate(context: Context, current: String, onPick: (String) -> Unit) {
	val day = current.takeIf(String::isNotBlank)?.let(LocalDate::parse) ?: LocalDate.now()
	DatePickerDialog(context, { _, y, m, d -> onPick(LocalDate.of(y, m + 1, d).toString()) },
		day.year, day.monthValue - 1, day.dayOfMonth).show()
}

// Day, then time. Gives the moment and its day.
internal fun pickAlarm(context: Context, current: String, time: LocalTime, onPick: (Long, String) -> Unit) = pickDate(context, current) { day ->
	TimePickerDialog(context, { _, h, m -> onPick(localAlarmMillis(day + "T" + LocalTime.of(h, m), TimeZone.currentSystemDefault()), day) },
		time.hour, time.minute, android.text.format.DateFormat.is24HourFormat(context)).show()
}

@Composable
internal fun <T> EditChoice(label: String, selected: T, options: List<Pair<T, String>>, change: (T) -> Unit) {
	var expanded by remember { mutableStateOf(false) }
	Box {
		OutlinedButton({ expanded = true }) {
			Text(label + " · " + options.firstOrNull { it.first == selected }?.second.orEmpty().trim() + " ▾")
		}
		DropdownMenu(expanded, { expanded = false }) {
			for ((value, name) in options) DropdownMenuItem({ Text(name) }, {
				expanded = false
				change(value)
			})
		}
	}
}

internal fun validParents(state: State, task: Task, originalParent: Long): List<Task> {
	val excluded = mutableSetOf<Long>()
	if (task.id != 0L) excluded += task.id
	do {
		val size = excluded.size
		for (t in state.tasks) if (t.parent in excluded) excluded += t.id
	} while (size != excluded.size)
	return state.tasks.filter { it.p == task.p && it.id !in excluded && (it.done == 0 || it.id == originalParent) }
}

@Composable
// [quick] is the one-row version of the quick-add sheet: plain icons while unset, scrolling instead of wrapping.
// [where] and [send] complete that row, so the sheet needs no second one.
internal fun Chips(state: State, task: Task, originalParent: Long, quick: Boolean, edit: (Task) -> Unit,
	where: @Composable () -> Unit = {}, send: @Composable () -> Unit = {}) {
	var panel by remember { mutableStateOf("") }
	val context = LocalContext.current
	val today = LocalDate.now()
	val due = task.due.ifEmpty { today.toString() }
	// A rule with named days has no entry of its own until a task uses it.
	val repeatOptions = listOf(
		"" to tr("Keine", "None"), "hourly" to tr("Stündlich", "Hourly"), "daily" to tr("Täglich", "Daily"),
		"weekdays" to tr("Werktags", "Weekdays"), "weekly" to tr("Wöchentlich", "Weekly"),
		"monthly" to tr("Monatlich", "Monthly"), "yearly" to tr("Jährlich", "Yearly"),
		"last" to lastDayLabel(due),
	) + if (":" in task.repeat) listOf(task.repeat to repeatText(Task(0, repeat = task.repeat))) else emptyList()
	val project = state.projects.find { it.id == task.p && it.partner != null }
	val assignees = if (project == null) emptyList() else listOf(
		0L to tr("Beide", "Both"), project.owner to project.creator, requireNotNull(project.partner) to project.guest.orEmpty()
	)
	val alarm = if (task.alarm == 0L) null else Instant.ofEpochMilli(task.alarm).atZone(ZoneId.systemDefault())
	val time = alarm?.toLocalTime()?.withNano(0)?.withSecond(0) ?: LocalTime.of(9, 0)
	val date = alarm?.toLocalDate()?.toString() ?: due
	val place = placeOf(task)
	var placing by remember { mutableStateOf(false) }
	val reminder = tr("Erinnerung", "Reminder")
	val priority = tr("Priorität", "Priority")
	val repeat = tr("Wiederholung", "Repeat")
	val assign = tr("Zuweisen", "Assign")
	val calendar = tr("Datum", "Date")
	fun setDate(day: String) {
		edit(task.copy(due = day, repeat = if (day.isEmpty()) "" else task.repeat, until = if (day.isEmpty()) "" else task.until))
		panel = ""
	}
	@Composable fun chip(id: String, icon: Int, name: String, label: String, set: Boolean, tint: Color = Color.Unspecified) {
		val toggle = { panel = if (panel == id) "" else id }
		if (!quick) FilterChip(selected = panel == id || set, onClick = toggle, label = { Text(label, maxLines = 1, color = tint) })
		else QuickIcon(icon, if (set) label else "", if (set) "$name: $label" else name, panel == id, tint, toggle)
	}
	val chips: @Composable () -> Unit = {
		chip("due", R.drawable.ic_calendar, calendar, if (task.due.isEmpty()) calendar else shortDate(task.due, today), task.due.isNotEmpty(),
			if (task.due.isNotEmpty() && task.due < today.toString()) Tokens.danger else Color.Unspecified)
		chip("priority", R.drawable.ic_flag, priority, if (task.priority < 4) "P${task.priority}" else priority, task.priority < 4,
			when (task.priority) { 1 -> Tokens.danger; 2 -> Tokens.p2; 3 -> Tokens.p3; else -> Color.Unspecified })
		chip("alarm", R.drawable.ic_alarm_clock, reminder, listOfNotNull(if (alarm == null) null else if (date == task.due) "$time" else shortDate(date, today) + " $time",
			place?.name?.substringBefore(",")).joinToString(" · ").ifEmpty { reminder }, alarm != null || place != null)
		if (task.done == 0) chip("repeat", R.drawable.ic_repeat, repeat, if (task.repeat.isEmpty()) repeat else
			repeatText(task.copy(interval = task.interval.coerceAtLeast(1), due = due)), task.repeat.isNotEmpty())
		if (project != null) chip("assigned", R.drawable.ic_users, assign, assignees.find { it.first == task.assigned && it.first != 0L }?.second ?: assign,
			task.assigned != 0L)
		chip("more", R.drawable.ic_ellipsis, tr("Mehr", "More"), task.labels.ifBlank { tr("Mehr", "More") }, task.labels.isNotBlank() || task.parent != 0L)
	}
	if (!quick) FlowRow(horizontalArrangement = Arrangement.spacedBy(Tokens.s6)) { chips() }
	when (panel) {
		"due" -> FlowRow {
			TextButton({ setDate(today.toString()) }) { Text(tr("Heute", "Today")) }
			TextButton({ setDate(today.plusDays(1).toString()) }) { Text(tr("Morgen", "Tomorrow")) }
			TextButton({ setDate(today.plusDays(8L - today.dayOfWeek.value).toString()) }) { Text(tr("Nächste Woche", "Next week")) }
			TextButton({ pickDate(context, due, ::setDate) }) { Text(tr("Datum wählen", "Choose date")) }
			if (task.due.isNotBlank()) TextButton({ setDate("") }) { Text(tr("Kein Datum", "No date")) }
		}
		"priority" -> FlowRow {
			listOf(tr("Dringend", "Urgent"), tr("Hoch", "High"), tr("Mittel", "Medium"), tr("Normal", "Normal"))
				.forEachIndexed { index, label ->
					TextButton({ edit(task.copy(priority = index + 1)); panel = "" }) { Text("P${index + 1} · $label") }
				}
		}
		"alarm" -> FlowRow {
			OutlinedButton({
				pickAlarm(context, date, time) { stamp, day ->
					edit(task.copy(alarm = stamp, due = task.due.ifEmpty { day }))
					panel = ""
				}
			}) { Text(tr("Erinnern am", "Remind at")) }
			if (alarm != null) TextButton({ edit(task.copy(alarm = 0)); panel = "" }) { Text(tr("Entfernen", "Remove")) }
			TextButton({ placing = true }) { Text(place?.let { placeText(it) } ?: tr("An einem Ort", "At a place"), maxLines = 1, overflow = TextOverflow.Ellipsis) }
		}
		"repeat" -> {
			EditChoice(repeat, task.repeat, repeatOptions) {
				edit(task.copy(repeat = it, due = if (it.isEmpty()) task.due else due, interval = task.interval.coerceAtLeast(1),
					until = if (it.isEmpty()) "" else task.until))
			}
			if (task.repeat.isNotEmpty()) {
				OutlinedTextField(if (task.interval == 0) "" else task.interval.toString(), {
					if (it.length <= 3 && it.all(Char::isDigit)) edit(task.copy(interval = it.toIntOrNull() ?: 0))
				}, label = { Text(tr("Alle", "Every")) }, singleLine = true,
					keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
				EditChoice(tr("Berechnungsgrundlage", "Repeat from"), task.fromDone, listOf(
					0 to tr("Ab Fälligkeit", "From due date"), 1 to tr("Ab Erledigung", "From completion")
				)) { edit(task.copy(fromDone = it)) }
				OutlinedButton({ pickDate(context, task.until.ifEmpty { due }) { edit(task.copy(until = it)) } }) {
					Text(if (task.until.isEmpty()) tr("Enddatum", "End date") else tr("Bis", "Until") + " " + mediumDate(task.until))
				}
				if (task.until.isNotEmpty()) TextButton({ edit(task.copy(until = "")) }) { Text(tr("Ohne Ende", "No end")) }
			}
		}
		"assigned" -> if (project != null) EditChoice(assign, task.assigned, assignees) { edit(task.copy(assigned = it)) }
		"more" -> {
			OutlinedTextField(task.labels, { edit(task.copy(labels = it.take(500))) }, Modifier.fillMaxWidth(),
				label = { Text(tr("Etiketten", "Labels")) }, singleLine = true)
			val parents = remember(state.tasks, task.id, task.p) { validParents(state, task, originalParent) }
			EditChoice(tr("Übergeordnete Aufgabe", "Parent task"), task.parent,
				listOf(0L to tr("Keine", "None")) + parents.map { it.id to it.title }) { edit(task.copy(parent = it)) }
			Text(tr("Im Titel: #Projekt · /Abschnitt · @Etikett · p1–p4 · morgen 8 Uhr",
				"In the title: #project · /section · @label · p1–p4 · tomorrow 8am"), style = MaterialTheme.typography.bodySmall)
		}
	}
	if (placing) PlaceDialog(state, place, { placing = false }) {
		placing = false
		panel = ""
		edit(task.copy(place = it?.encoded().orEmpty()))
	}
	// Below the open panel, so the icons stay under the thumb.
	if (quick) Row(verticalAlignment = Alignment.CenterVertically) {
		Row(Modifier.weight(1f).offset(x = -Tokens.s10).horizontalScroll(rememberScrollState())) {
			where()
			chips()
		}
		send()
	}
}

// An icon without border. The label next to it shows what is set.
@Composable
internal fun QuickIcon(icon: Int, label: String, description: String, open: Boolean, tint: Color = Color.Unspecified, onClick: () -> Unit) =
	Row(Modifier.heightIn(min = Tokens.s44).clip(CircleShape).background(if (open) Tokens.surface else Color.Transparent)
		.clickable(role = Role.Button, onClick = onClick).clearAndSetSemantics { contentDescription = description }
		.padding(horizontal = Tokens.s10), verticalAlignment = Alignment.CenterVertically) {
		Icon(painterResource(icon), null, Modifier.size(Tokens.s22), tint = if (tint.isSpecified) tint else Tokens.muted)
		if (label.isNotEmpty()) Text(label, Modifier.padding(start = Tokens.s6).widthIn(max = Tokens.quickLabel), maxLines = 1, overflow = TextOverflow.Ellipsis,
			color = tint.takeIf { it.isSpecified } ?: Tokens.ink, style = MaterialTheme.typography.labelLarge)
	}
