package app.pairlist.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.pairlist.*
import app.pairlist.R
import app.pairlist.shared.*
import app.pairlist.shared.State
import java.time.*
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*

// The sheet leaves the top of the list visible until its content needs more room.
private const val sheetShare = .62f

// One line of a page: icon, name, optionally a value at the end. [chosen] marks the current one of several choices.
@Composable
internal fun Entry(icon: Int, name: String, modifier: Modifier = Modifier, tint: Color = Tokens.ink, color: Color = Tokens.ink, value: String = "",
	chosen: Boolean? = null, click: () -> Unit) {
	Row(modifier.fillMaxWidth().clickable(role = Role.Button, onClick = click).heightIn(min = Tokens.s52).padding(horizontal = Tokens.s16)
		.semantics { if (chosen != null) selected = chosen }, verticalAlignment = Alignment.CenterVertically) {
		Icon(painterResource(icon), null, Modifier.size(Tokens.s20), tint = tint)
		Text(name, Modifier.weight(1f).padding(start = Tokens.s16, top = Tokens.s8, bottom = Tokens.s8), color = color)
		// The check mark stands in front of the value, so the values end at the same edge.
		if (chosen == true) Icon(painterResource(R.drawable.ic_check), null, Modifier.padding(horizontal = Tokens.s8).size(Tokens.s20))
		if (value.isNotEmpty()) Text(value, color = Tokens.muted, style = MaterialTheme.typography.bodyMedium)
	}
}

// The four days to choose from, and with [clear] no date. [due] is marked among them.
@Composable
internal fun DayChoices(due: String, clear: Boolean, set: (String) -> Unit) {
	val locale = LocalConfiguration.current.locales[0]
	val today = LocalDate.now()
	// The icons have the colors of the menu in the browser.
	@Composable fun day(icon: Int, tint: Color, name: String, on: LocalDate) =
		Entry(icon, name, tint = tint, value = on.format(datePattern(locale, "EEEdMMM")), chosen = due == on.toString()) { set(on.toString()) }
	day(R.drawable.ic_calendar, Tokens.today, stringResource(R.string.today), today)
	day(R.drawable.ic_sun, Tokens.p2, stringResource(R.string.tomorrow), today.plusDays(1))
	day(R.drawable.ic_sofa, Tokens.p3, if (today.dayOfWeek >= DayOfWeek.SATURDAY) stringResource(R.string.ui_next_weekend) else stringResource(R.string.ui_this_weekend),
		today.with(TemporalAdjusters.next(DayOfWeek.SATURDAY)))
	day(R.drawable.ic_calendar_days, Tokens.week, stringResource(R.string.next_week), today.with(TemporalAdjusters.next(DayOfWeek.MONDAY)))
	if (clear) Entry(R.drawable.ic_ban, stringResource(R.string.no_date)) { set("") }
}

// The days of one task. The last entry opens the picker for any day, which can have a time and repeat.
@Composable
internal fun DateChoices(task: Task, set: (String) -> Unit, change: (Task.() -> Task) -> Unit) {
	var picking by remember { mutableStateOf(false) }
	DayChoices(task.due, task.due.isNotEmpty(), set)
	HorizontalDivider(Modifier.padding(vertical = Tokens.s8), color = if (LocalDark.current) Tokens.field else Tokens.line)
	Entry(R.drawable.ic_alarm_clock, if (task.done == 0) stringResource(R.string.ui_date_time_repeat) else stringResource(R.string.ui_date_and_time)) { picking = true }
	if (picking) DuePicker(task, { picking = false }, change)
}

// The Inbox, the projects and their sections to move to. The place of [here] is marked.
@Composable
internal fun PlaceChoices(state: State, here: Task?, move: (Project?, String) -> Unit) {
	val inbox = stringResource(R.string.inbox)
	for ((p, depth) in listOf(null to 0) + projectTree(state.projects).map { it.project to it.depth }) {
		val indent = Tokens.s20 * depth
		val at = here?.let { (p?.id ?: 0) == it.p }
		Entry(if (p == null) R.drawable.ic_inbox else if (!p.shared) R.drawable.ic_hash else R.drawable.ic_users, p?.name ?: inbox,
			Modifier.padding(start = indent), chosen = at?.let { it && here.section.isEmpty() }) { move(p, "") }
		if (p != null) for (section in state.sections.filter { it.p == p.id })
			Entry(R.drawable.ic_gallery_vertical, section.name, Modifier.padding(start = Tokens.s24 + indent), Tokens.muted,
				chosen = at?.let { it && here.section == section.name }) { move(p, section.name) }
	}
}

