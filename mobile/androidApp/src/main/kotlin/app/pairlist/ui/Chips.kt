package app.pairlist.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.pairlist.R
import app.pairlist.dueAt
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import app.pairlist.shared.State
import app.pairlist.shared.Task
import java.time.*
import java.time.temporal.ChronoUnit
import app.pairlist.shared.encoded
import app.pairlist.shared.people
import app.pairlist.shared.placeOf
import app.pairlist.shared.shared

// The label stands above the pill, so a long label or value no longer wraps inside the button.
@Composable
internal fun <T> EditChoice(label: String, selected: T, options: List<Pair<T, String>>, change: (T) -> Unit) {
	var expanded by remember { mutableStateOf(false) }
	val value = options.firstOrNull { it.first == selected }?.second.orEmpty().trim()
	Column(verticalArrangement = Arrangement.spacedBy(Tokens.s6)) {
		// The button below reads both, so TalkBack does not announce the label twice. Sized like the titles above fields.
		Text(label, Modifier.clearAndSetSemantics {}, color = Tokens.muted, style = MaterialTheme.typography.labelLarge)
		Box {
			// Less room behind the arrow than in front of the text, as it is lighter than a letter.
			OutlinedButton({ expanded = true }, Modifier.semantics { contentDescription = "$label, $value" }, shape = RoundedCornerShape(Tokens.controlRadius),
				contentPadding = PaddingValues(start = Tokens.s14, top = Tokens.s8, end = Tokens.s10, bottom = Tokens.s8)) {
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

// How close the due date is. A date a week or more away has no color.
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
// [where] and [send] complete that row, so the sheet needs no second one. There [label] types the sign of a label into the title, [labelling] is whether its choices show.
// [ranking] is whether the editor shows the priorities, [rank] changes that. [plain] keeps the icons once something is set, as [Values] shows it.
// [panel] is the open field, [picking] is "due" or "alarm" while the picker is open.
internal fun Chips(state: State, task: Task, originalParent: Long, quick: Boolean, ranking: Boolean, rank: (Boolean) -> Unit, edit: (Task) -> Unit,
	labelling: Boolean = false, label: () -> Unit = {}, plain: Boolean = false, panel: MutableState<String> = remember { mutableStateOf("") },
	picking: MutableState<String> = remember { mutableStateOf("") }, where: @Composable () -> Unit = {}, send: @Composable () -> Unit = {}) {
	var panel by panel
	var picking by picking
	val zone = ZoneId.systemDefault()
	val today = LocalDate.now()
	val due = task.due.ifEmpty { today.toString() }
	val project = state.projects.find { it.id == task.p && it.shared }
	val assignees = if (project == null) emptyList() else {
		val people = project.people()
		listOf(0L to if (people.size > 2) stringResource(R.string.ui_everyone_short) else stringResource(R.string.both)) + people.map { it.id to it.name }
	}
	val alarm = if (task.alarm == 0L) null else Instant.ofEpochMilli(task.alarm).atZone(ZoneId.systemDefault())
	val time = alarm?.toLocalTime()?.withNano(0)?.withSecond(0)
	val date = alarm?.toLocalDate()?.toString() ?: due
	val place = placeOf(task)
	var placing by remember { mutableStateOf(false) }
	val reminder = stringResource(R.string.reminder)
	val priority = stringResource(R.string.priority)
	val assign = stringResource(R.string.assign)
	val calendar = stringResource(R.string.date)
	val repeats = if (task.repeat.isEmpty() || task.done != 0) "" else repeatText(task.copy(interval = task.interval.coerceAtLeast(1), due = due))
	@Composable fun chip(id: String, icon: Int, name: String, label: String, set: Boolean, tint: Color = Color.Unspecified, again: String = "",
		toggle: () -> Unit = { rank(false); panel = if (panel == id) "" else id }) {
		val open = panel == id || (id == "priority" && ranking)
		val whole = if (again.isEmpty()) label else "$label · $again"
		if (!quick) FilterChip(selected = open || set, onClick = toggle, label = { Text(whole, maxLines = 1, overflow = TextOverflow.Ellipsis, color = tint) })
		// Once set it reads as it is typed, and the icon has done its job.
		else (set && !plain).let { QuickIcon(if (it) null else icon, if (it) label else "", if (set) "$name: $whole" else name, open, if (it) tint else Color.Unspecified, it && again.isNotEmpty(), toggle) }
	}
	val chips: @Composable () -> Unit = {
		chip("due", R.drawable.ic_calendar, calendar,
			if (task.due.isEmpty()) calendar else shortDate(task.due, today), task.due.isNotEmpty(),
			dueTone(task, ZonedDateTime.now(zone)).color(), repeats) { rank(false); panel = ""; picking = "due" }
		chip("priority", R.drawable.ic_priority_high, priority, if (task.priority < 4) "p${task.priority}" else priority, task.priority < 4,
			when (task.priority) { 1 -> Tokens.danger; 2 -> Tokens.p2Text; 3 -> Tokens.p3; else -> Color.Unspecified }) { panel = ""; rank(!ranking) }
		chip("alarm", R.drawable.ic_alarm_clock, reminder, listOfNotNull(if (alarm == null) null else if (date == task.due) "$time" else shortDate(date, today) + " $time",
			place?.name?.substringBefore(",")).joinToString(" · ").let { if (it.isEmpty()) reminder else "!$it" }, alarm != null || place != null)
		if (project != null) chip("assigned", R.drawable.ic_users, assign, assignees.find { it.first == task.assigned && it.first != 0L }?.let { "+" + it.second } ?: assign,
			task.assigned != 0L)
		val labels = stringResource(R.string.labels)
		if (quick) QuickIcon(if (plain || task.labels.isBlank()) R.drawable.ic_tag else null, if (plain) "" else task.labels.trim(), if (task.labels.isBlank()) labels else "$labels: ${task.labels.trim()}", labelling) { panel = ""; label() }
		else chip("more", R.drawable.ic_ellipsis, stringResource(R.string.more), task.labels.ifBlank { stringResource(R.string.more) }, task.labels.isNotBlank() || task.parent != 0L)
	}
	if (!quick) FlowRow(horizontalArrangement = Arrangement.spacedBy(Tokens.s6)) { chips() }
	when (panel) {
		"alarm" -> FlowRow {
			// As large as the rest of the quick-add sheet.
			val style = if (quick) MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium) else MaterialTheme.typography.labelLarge
			OutlinedButton({ picking = "alarm" }, shape = RoundedCornerShape(Tokens.controlRadius)) { Text(stringResource(R.string.remind_at), style = style) }
			if (alarm != null) TextButton({ edit(task.copy(alarm = 0)); panel = "" }) { Text(stringResource(R.string.remove), style = style) }
			TextButton({ placing = true }) { Text(place?.let { placeText(it) } ?: stringResource(R.string.ui_at_a_place), maxLines = 1, overflow = TextOverflow.Ellipsis, style = style) }
		}
		"assigned" -> if (project != null) EditChoice(assign, task.assigned, assignees) { edit(task.copy(assigned = it)) }
		"more" -> {
			PairField(task.labels, { edit(task.copy(labels = it.take(500))) }, Modifier.fillMaxWidth(),
				label = { Text(stringResource(R.string.labels)) }, singleLine = true)
			val parents = remember(state.tasks, task.id, task.p) { validParents(state, task, originalParent) }
			EditChoice(stringResource(R.string.parent_task), task.parent,
				listOf(0L to stringResource(R.string.none)) + parents.map { it.id to it.title }) { edit(task.copy(parent = it)) }
			Text(stringResource(R.string.ui_in_the_title_project_section_label_p1_p4_tomorrow_), style = MaterialTheme.typography.bodySmall)
		}
	}
	when (picking) {
		"due" -> DuePicker(task, { picking = "" }) { edit(task.it()) }
		"alarm" -> WhenPicker(reminder, dayOr(date, today).coerceAtLeast(today), time, AskTime.Required, { picking = "" }) { day, at, _ ->
			edit(task.copy(alarm = task.dated(day, at, zone).alarm, due = task.due.ifEmpty { day.toString() }))
			panel = ""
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
		Box(Modifier.weight(1f).offset(x = -Tokens.s12)) {
			Row(Modifier.horizontalScroll(scroll)) {
				where()
				chips()
			}
			// A fade where more icons wait, wide enough to reach the last icon that still fits. It is only painted, so touches reach the icons below it.
			Box(Modifier.matchParentSize().drawBehind {
				val w = Tokens.s48.toPx()
				val clear = ground.copy(alpha = 0f)
				if (scroll.canScrollBackward) drawRect(Brush.horizontalGradient(listOf(ground, clear), 0f, w), size = Size(w, size.height))
				if (scroll.canScrollForward) drawRect(Brush.horizontalGradient(listOf(clear, ground), size.width - w, size.width),
					Offset(size.width - w, 0f), Size(w, size.height))
			})
		}
		send()
	}
}

// An icon without border. The label takes its place once something is set, and a second icon shows that it repeats.
@Composable
internal fun QuickIcon(icon: Int?, label: String, description: String, open: Boolean, tint: Color = Color.Unspecified, again: Boolean = false, onClick: () -> Unit) =
	Row(Modifier.heightIn(min = Tokens.s48).clip(RoundedCornerShape(Tokens.controlRadius)).background(if (open) Tokens.surface else Color.Transparent)
		.clickable(role = Role.Button, onClick = onClick).clearAndSetSemantics { contentDescription = description }
		.padding(horizontal = Tokens.s12), verticalAlignment = Alignment.CenterVertically) {
		// The icon turns into the text of its field and back. Only that is animated, not every letter.
		AnimatedContent(Triple(icon, label, tint), contentKey = { it.first }, contentAlignment = Alignment.Center, label = "field", transitionSpec = {
			(fadeIn(tween(Tokens.shift)) + scaleIn(tween(Tokens.shift, easing = Tokens.ease), .7f)) togetherWith fadeOut(tween(Tokens.fast)) using
				SizeTransform(clip = false) { _, _ -> tween(Tokens.shift, easing = Tokens.ease) }
		}) { (icon, label, tint) ->
			Row(Modifier.heightIn(min = Tokens.s24), verticalAlignment = Alignment.CenterVertically) {
				if (icon != null) Icon(painterResource(icon), null, Modifier.size(Tokens.s24), tint = if (tint.isSpecified) tint else Tokens.muted)
				if (label.isNotEmpty()) Text(label, Modifier.padding(start = if (icon == null) Tokens.gapNone else Tokens.s6).widthIn(max = Tokens.quickLabel), maxLines = 1, overflow = TextOverflow.Ellipsis,
					color = tint.takeIf { it.isSpecified } ?: Tokens.ink, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium))
			}
		}
		if (again) Icon(painterResource(R.drawable.ic_repeat), null, Modifier.padding(start = Tokens.s6).size(Tokens.s16), tint = Tokens.muted)
	}

// What is set so far, below the title of the large quick-add sheet. A tap opens the field again, [open] gets its name.
@Composable
internal fun Values(state: State, task: Task, ground: Color, open: (String) -> Unit) {
	val today = LocalDate.now()
	val zone = ZoneId.systemDefault()
	FlowRow(Modifier.offset(x = -Tokens.s4)) {
		if (task.due.isNotEmpty()) Field(shortDate(task.due, today) + if (task.repeat.isEmpty()) "" else " · " + repeatText(task.copy(interval = task.interval.coerceAtLeast(1))),
			stringResource(R.string.date), true, ground, dueTone(task, ZonedDateTime.now(zone)).color().takeIf { it.isSpecified } ?: Tokens.ink) { open("due") }
		if (task.priority < 4) Field("p${task.priority}", stringResource(R.string.priority), true, ground, priorityText(task.priority)) { open("priority") }
		if (task.alarm != 0L) {
			val at = Instant.ofEpochMilli(task.alarm).atZone(zone)
			val day = at.toLocalDate().toString()
			Field("!" + (if (day == task.due) "" else shortDate(day, today) + " ") + at.toLocalTime().withNano(0).withSecond(0), stringResource(R.string.reminder), true, ground) { open("alarm") }
		}
		placeOf(task)?.let { Field("!" + placeText(it), stringResource(R.string.reminder), true, ground) { open("alarm") } }
		if (task.labels.isNotBlank()) Field(task.labels.trim(), stringResource(R.string.labels), true, ground, label = true) { open("labels") }
		state.projects.find { it.id == task.p && it.shared }?.people()?.find { it.id == task.assigned }?.let {
			Field("+" + it.name, stringResource(R.string.assign), true, ground) { open("assigned") }
		}
	}
}

// A field of an open task, written the way it is typed: "p2", "@phone". Once [set] it is marked like the words recognized in the title.
// The mark is as high as the text, the touch area around it is larger.
@Composable
internal fun Field(text: String, name: String, set: Boolean, ground: Color, tone: Color = Tokens.ink, label: Boolean = false, click: () -> Unit) {
	val strong = LocalDark.current || Tokens.onAccent == Color.White
	val mark = when {
		!set -> Color.Transparent
		label -> if (strong) Tokens.accent.copy(alpha = .28f) else Tokens.accent
		else -> tone.copy(alpha = .14f)
	}
	val color = when {
		!set -> Tokens.muted
		// The accent is always bright enough for its own text color, but not for the ink of a dark page.
		label -> if (strong) Tokens.ink else Tokens.onAccent
		else -> lerp(tone, Tokens.ink, .2f)
	}
	Box(Modifier.heightIn(min = Tokens.s44).clickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClick = click)
		.clearAndSetSemantics { contentDescription = if (set) "$name: $text" else name }.padding(horizontal = Tokens.s4), Alignment.CenterStart) {
		Text(text, Modifier.background(mark.compositeOver(ground), RoundedCornerShape(Tokens.s4)).padding(horizontal = Tokens.s4), color = color,
			fontWeight = if (set) FontWeight.Medium else null, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
	}
}
