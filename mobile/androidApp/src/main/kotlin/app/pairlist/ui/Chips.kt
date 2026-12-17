package app.pairlist.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.pairlist.R
import app.pairlist.dueAt
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import app.pairlist.shared.State
import app.pairlist.shared.Task
import java.time.*
import java.time.temporal.ChronoUnit
import app.pairlist.shared.encoded
import app.pairlist.shared.placeOf

// The label stands above the pill, so a long label or value no longer wraps inside the button.
@Composable
internal fun <T> EditChoice(label: String, selected: T, options: List<Pair<T, String>>, change: (T) -> Unit) {
	var expanded by remember { mutableStateOf(false) }
	val value = options.firstOrNull { it.first == selected }?.second.orEmpty().trim()
	Column(verticalArrangement = Arrangement.spacedBy(Tokens.s4)) {
		// The button below reads both, so TalkBack does not announce the label twice.
		Text(label, Modifier.clearAndSetSemantics {}, color = Tokens.muted, style = MaterialTheme.typography.labelMedium)
		Box {
			// Less room behind the arrow than in front of the text, as it is lighter than a letter.
			OutlinedButton({ expanded = true }, Modifier.semantics { contentDescription = "$label, $value" },
				contentPadding = PaddingValues(start = Tokens.s24, top = Tokens.s8, end = Tokens.s14, bottom = Tokens.s8)) {
				// The text gives way first, so the arrow stays even when both fill the button.
				Text(value, Modifier.weight(1f, false), maxLines = 1, overflow = TextOverflow.Ellipsis)
				Icon(painterResource(R.drawable.ic_chevron_right), null, Modifier.padding(start = Tokens.s4).size(Tokens.s16).rotate(90f))
			}
			DropdownMenu(expanded, { expanded = false }) {
				for ((v, name) in options) DropdownMenuItem({ Text(name) }, {
					expanded = false
					change(v)
				})
			}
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

internal enum class DueTone { Late, Today, Tomorrow, Week }

// How close the due date is. Like in Todoist, a date a week or more away has no color.
internal fun dueTone(task: Task, now: ZonedDateTime): DueTone? {
	val day = runCatching { LocalDate.parse(task.due) }.getOrNull() ?: return null
	val days = ChronoUnit.DAYS.between(now.toLocalDate(), day)
	return when {
		days < 0 || (days == 0L && dueAt(task, now.zone)?.isBefore(now) == true) -> DueTone.Late
		days == 0L -> DueTone.Today
		days == 1L -> DueTone.Tomorrow
		days < 7 -> DueTone.Week
		else -> null
	}
}

// Unspecified where the date has no tone, so the caller picks its neutral color.
@Composable
internal fun DueTone?.color(): Color = when (this) {
	DueTone.Late -> Tokens.danger
	DueTone.Today -> Tokens.today
	DueTone.Tomorrow -> Tokens.tomorrow
	DueTone.Week -> Tokens.week
	null -> Color.Unspecified
}

@Composable
// [quick] is the one-row version of the quick-add sheet: plain icons while unset, scrolling instead of wrapping.
// [where] and [send] complete that row, so the sheet needs no second one.
internal fun Chips(state: State, task: Task, originalParent: Long, quick: Boolean, edit: (Task) -> Unit,
	where: @Composable () -> Unit = {}, send: @Composable () -> Unit = {}) {
	var panel by remember { mutableStateOf("") }
	// "due", "alarm" or "until" while the picker is open.
	var picking by remember { mutableStateOf("") }
	val zone = ZoneId.systemDefault()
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
	val time = alarm?.toLocalTime()?.withNano(0)?.withSecond(0)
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
		chip("due", if (task.due.isEmpty()) R.drawable.ic_calendar else R.drawable.ic_calendar_fill, calendar,
			if (task.due.isEmpty()) calendar else shortDate(task.due, today), task.due.isNotEmpty(),
			dueTone(task, ZonedDateTime.now(zone)).color())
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
			TextButton({ picking = "due" }) { Text(tr("Datum und Uhrzeit", "Date and time")) }
			if (task.due.isNotBlank()) TextButton({ setDate("") }) { Text(tr("Kein Datum", "No date")) }
		}
		"priority" -> FlowRow {
			listOf(tr("Dringend", "Urgent"), tr("Hoch", "High"), tr("Mittel", "Medium"), tr("Normal", "Normal"))
				.forEachIndexed { index, label ->
					TextButton({ edit(task.copy(priority = index + 1)); panel = "" }) { Text("P${index + 1} · $label") }
				}
		}
		"alarm" -> FlowRow {
			OutlinedButton({ picking = "alarm" }) { Text(tr("Erinnern am", "Remind at")) }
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
				OutlinedButton({ picking = "until" }) {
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
	when (picking) {
		"due" -> WhenPicker(calendar, dayOr(task.due, today), dueAt(task, zone)?.let { time }, AskTime.Optional, { picking = "" }) { day, at ->
			edit(task.dated(day, at, zone))
			panel = ""
		}
		"alarm" -> WhenPicker(reminder, dayOr(date, today).coerceAtLeast(today), time, AskTime.Required, { picking = "" }) { day, at ->
			edit(task.copy(alarm = task.dated(day, at, zone).alarm, due = task.due.ifEmpty { day.toString() }))
			panel = ""
		}
		"until" -> WhenPicker(tr("Enddatum", "End date"), dayOr(task.until.ifEmpty { due }, today), null, AskTime.No, { picking = "" }) { day, _ ->
			edit(task.copy(until = day.toString()))
		}
	}
	if (placing) PlaceDialog(state, place, { placing = false }) {
		placing = false
		panel = ""
		edit(task.copy(place = it?.encoded().orEmpty()))
	}
	// Below the open panel, so the icons stay under the thumb.
	if (quick) Row(verticalAlignment = Alignment.CenterVertically) {
		val scroll = rememberScrollState()
		// The sheet's own color, so the fade melts into it in light and dark.
		val ground = if (LocalDark.current) Tokens.surface else Tokens.bg
		Box(Modifier.weight(1f).offset(x = -Tokens.s10)) {
			Row(Modifier.horizontalScroll(scroll)) {
				where()
				chips()
			}
			// A fade where more icons wait, wide enough to reach the last icon that still fits. It is only painted, so touches reach the icons below it.
			Box(Modifier.matchParentSize().drawBehind {
				val w = Tokens.s40.toPx()
				val clear = ground.copy(alpha = 0f)
				if (scroll.canScrollBackward) drawRect(Brush.horizontalGradient(listOf(ground, clear), 0f, w), size = Size(w, size.height))
				if (scroll.canScrollForward) drawRect(Brush.horizontalGradient(listOf(clear, ground), size.width - w, size.width),
					Offset(size.width - w, 0f), Size(w, size.height))
			})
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