// The name as typed into the sheet. It wraps on screen but stays one line: a single line break typed at the cursor ends
// the editing (the second value), a pasted one becomes a space.
internal fun typedName(before: TextFieldValue, next: TextFieldValue): kotlin.Pair<TextFieldValue, Boolean> {
	if ('\n' !in next.text) return next.copy(text = next.text.take(300)) to false
	val at = next.selection.end - 1
	if (next.text.length == before.text.length + 1 && at >= 0 && next.text[at] == '\n' && next.text.removeRange(at, at + 1) == before.text)
		return before to true
	val text = next.text.replace(Regex(" *\n+ *"), " ")
	val shift = next.text.length - text.length
	return TextFieldValue(text.take(300), TextRange((next.selection.end - shift).coerceIn(0, minOf(text.length, 300)))) to false
}

// An existing task as a sheet from below. Every change is written at once: title and description when their field is left
// or the sheet closes, the rest when it is picked.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskSheet(model: PairModel, state: State, id: Long, open: (Task) -> Unit, onClose: () -> Unit, edit: (Task) -> Unit, addSubtask: (Task) -> Unit,
	go: (View) -> Unit, message: (String) -> Unit) {
	val found = state.tasks.find { it.id == id }
	// A deleted task stays on the sheet while that slides out.
	var kept by remember { mutableStateOf(found) }
	SideEffect { if (found != null) kept = found }
	val task = found ?: kept
	if (task == null) {
		LaunchedEffect(Unit) { onClose() }
		return
	}
	val context = LocalContext.current
	val settings by Repo.settings.collectAsStateWithLifecycle()
	val locale = LocalConfiguration.current.locales[0]
	val scope = rememberCoroutineScope()
	// The sheet is its own window with its own focus, known once its content is composed.
	var focus by remember { mutableStateOf<FocusManager?>(null) }
	val haptics = LocalHapticFeedback.current
	val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
	// "" is the task itself. The others slide over it.
	var page by rememberSaveable { mutableStateOf("") }
	var confirm by remember { mutableStateOf("") }
	var closing by remember { mutableStateOf(false) }
	// The sheet is its own window, so its messages show on it, and behind it once it has closed.
	val host = remember { SnackbarHostState() }
	val notify: (String) -> Unit = { text ->
		if (closing || !scope.isActive) message(text)
		else {
			host.currentSnackbarData?.dismiss()
			scope.launch { host.showSnackbar(text) }
		}
	}
	AddedMessage(model, state, host, open)
	// Completing this task closes the sheet, then the screen behind says it.
	if (!closing) CompletedMessage(model, host, notify)
	fun show(next: String) {
		focus?.clearFocus()
		page = next
	}
	fun back() { page = if (page == "move") "menu" else "" }
	// Once per sheet, so a second tap while it slides out cannot repeat the action.
	fun leave(action: () -> Unit) {
		if (closing) return
		closing = true
		scope.launch { sheet.hide() }.invokeOnCompletion { onClose() }
		action()
	}
	LaunchedEffect(found == null) { if (found == null) leave {} }
	fun change(next: Task.() -> Task) {
		page = ""
		model.change(notify) { changeTask(id, next) }
	}
	fun copy(text: String, done: String) = leave {
		context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(task.title, text))
		// Newer systems confirm it themselves.
		if (Build.VERSION.SDK_INT < 33) message(done)
	}

	val today = LocalDate.now()
	val project = state.projects.find { it.id == task.p }
	val inbox = stringResource(R.string.inbox)
	val priorities = listOf(R.string.urgent, R.string.high, R.string.medium, R.string.normal).mapIndexed { i, name -> "p${i + 1} · " + stringResource(name) }
	val people = project?.takeIf { it.shared }?.people().orEmpty().map { it.id to it.name }
	val alarm = if (task.alarm == 0L) null else Instant.ofEpochMilli(task.alarm).atZone(ZoneId.systemDefault())
	val place = placeOf(task)
	val time: (ZonedDateTime) -> String = { it.format(java.time.format.DateTimeFormatter.ofLocalizedTime(java.time.format.FormatStyle.SHORT).withLocale(locale)) }
	val dark = LocalDark.current
	val ground = if (dark) Tokens.surface else Tokens.bg
	val card = if (dark) Tokens.ink.copy(alpha = .05f).compositeOver(Tokens.surface) else Tokens.surface

	// Title and description are typed right here. [seen] is what a field last took over from the task, [sent] what it last
	// showed of it or wrote, so only a field the user changed is written. While a field has focus, a change from elsewhere waits.
	var name by remember { mutableStateOf(TextFieldValue(task.title, TextRange(task.title.length))) }
	var about by remember { mutableStateOf(task.notes) }
	var seenTitle by remember { mutableStateOf(task.title) }
	var seenNotes by remember { mutableStateOf(task.notes) }
	var sentTitle by remember { mutableStateOf(task.title) }
	var sentNotes by remember { mutableStateOf(task.notes) }
	var naming by remember { mutableStateOf(false) }
	var describing by remember { mutableStateOf(false) }
	// The description chip asks for the field, which only exists once it is composed.
	var asked by remember { mutableStateOf(false) }
	val notesFocus = remember { FocusRequester() }
	LaunchedEffect(task.title, naming) {
		if (naming || task.title == seenTitle) return@LaunchedEffect
		name = TextFieldValue(task.title, TextRange(task.title.length))
		seenTitle = task.title
		sentTitle = task.title
	}
	LaunchedEffect(task.notes, describing) {
		if (describing || task.notes == seenNotes) return@LaunchedEffect
		about = task.notes
		seenNotes = task.notes
		sentNotes = task.notes
	}
	LaunchedEffect(asked) { if (asked) notesFocus.requestFocus() }
	val enterName = stringResource(R.string.enter_a_task_name)
	// The last write of these fields, which the full editor waits for.
	val writing = remember { arrayOfNulls<kotlinx.coroutines.Job>(1) }
	// Writes the fields the user changed. An emptied title goes back to the last one.
	fun commit() {
		if (found == null) return
		val title = name.text.trim()
		if (title.isEmpty()) {
			name = TextFieldValue(sentTitle, TextRange(sentTitle.length))
			notify(enterName)
		}
		val retitled = title.takeIf { it.isNotEmpty() && it != sentTitle }
		val notes = about.takeIf { it != sentNotes }
		if (retitled == null && notes == null) return
		val before = sentTitle to sentNotes
		if (retitled != null) sentTitle = retitled
		if (notes != null) sentNotes = notes
		writing[0] = model.change(notify) {
			try { changeTask(id) { copy(title = retitled ?: this.title, notes = notes ?: this.notes) } }
			catch (e: Exception) {
				// Not written, so leaving the field or closing the sheet tries again.
				if (e !is kotlinx.coroutines.CancellationException) {
					if (retitled != null && sentTitle == retitled) sentTitle = before.first
					if (notes != null && sentNotes == notes) sentNotes = before.second
				}
				throw e
			}
		}
	}
	// Closing the sheet with a field still focused keeps what was typed.
	val latest by rememberUpdatedState(::commit)
	DisposableEffect(Unit) { onDispose { latest() } }
	// The full editor reads the task when it opens, so a change typed here is written first.
	fun editSaved() {
		commit()
		val pending = writing[0]?.takeIf { it.isActive }
		if (pending == null) leave { edit(task) } else scope.launch { pending.join(); leave { edit(task) } }
	}

	@Composable fun check() {
		val checked = task.done != 0
		IconButton({
			haptics.performHapticFeedback(if (checked) HapticFeedbackType.ToggleOff else HapticFeedbackType.Confirm)
			if (checked) model.toggle(task, context, notify) else leave { model.toggle(task, context, message) }
		}, enabled = task.id !in model.toggling) {
			Box(Modifier.size(Tokens.s26).background(if (checked) Tokens.accent else Color.Transparent, CircleShape)
				.border(if (checked) Tokens.ring else priorityRing(task.priority), if (checked) Tokens.accent else priorityColor(task.priority), CircleShape), contentAlignment = Alignment.Center) {
				Icon(painterResource(R.drawable.ic_check), stringResource(if (checked) R.string.reopen else R.string.complete),
					Modifier.size(Tokens.s18), tint = if (checked) Tokens.onAccent else Color.Transparent)
			}
		}
	}
	@Composable fun details() {
		Row(Modifier.fillMaxWidth().padding(start = Tokens.s8, end = Tokens.s8, bottom = Tokens.s4), verticalAlignment = Alignment.CenterVertically) {
			Box(Modifier.weight(1f)) {
				Row(Modifier.clip(RoundedCornerShape(Tokens.controlRadius)).clickable(role = Role.Button) {
					leave { go(if (project == null) View.Inbox else View.ProjectView(project.id)) }
				}.heightIn(min = Tokens.s48).padding(horizontal = Tokens.s12), verticalAlignment = Alignment.CenterVertically) {
					Icon(painterResource(if (project == null) R.drawable.ic_inbox else R.drawable.ic_hash), null, Modifier.size(Tokens.s20), tint = Tokens.partner)
					Text(listOf(project?.name ?: inbox, task.section).filter(String::isNotBlank).joinToString(" / "),
						Modifier.weight(1f, false).padding(horizontal = Tokens.s10), maxLines = 1, overflow = TextOverflow.Ellipsis)
					Icon(painterResource(R.drawable.ic_chevron_right), null, Modifier.size(Tokens.s18), tint = Tokens.muted)
				}
			}
			Glyph(R.drawable.ic_ellipsis, stringResource(R.string.more)) { show("menu") }
		}
		Column(Modifier.padding(horizontal = Tokens.s8).clip(RoundedCornerShape(Tokens.surfaceRadius)), Arrangement.spacedBy(Tokens.s2)) {
			val part = Modifier.clip(RoundedCornerShape(Tokens.s4)).background(card)
			Row(part.fillMaxWidth().padding(start = Tokens.s8)) {
				Box(Modifier.padding(top = Tokens.s4)) { check() }
				Column(Modifier.weight(1f).padding(start = Tokens.s8, end = Tokens.s16, top = Tokens.s14, bottom = Tokens.s14)) {
					state.tasks.find { it.id == task.parent }?.let { parent ->
						Row(Modifier.padding(bottom = Tokens.s4).clip(RoundedCornerShape(Tokens.s8)).clickable(role = Role.Button) { open(parent) }
							.heightIn(min = Tokens.s32).padding(end = Tokens.s8), Arrangement.spacedBy(Tokens.s4), Alignment.CenterVertically) {
							Icon(painterResource(R.drawable.ic_arrow_up), stringResource(R.string.parent_task), Modifier.size(Tokens.s16), tint = Tokens.muted)
							Text(parent.title, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Tokens.muted, style = MaterialTheme.typography.bodyMedium)
						}
					}
					val big = MaterialTheme.typography.titleLarge
					BasicTextField(name, { next ->
						val (typed, finished) = typedName(name, next)
						name = typed
						if (finished) focus?.clearFocus()
					}, Modifier.fillMaxWidth().onFocusChanged {
						if (naming && !it.isFocused) commit()
						naming = it.isFocused
					}, textStyle = big.copy(color = Tokens.ink, textDecoration = if (task.done != 0) TextDecoration.LineThrough else null),
						keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
						keyboardActions = KeyboardActions(onDone = { focus?.clearFocus() }), cursorBrush = SolidColor(Tokens.ink))
					cardOf(task)?.let { LinkCard(it, Modifier.padding(top = Tokens.s8)) }
					if (about.isNotEmpty() || describing || asked) {
						val small = MaterialTheme.typography.bodyMedium
						BasicTextField(about, { about = it.take(4000) }, Modifier.padding(top = Tokens.s6).fillMaxWidth().focusRequester(notesFocus).onFocusChanged {
							if (it.isFocused) asked = false
							if (describing && !it.isFocused) commit()
							describing = it.isFocused
						}, textStyle = small.copy(color = Tokens.muted), cursorBrush = SolidColor(Tokens.ink)) { field ->
							Box {
								if (about.isEmpty()) Text(stringResource(R.string.description), color = Tokens.muted, style = small)
								field()
							}
						}
					}
				}
			}
			// The fields in one line of text. Each keeps its place, set or not.
			FlowRow(part.fillMaxWidth().padding(horizontal = Tokens.s12, vertical = Tokens.s4)) {
				val tone = (if (task.done == 0) dueTone(task, ZonedDateTime.now()) else null).color()
				Field(if (task.due.isEmpty()) stringResource(R.string.date) else listOf(shortDate(task.due, today), if (task.repeat.isEmpty()) "" else repeatText(task))
					.filter(String::isNotEmpty).joinToString(" · "), stringResource(R.string.date), task.due.isNotEmpty(), card, tone.takeIf { it.isSpecified } ?: Tokens.ink) { show("date") }
				Field(if (task.priority < 4) "p${task.priority}" else stringResource(R.string.priority), stringResource(R.string.priority), task.priority < 4, card,
					priorityText(task.priority)) { show("priority") }
				Field(task.labels.ifBlank { "@ " + stringResource(R.string.labels) }, stringResource(R.string.labels), task.labels.isNotBlank(), card, label = true) { editSaved() }
				if (alarm != null) Field("!" + (if (alarm.toLocalDate().toString() == task.due) "" else shortDate(alarm.toLocalDate().toString(), today) + " ") + time(alarm),
					stringResource(R.string.reminder), true, card) { show("alarm") }
				place?.let { Field("!" + placeText(it), stringResource(R.string.reminder), true, card) { show("alarm") } }
				if (alarm == null && place == null && task.done == 0) Field("! " + stringResource(R.string.reminder), stringResource(R.string.reminder), false, card) { show("alarm") }
				if (people.isNotEmpty()) people.find { it.first == task.assigned }.let { who ->
					Field(if (who == null) "+ " + stringResource(R.string.assign) else "+" + who.second, stringResource(R.string.assign), who != null, card) { show("assign") }
				}
				if (about.isEmpty() && !describing && !asked) Field(stringResource(R.string.description), stringResource(R.string.description), false, card) { asked = true }
			}
		}
		val subtasks = remember(state.tasks, task.id) { sorted(state.tasks.filter { it.parent == task.id }, true) }
		if (subtasks.isNotEmpty()) {
			Row(Modifier.padding(start = Tokens.s20, end = Tokens.s20, top = Tokens.s20, bottom = Tokens.s8), Arrangement.spacedBy(Tokens.s8), Alignment.CenterVertically) {
				Text(stringResource(R.string.ui_subtasks), style = MaterialTheme.typography.titleMedium)
				Text(progress(subtasks), color = Tokens.muted, style = MaterialTheme.typography.bodyMedium)
			}
			Column(Modifier.padding(horizontal = Tokens.s8).clip(RoundedCornerShape(Tokens.surfaceRadius)).background(card)) {
				subtasks.forEachIndexed { i, t -> key(t.id) { TaskRow(Modifier, t, 0, state, model, open, notify, i < subtasks.lastIndex, nested = true,
					count = progress(state.tasks.filter { it.parent == t.id })) } }
			}
		}
		// A quiet line like the one under the list: the plus below the check circles, the label below the titles.
		Row(Modifier.padding(horizontal = Tokens.s8, vertical = Tokens.s4).fillMaxWidth().clip(RoundedCornerShape(Tokens.controlRadius))
			.clickable(role = Role.Button) { addSubtask(Task(0, p = task.p, parent = task.id, section = task.section)) }.heightIn(min = Tokens.s48)
			.padding(start = Tokens.s22), Arrangement.spacedBy(Tokens.s22), Alignment.CenterVertically) {
			Icon(painterResource(R.drawable.ic_plus), null, Modifier.size(Tokens.s20), tint = Tokens.muted)
			Text(stringResource(R.string.add_subtask), color = Tokens.muted)
		}
	}

	@Composable fun line() = HorizontalDivider(Modifier.padding(vertical = Tokens.s8), color = if (dark) Tokens.field else Tokens.line)
	@Composable fun menu() {
		Entry(R.drawable.ic_pencil, stringResource(R.string.edit_task)) { editSaved() }
		val duplicated = stringResource(R.string.ui_task_duplicated)
		Entry(R.drawable.ic_copy_plus, stringResource(R.string.ui_duplicate_task)) {
			leave { model.change(message) { duplicate(id); message(duplicated) } }
		}
		Entry(R.drawable.ic_folder_input, stringResource(R.string.ui_move_to_another_project)) { show("move") }
		if (task.repeat.isNotEmpty() && task.done == 0) {
			line()
			Text(stringResource(R.string.ui_recurring_task_options), Modifier.padding(horizontal = Tokens.s18, vertical = Tokens.s12),
				style = MaterialTheme.typography.titleMedium)
			Entry(R.drawable.ic_circle_check, stringResource(R.string.ui_complete_task)) {
				haptics.performHapticFeedback(HapticFeedbackType.Confirm)
				leave { model.toggle(task, context, message) }
			}
			Entry(R.drawable.ic_check_check, stringResource(R.string.ui_complete_forever)) {
				haptics.performHapticFeedback(HapticFeedbackType.Confirm)
				leave { model.change(message) { completeForGood(id) } }
			}
		}
		line()
		val copied = stringResource(R.string.ui_copied)
		if (!settings.local && task.id > 0) {
			Entry(R.drawable.ic_link, stringResource(R.string.ui_copy_link_to_task)) { copy("${settings.server}/#task-${task.id}", copied) }
		}
		Entry(R.drawable.ic_copy, stringResource(R.string.ui_copy_name)) { copy(task.title, copied) }
		line()
		Entry(R.drawable.ic_trash2, stringResource(R.string.ui_delete_task), tint = Tokens.danger, color = Tokens.danger) { confirm = "delete" }
	}
	@Composable fun dates() = DateChoices(task, { day -> change { onDay(this, day) } }) { change(it) }
	@Composable fun alarms() {
		val future = stringResource(R.string.choose_a_future_reminder)
		fun set(at: Long, day: String) {
			if (at <= System.currentTimeMillis()) notify(future)
			else change { copy(alarm = at, due = due.ifEmpty { day }, zone = ZoneId.systemDefault().id) }
		}
		val names = listOf(stringResource(R.string.ui_in_one_hour), stringResource(R.string.today), stringResource(R.string.tomorrow))
		reminderTimes(ZonedDateTime.now()).forEachIndexed { i, at ->
			if (at != null) Entry(R.drawable.ic_bell, names[i], value = time(at)) { set(at.toInstant().toEpochMilli(), at.toLocalDate().toString()) }
		}
		var picking by remember { mutableStateOf(false) }
		Entry(R.drawable.ic_alarm_clock, stringResource(R.string.ui_another_time)) { picking = true }
		if (picking) WhenPicker(stringResource(R.string.reminder), (alarm?.toLocalDate() ?: dayOr(task.due, today)).coerceAtLeast(today),
			alarm?.toLocalTime()?.truncatedTo(ChronoUnit.MINUTES), AskTime.Required, { picking = false }) { day, at, _ ->
			set(task.dated(day, at, ZoneId.systemDefault()).alarm, day.toString())
		}
		if (alarm != null) Entry(R.drawable.ic_x, stringResource(R.string.ui_no_reminder)) { change { copy(alarm = 0) } }
		line()
		Entry(R.drawable.ic_map_pin, place?.let { placeText(it) } ?: stringResource(R.string.ui_at_a_place_2)) { confirm = "place" }
		if (place != null) Box(Modifier.padding(horizontal = Tokens.s18)) { EnablePlaces() }
		Box(Modifier.padding(horizontal = Tokens.s8)) { EnableReminders() }
	}
	@Composable fun projects() {
		val undo = stringResource(R.string.undo)
		val resources = LocalResources.current
		fun move(to: Project?, section: String) {
			val same = (to?.id ?: 0) == task.p
			page = ""
			if (same && section == task.section) return
			var before = emptyList<Task>()
			val moving = model.change(notify) { before = moveAll(setOf(id), to, section) }
			if (same) return
			// No question beforehand, the toast offers to undo exactly this move.
			val where = listOf(to?.name ?: inbox, section).filter(String::isNotBlank).joinToString(" / ")
			val text = resources.getString(R.string.ui_task_moved_to, where)
			host.currentSnackbarData?.dismiss()
			scope.launch {
				if (host.showSnackbar(text, undo, duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) {
					// Undo can be tapped while the move is still on its way. Waiting in the model's job
					// keeps it when the sheet closes meanwhile.
					model.change(notify) { moving.join(); unmoveAll(before) }
				}
			}
		}
		PlaceChoices(state, task, ::move)
	}

	ModalBottomSheet(onClose, sheetState = sheet, shape = RoundedCornerShape(topStart = Tokens.sheetRadius, topEnd = Tokens.sheetRadius), containerColor = ground,
		contentColor = Tokens.ink, dragHandle = {
			Box(Modifier.padding(vertical = Tokens.s10).size(Tokens.s24, Tokens.s4).background(Tokens.field, CircleShape))
		}) {
		val inner = LocalFocusManager.current
		SideEffect { focus = inner }
		BackHandler(page.isNotEmpty()) { back() }
		Box {
			val tall = Modifier.heightIn(min = (LocalConfiguration.current.screenHeightDp * sheetShare).dp)
			// Covered, the task keeps its draft comment but is not read out.
			Box(if (page.isEmpty()) Modifier else Modifier.clearAndSetSemantics {}) {
				if (task.id > 0) Discussion(tall, task, state.me, notify) { details() }
				else Column(tall.verticalScroll(rememberScrollState())) { details() }
			}
			AnimatedContent(page, Modifier.matchParentSize().clipToBounds(), {
				val deeper = initialState.isEmpty() || targetState == "move"
				val motion = tween<androidx.compose.ui.unit.IntOffset>(Tokens.normal, easing = Tokens.ease)
				(if (deeper) slideInVertically(motion) { it } togetherWith ExitTransition.KeepUntilTransitionsFinished
					else EnterTransition.None togetherWith slideOutVertically(motion) { it })
					.apply { targetContentZIndex = if (deeper) 1f else -1f } using null
			}) { shown ->
				// The empty pointer input keeps taps from reaching the covered task.
				if (shown.isNotEmpty()) Column(Modifier.fillMaxSize().background(ground).pointerInput(Unit) {}) {
					Row(Modifier.padding(start = Tokens.s8, end = Tokens.s20), verticalAlignment = Alignment.CenterVertically) {
						Glyph(R.drawable.ic_arrow_left, stringResource(R.string.back), ::back)
						Text(when (shown) {
							"date" -> stringResource(R.string.date)
							"priority" -> stringResource(R.string.priority)
							"alarm" -> stringResource(R.string.reminder)
							"assign" -> stringResource(R.string.assign)
							"move" -> stringResource(R.string.ui_move)
							else -> task.title
						}, Modifier.padding(start = Tokens.s8), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
					}
					Column(Modifier.verticalScroll(rememberScrollState())) {
						when (shown) {
							"menu" -> menu()
							"date" -> dates()
							"priority" -> priorities.forEachIndexed { i, name ->
								Entry(priorityIcon(i + 1), name, tint = if (i == 3) Tokens.muted else priorityColor(i + 1), chosen = task.priority == i + 1) { change { copy(priority = i + 1) } }
							}
							"alarm" -> alarms()
							"assign" -> (listOf(0L to if (people.size > 2) stringResource(R.string.ui_everyone_short) else stringResource(R.string.both)) + people).forEach { (who, name) ->
								Entry(if (who == 0L) R.drawable.ic_users else R.drawable.ic_user, name, chosen = task.assigned == who) { change { copy(assigned = who) } }
							}
							"move" -> projects()
						}
					}
				}
			}
			SnackbarHost(host, Modifier.align(Alignment.BottomCenter))
		}
	}
	if (confirm == "delete") ConfirmEdit(deleteQuestion(state, task), stringResource(R.string.text_delete), { confirm = "" }) {
		confirm = ""
		// The sheet closes once the task is gone.
		model.change(notify) { Repo.write("delete", deletion(state, task)) }
	}
	if (confirm == "place") PlaceDialog(state, place, { confirm = "" }) {
		confirm = ""
		change { copy(place = it?.encoded().orEmpty()) }
	}
}
