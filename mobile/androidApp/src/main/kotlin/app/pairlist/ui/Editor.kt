package app.pairlist.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.lerp
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.window.DialogWindowProvider
import app.pairlist.R
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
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
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.ui.platform.LocalConfiguration
import androidx.core.content.ContextCompat
import app.pairlist.Linked
import app.pairlist.PairModel
import app.pairlist.voiceTask
import app.pairlist.deletion
import app.pairlist.members
import app.pairlist.Repo
import app.pairlist.clipboardHasImage
import app.pairlist.clipboardImage
import app.pairlist.readImage
import app.pairlist.shared.*
import app.pairlist.shared.State
import java.time.ZoneId
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.json.*
import kotlin.time.Clock
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback

@Composable
internal fun ConfirmEdit(question: String, confirm: String, dismiss: () -> Unit, accept: () -> Unit) {
	PairDialog(onDismissRequest = dismiss, text = { Text(question) }, confirmButton = {
		PairButton(accept) { Text(confirm) }
	}, dismissButton = { TextButton(dismiss) { Text(stringResource(R.string.cancel)) } })
}

private val taskSaver = Saver<Task, String>({ it.toJson().toString() }, { json.decodeFromString<Task>(it) })

// Revert only fields previously populated from the title. Unrelated manual edits survive typing.
internal fun Task.previewTitle(parsed: Parsed?, previous: Parsed?, defaults: Task): Task {
	fun field(value: String?, old: String?, fallback: String, current: String) =
		value?.takeIf { it.isNotBlank() } ?: if (old.isNullOrBlank()) current else fallback
	val hasRepeat = !parsed?.repeat.isNullOrEmpty()
	val hadRepeat = previous?.noDate == true || !previous?.repeat.isNullOrEmpty()
	// "No date" in the title clears all of it. Once it is gone, everything is back.
	val none = parsed?.noDate == true
	val hadNone = previous?.noDate == true
	// A section belongs to its project, so naming another project leaves it behind.
	fun moved(title: Parsed?) = title?.project != null && title.project != defaults.p
	return copy(
		p = parsed?.project ?: if (previous?.project != null) defaults.p else p,
		priority = parsed?.priority ?: if (previous?.priority != null) defaults.priority else priority,
		section = if (moved(parsed) && parsed?.section.isNullOrBlank()) "" else if (moved(previous) && parsed?.section.isNullOrBlank()) defaults.section
			else field(parsed?.section, previous?.section, defaults.section, section),
		labels = field(parsed?.labels, previous?.labels, defaults.labels, labels),
		due = if (none) "" else field(parsed?.due, if (hadNone) "none" else previous?.due, defaults.due, due),
		alarm = when {
			none -> 0
			!parsed?.alarm.isNullOrEmpty() -> localAlarmMillis(parsed.alarm, TimeZone.currentSystemDefault())
			hadNone || !previous?.alarm.isNullOrEmpty() -> defaults.alarm
			else -> alarm
		},
		repeat = when { none -> ""; done != 0 -> if (hadNone) defaults.repeat else repeat; hasRepeat -> parsed.repeat; hadRepeat -> defaults.repeat; else -> repeat },
		interval = when { hasRepeat -> parsed.interval; hadRepeat -> defaults.interval; else -> interval },
		fromDone = when { hasRepeat -> if (parsed.fromDone) 1 else 0; hadRepeat -> defaults.fromDone; else -> fromDone },
		until = when { none -> ""; done != 0 -> if (hadNone) defaults.until else until; hasRepeat -> parsed.until; hadRepeat -> defaults.until; else -> until },
	)
}

// Shows the recognized parts of a text.
@Composable
internal fun highlight(marks: List<Mark>): VisualTransformation {
	// Text in ink is hard to read on a full accent in dark and on purple.
	val mark = if (LocalDark.current || Tokens.onAccent == Color.White) Tokens.accent.copy(alpha = .28f) else Tokens.accent
	return VisualTransformation { text ->
		TransformedText(buildAnnotatedString {
			append(text)
			for (m in marks) if (m.end <= text.length) addStyle(SpanStyle(background = mark), m.start, m.end)
		}, OffsetMapping.Identity)
	}
}

// Fields without border or label, for the quick-add sheet.
@Composable
private fun Hinted(empty: Boolean, hint: String, style: TextStyle, field: @Composable () -> Unit) =
	// At the top, so the cursor stands in the first line of a hint that wraps.
	Box(Modifier.heightIn(min = Tokens.s36).padding(vertical = Tokens.s6)) {
		if (empty) Text(hint, style = style, color = Tokens.muted)
		field()
	}

// The title of a new task. It wraps, and it grows with the sheet. Once it is large, typed letters rise into place.
@Composable
private fun Bare(value: TextFieldValue, change: (TextFieldValue) -> Unit, hint: String, lift: () -> Float, modifier: Modifier,
	look: VisualTransformation, done: () -> Unit) {
	val small = MaterialTheme.typography.titleLarge
	val style = lerp(small, small.copy(fontSize = 26.sp, lineHeight = 30.sp), lift().coerceIn(0f, 1f))
	// A wrapping field takes Enter on a real keyboard as a new line, here it adds the task.
	val enter = Modifier.onPreviewKeyEvent { event ->
		(event.key == Key.Enter || event.key == Key.NumPadEnter).also { if (it && event.type == KeyEventType.KeyDown) done() }
	}
	val context = LocalContext.current
	val letters = rememberLetters(value.text)
	val measurer = rememberTextMeasurer()
	BasicTextField(value, { letters.type(it, lift() > .5f && animationsOn(context)); change(it) }, modifier.fillMaxWidth().then(enter), textStyle = style.copy(color = Tokens.ink),
		onTextLayout = letters::place, visualTransformation = letters.hidden(look), cursorBrush = SolidColor(Tokens.ink), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
		keyboardActions = KeyboardActions(onSend = { done() })) { text ->
		Hinted(value.text.isEmpty(), hint, style) { Box(letters.modifier(measurer, style.copy(color = Tokens.ink))) { text() } }
	}
}

// The # / @ word the cursor is in.
private val marker = Regex("""(?:^|\s)([#/@])((?:[^#/@\s][^#/@]*)?)$""")

private class Option(val name: String, val icon: Int, val shared: Boolean = false, val id: Long = 0, val depth: Int = 0, val tint: Color = Color.Unspecified,
	val chosen: Boolean = false)

// Puts [word] in place of start..end and takes out the earlier choices of these kinds. Gives the text and the cursor.
internal fun replaceChoice(text: String, marks: List<Mark>, start: Int, end: Int, kinds: List<String>, word: String): kotlin.Pair<String, Int> {
	var head = text.take(start)
	var tail = text.drop(end)
	for (m in marks.filter { it.kind in kinds }.sortedByDescending { it.start }) {
		if (m.end <= start) head = head.removeRange(m.start, m.end)
		else if (m.start >= end) tail = tail.removeRange(m.start - end, m.end - end)
	}
	val spaces = Regex("""\s+""")
	head = head.replace(spaces, " ").trimStart() + word
	return head + tail.replace(spaces, " ").trimStart() to head.length
}

// Exact name first, then names starting with the query, then names containing it.
private fun List<Option>.matching(query: String): List<Option> {
	if (query.isEmpty()) return this
	val found = filter { it.name.contains(query, true) }
		.sortedBy { if (it.name.equals(query, true)) 0 else if (it.name.startsWith(query, true)) 1 else 2 }
	// Nothing left to complete once the only match is typed out.
	return if (found.size == 1 && found[0].name.equals(query, true)) emptyList() else found
}

// The choices for # / @, like the web's #suggestions, and the priorities.
@Composable
private fun Suggestions(title: String, options: List<Option>, modifier: Modifier, pick: (Option) -> Unit) {
	Surface(modifier, RoundedCornerShape(Tokens.surfaceRadius), if (LocalDark.current) Tokens.surface else Tokens.bg,
		border = BorderStroke(Tokens.s1, if (LocalDark.current) Tokens.field else Tokens.line), shadowElevation = Tokens.s8) {
		LazyColumn(contentPadding = PaddingValues(Tokens.s6)) {
			item { Text(title, Modifier.padding(horizontal = Tokens.s10, vertical = Tokens.s8), color = Tokens.muted, maxLines = 1, overflow = TextOverflow.Ellipsis) }
			items(options) { option ->
				Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(Tokens.s8)).clickable { pick(option) }.semantics { if (option.chosen) selected = true }
					.heightIn(min = Tokens.s44).padding(start = Tokens.s10 + Tokens.s20 * option.depth, end = Tokens.s10), Arrangement.spacedBy(Tokens.s10), Alignment.CenterVertically) {
					Icon(painterResource(option.icon), null, Modifier.size(Tokens.s18), tint = if (option.tint.isSpecified) option.tint else Tokens.muted)
					Text(option.name, Modifier.weight(1f, option.chosen), maxLines = 1, overflow = TextOverflow.Ellipsis)
					if (option.chosen) Icon(painterResource(R.drawable.ic_check), null, Modifier.size(Tokens.s18))
					if (option.shared) Icon(painterResource(R.drawable.ic_users), null, Modifier.size(Tokens.s16), tint = Tokens.muted)
				}
			}
		}
	}
}

// The images that go with a new task. A copied one is offered here, because only the description can take it from the keyboard.
@Composable
private fun PastedImages(model: PairModel, busy: Boolean, paste: () -> Unit) {
	val context = LocalContext.current
	val focused = LocalWindowInfo.current.isWindowFocused
	val offer = remember(focused) { clipboardHasImage(context) } && model.images.isEmpty()
	if (offer) TextButton(paste, enabled = !busy) {
		Icon(painterResource(R.drawable.ic_paperclip), null, Modifier.size(Tokens.s18))
		Text(stringResource(R.string.ui_attach_copied_image), Modifier.padding(start = Tokens.s6))
	}
	FlowRow(horizontalArrangement = Arrangement.spacedBy(Tokens.s6)) {
		for (image in model.images) InputChip(false, { model.images -= image }, { Text(image.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
			enabled = !busy, leadingIcon = { Icon(painterResource(R.drawable.ic_paperclip), null, Modifier.size(Tokens.s18)) },
			trailingIcon = { Icon(painterResource(R.drawable.ic_x), stringResource(R.string.remove), Modifier.size(Tokens.s18)) })
	}
}

@Composable
// Editing an existing task takes the full screen, a new one (also a subtask) the quick-add sheet. Both share this state.
fun Editor(model: PairModel, state: State, task: Task?, initial: Task, onClose: () -> Unit, onOpen: (Task) -> Unit, message: (String) -> Unit,
	exact: Boolean = false, linked: Deferred<Linked?>? = null) =
	key(state.me.id, task?.id, initial.parent) {
		val context = LocalContext.current
		val original = rememberSaveable(saver = taskSaver) { task ?: initial }
		var defaults by rememberSaveable(stateSaver = taskSaver) { mutableStateOf(original) }
		var draft by rememberSaveable(stateSaver = taskSaver) { mutableStateOf(original) }
		var literal by rememberSaveable { mutableStateOf(task != null || exact) }
		val busy = model.saving
		var confirm by remember { mutableStateOf("") }
		// The sheet is its own window, so its messages show above it instead of in the screen behind.
		val host = remember { SnackbarHostState() }
		val scope = rememberCoroutineScope()
		val notify: (String) -> Unit = if (task != null) message else { text ->
			host.currentSnackbarData?.dismiss()
			scope.launch { host.showSnackbar(text) }
		}
		// Adding a subtask composes the parent's editor and the sheet at once; only the one that started the save reacts to its result.
		var started by rememberSaveable { mutableStateOf(false) }
		var fromVoice by rememberSaveable { mutableStateOf(false) }
		// Opened by holding the plus button: the sheet stays out of sight behind the recording screen, unless recording fails.
		var quiet by rememberSaveable { mutableStateOf(model.voiceNext && task == null && initial.parent == 0L) }
		// Restored after the process died mid-save: that save is gone, so it must not claim someone else's result.
		LaunchedEffect(Unit) { if (!model.saving && !model.saveDone && model.saveError.isEmpty()) started = false }
		// While the voice review is open, a failed save shows in its dialog instead.
		LaunchedEffect(model.saveError) {
			if (started && model.saveError.isNotEmpty()) {
				started = false
				if (model.voice == "review") model.voiceError = model.saveError else notify(model.saveError)
				model.saveError = ""
			}
		}
		// The subtasks typed into the large sheet. They are added together with the task.
		var below by rememberSaveable { mutableStateOf(listOf<String>()) }
		// Closing the sheet asks first when something is typed.
		val typed = draft.title.isNotBlank() || draft.notes.isNotBlank() || below.any(String::isNotBlank) || (task == null && model.images.isNotEmpty())
		val dismiss = { if (typed) confirm = "discard" else onClose() }
		val lift = rememberLift()
		BackHandler(enabled = busy || task == null) { if (!busy) { if (lift.large) lift.settle(false) else dismiss() } }
		val focus = remember { FocusRequester() }
		val inbox = stringResource(R.string.inbox)
		// Two projects can have the same name. The one picked from the list comes first.
		var picked by rememberSaveable { mutableLongStateOf(-1) }
		// A new subtask belongs to the project and section of the task above it, so neither counts in its title.
		val subtask = task == null && original.parent != 0L
		fun parse(raw: String) = parseTask(raw, if (subtask) emptyList() else (state.projects + Project(0, inbox)).sortedBy { it.id != picked },
			Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()), if (subtask) emptyList() else state.sections, defaults.p, lang = appLanguage())
		var candidate by remember { mutableStateOf(parse(draft.title)) }
		val parsed = candidate.takeUnless { literal }
		fun update(next: Task) {
			val project = state.projects.find { it.id == next.p }
			val parent = state.tasks.find { it.id == next.parent && it.p == next.p }
			draft = next.copy(
				parent = parent?.id ?: 0,
				assigned = if (next.assigned in members(project)) next.assigned else 0,
				section = if (next.p == 0L) "" else parent?.section ?: next.section,
			)
		}
		fun preview(raw: String, exact: Boolean = literal) {
			// Read here and not from the last frame: two letters can arrive within one.
			val previous = candidate.takeUnless { literal }
			candidate = parse(raw)
			literal = exact
			update(draft.copy(title = raw).previewTitle(candidate.takeUnless { exact }, previous, defaults))
		}
		// Whether the priorities show. Like the choices for #, they leave the keyboard open.
		var ranking by rememberSaveable { mutableStateOf(false) }
		// The title with its cursor. The text itself lives in the draft.
		var field by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue(original.title, TextRange(original.title.length))) }
		fun type(next: TextFieldValue) {
			// The name wraps on screen but stays one line: a line break, typed or pasted, becomes a space.
			val flat = if ('\n' !in next.text) next else {
				val text = next.text.replace(Regex(" *\n+ *"), " ")
				val shift = next.text.length - text.length
				next.copy(text = text, selection = TextRange((next.selection.end - shift).coerceIn(0, text.length)))
			}
			field = if (flat.text.length > 300) flat.copy(text = flat.text.take(300)) else flat
			if (field.text == draft.title) return
			ranking = false
			preview(field.text)
		}
		val notes = rememberTextFieldState(draft.notes)
		var sent by rememberSaveable { mutableStateOf("") }
		LaunchedEffect(model.saveDone) {
			if (!started || !model.saveDone) return@LaunchedEffect
			started = false
			// Spoken tasks close the recording screen into the button first, with a few frames to spare, as it starts a frame late.
			// Cleared only then: this effect restarts on it.
			if (fromVoice && animationsOn(context)) delay(Tokens.shrink + 80L)
			fromVoice = false
			model.saveDone = false
			if (!subtask) return@LaunchedEffect onClose()
			// Subtasks usually come in groups, so the sheet is ready for the next one. That may already be in the field.
			if (draft.title + "\n" + notes.text != sent) return@LaunchedEffect
			defaults = original
			draft = original
			literal = false
			picked = -1
			candidate = parse("")
			field = TextFieldValue("")
			notes.clearText()
		}
		val marks = highlight(parsed?.marks.orEmpty())
		val noSection = Option(stringResource(R.string.no_section), R.drawable.ic_x)
		val before = field.text.take(field.selection.start)
		val token = if (parsed != null && field.selection.collapsed) marker.find(before) else null
		val query = token?.groupValues?.get(2).orEmpty()
		val options = when (token?.groupValues?.get(1).takeUnless { subtask && it != "@" }) {
			"#" -> listOf(Option(inbox, R.drawable.ic_inbox)) + projectTree(state.projects).map { (p, depth) -> Option(p.name, R.drawable.ic_hash, p.shared, p.id, if (query.isEmpty()) depth else 0) }
			"/" -> state.sections.filter { it.p == draft.p }.map { Option(it.name, R.drawable.ic_gallery_vertical) } +
				if (draft.section.isBlank()) emptyList() else listOf(noSection)
			"@" -> state.tasks.flatMap { it.labels.split(" ") }.filter(String::isNotBlank).distinct().map { Option(it.removePrefix("@"), R.drawable.ic_tag) }
			else -> emptyList()
		}.matching(query)
		// Replaces the word under the cursor, also when the cursor stands in its middle, and the choice made before.
		fun pick(choice: Option) {
			val none = choice.name == noSection.name && choice.icon == noSection.icon
			val symbol = token?.groupValues?.get(1) ?: return
			if (symbol == "#") picked = choice.id
			if (none) defaults = defaults.copy(section = "")
			val end = before.length + Regex("""^\S*""").find(field.text.drop(before.length))!!.value.length
			val (text, cursor) = replaceChoice(field.text, parsed?.marks.orEmpty(), before.length - query.length - 1, end,
				when (symbol) { "#" -> listOf("#", "/"); "/" -> listOf("/"); else -> emptyList() }, if (none) "" else symbol + choice.name + " ")
			// The same name can still mean the other project.
			if (text == draft.title) preview(text)
			type(TextFieldValue(text, TextRange(cursor)))
			if (none) update(draft.copy(section = ""))
			focus.requestFocus()
		}
		val choosing = token?.groupValues?.get(1).takeIf { options.isNotEmpty() }
		// The button types the symbol, and the choices appear above the sheet. A second tap takes it back.
		fun choose(symbol: String) {
			ranking = false
			// Without any label yet nothing shows, but the symbol alone is taken back all the same.
			val open = choosing == symbol || (query.isEmpty() && token?.groupValues?.get(1) == symbol)
			var text = field.text
			if (open) text = text.removeRange(before.length - query.length - 1, before.length)
			text = text.trim().replace(Regex("""\s+"""), " ")
			if (!open) text = if (text.isEmpty()) symbol else "$text $symbol"
			literal = false
			type(TextFieldValue(text, TextRange(text.length)))
			focus.requestFocus()
		}
		val heading = when (choosing) {
			"#" -> stringResource(R.string.ui_my_projects)
			"/" -> stringResource(R.string.ui_sections)
			else -> stringResource(R.string.labels)
		}
		@Composable fun choices(modifier: Modifier) {
			if (ranking) Suggestions(stringResource(R.string.priority), listOf(R.string.urgent, R.string.high, R.string.medium, R.string.normal).mapIndexed { i, name ->
				Option("p${i + 1} · " + stringResource(name), priorityIcon(i + 1), id = i + 1L, tint = if (i == 3) Tokens.muted else priorityColor(i + 1), chosen = draft.priority == i + 1)
			}, modifier) {
				ranking = false
				update(draft.copy(priority = it.id.toInt()))
			}
			else if (options.isNotEmpty()) Suggestions(heading, options, modifier, ::pick)
		}
		// A symbol without a choice is left over from the buttons.
		val name = (parsed?.title?.replace(Regex("""(?:^|\s)[#/@]$"""), "") ?: draft.title).trim()
		val invalid = stringResource(R.string.check_date_time_or_interval)
		// The partner may revoke the project while this is open; the draft stays and asks for a new choice.
		val gone = draft.p != 0L && state.projects.none { it.id == draft.p }
		val problem = when {
			gone -> stringResource(R.string.ui_choose_project)
			!parsed?.section.isNullOrBlank() && draft.p == 0L -> stringResource(R.string.select_a_project_for_this_section)
			parsed?.invalid == true || (draft.repeat.isNotEmpty() && draft.interval !in 1..365) -> invalid
			name.isEmpty() -> stringResource(R.string.enter_a_task_name)
			draft.repeat.isNotBlank() && draft.due.isEmpty() -> stringResource(R.string.error_choose_a_due_date_for_repetition)
			else -> null
		}
		val unavailable = stringResource(R.string.ui_file_unavailable_or_over_5_mib)
		val disconnected = stringResource(R.string.ui_images_need_connection)
		// A task saved before its image is read would go without it.
		var reading by remember { mutableIntStateOf(0) }
		fun paste(image: android.net.Uri) {
			reading++
			scope.launch {
				try { model.images += readImage(context, image) }
				catch (e: kotlinx.coroutines.CancellationException) { throw e }
				catch (_: Exception) { notify(unavailable) }
				finally { reading-- }
			}
		}
		val future = stringResource(R.string.choose_a_future_reminder)
		// Speaking tasks: the recording lives in the model, the lines of the review are saved together.
		val lang = LocalConfiguration.current.locales[0].language.takeIf { it in setOf("en", "de", "fr", "es", "it", "nl") } ?: "en"
		val denied = stringResource(R.string.ui_allow_the_microphone_in_settings)
		val microphone = rememberLauncherForActivityResult(RequestPermission()) { if (it) model.startVoice(lang, original.p) else { quiet = false; notify(denied) } }
		fun record() {
			if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) model.startVoice(lang, original.p)
			else microphone.launch(Manifest.permission.RECORD_AUDIO)
		}
		fun addVoice(lines: List<String>) {
			if (busy) return
			val now = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault())
			val payloads = lines.map { voiceTask(it, state, original, inbox, now) }
			started = true
			fromVoice = true
			model.saveVoice(payloads)
		}
		// Opened by the microphone button: record at once, and close again when the recording ends without tasks.
		var spoken by rememberSaveable { mutableStateOf(false) }
		LaunchedEffect(Unit) {
			if (!model.voiceNext) return@LaunchedEffect
			model.voiceNext = false
			if (task == null && !subtask && state.voice) { spoken = true; record() }
		}
		// A save closes the sheet on its own (see saveDone), so only a cancelled recording or review closes it here.
		// A failed recording or request keeps it open, so its message shows below (see voiceError).
		var heard by rememberSaveable { mutableStateOf(false) }
		var sending by rememberSaveable { mutableStateOf(false) }
		LaunchedEffect(model.voice, model.saving) {
			if (!spoken) return@LaunchedEffect
			when {
				model.saving -> sending = true
				model.voice.isNotEmpty() -> { heard = true; sending = false }
				heard && !sending -> {
					heard = false
					if (model.voiceError.isNotEmpty()) return@LaunchedEffect
					if (animationsOn(context)) delay(Tokens.shrink + 80L)
					onClose()
				}
			}
		}
		val failure = voiceMessage(model.voiceError)
		LaunchedEffect(model.voiceError) {
			if (task == null && model.voiceError.isNotEmpty() && model.voice != "review") { quiet = false; notify(failure); model.voiceError = "" }
		}
		// The page behind a shared link is still being read. Sent meanwhile, the task waits for it.
		var looking by rememberSaveable { mutableStateOf(linked != null) }
		var waiting by rememberSaveable { mutableStateOf(false) }
		LaunchedEffect(Unit) {
			if (!looking) return@LaunchedEffect
			linked?.await()?.let {
				// What was typed in the meantime stays.
				if (draft.title == original.title) type(TextFieldValue(it.title, TextRange(it.title.length)))
				if (notes.text.toString() == original.notes) notes.setTextAndPlaceCursorAtEnd(it.notes)
				draft = draft.copy(notes = notes.text.toString(), card = it.card.encoded())
			}
			looking = false
		}
		fun submit(delete: Boolean = false) {
			if (busy || reading > 0) return
			if (looking) { waiting = true; return }
			val moving = confirm == "move"
			confirm = ""
			if (!delete) {
				if (problem != null) return notify(problem)
				if (task == null && model.images.isNotEmpty() && Repo.status.value.offline) return notify(disconnected)
				if (task != null && original.p != draft.p && !moving) {
					confirm = "move"
					return
				}
				if (draft.alarm != 0L && draft.alarm != original.alarm && draft.alarm <= System.currentTimeMillis()) return notify(future)
			}
			// A line reads like a title, but its project and section are those of the task.
			val lines = try {
				if (delete) emptyList() else below.filter(String::isNotBlank).map {
					JsonObject(voiceTask(it, state.copy(projects = emptyList(), sections = emptyList()), Task(0, p = draft.p, section = draft.section), inbox,
						Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault())) + mapOf("p" to JsonPrimitive(draft.p), "section" to JsonPrimitive(draft.section)))
				}
			} catch (e: ApiError) { return notify(errorText(context, e.message)) }
			val payload = if (delete) deletion(state, original) else buildJsonObject {
				if (task != null) { put("id", original.id); put("v", original.v) }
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
				put("place", draft.place)
				put("card", draft.card)
				put("interval", if (draft.repeat.isBlank()) 1 else draft.interval)
				put("fromDone", draft.fromDone)
				put("until", if (draft.repeat.isBlank()) "" else draft.until)
				put("zone", if (original.repeat.isNotBlank() && original.alarm == draft.alarm) original.zone else ZoneId.systemDefault().id)
			}
			started = true
			sent = draft.title + "\n" + draft.notes
			model.save(if (delete) "delete" else "save", payload, lines)
		}

		LaunchedEffect(looking, waiting) {
			if (looking || !waiting) return@LaunchedEffect
			waiting = false
			submit()
		}

		val save = stringResource(R.string.save)
		val delete = stringResource(R.string.text_delete)
		val projects = listOf(0L to inbox) + state.projects.map { it.id to it.name }
		fun chooseProject(id: Long, section: String = "") {
			defaults = defaults.copy(p = id, section = section)
			update(draft.copy(p = id, section = section))
			preview(draft.title)
		}
		// What the marks in the title cannot say: an impossible date, and the way back to a plain title.
		@Composable fun hints() {
			if (draft.title.isNotBlank() && (candidate.invalid || candidate.title != draft.title.trim().replace(Regex("""\s+"""), " "))) {
				if (parsed?.invalid == true) Text(invalid, color = Tokens.danger)
				// Without a border around the fields, the box lines up with their text.
				Row(Modifier.offset(x = if (task == null) -Tokens.s14 else Tokens.gapNone), verticalAlignment = Alignment.CenterVertically) {
					Checkbox(literal, { preview(draft.title, it) })
					Text(stringResource(R.string.use_exact_title))
				}
			}
		}
		if (task == null) {
			val window = (LocalView.current.parent as? DialogWindowProvider)?.window
			SideEffect { window?.setDimAmount(if (quiet) 0f else .4f) }
			val haptics = LocalHapticFeedback.current
			if (!quiet) Box(Modifier.fillMaxSize().imePadding(), contentAlignment = Alignment.BottomCenter) {
				Box(Modifier.fillMaxSize().clickable(interactionSource = null, indication = null) { if (!busy) dismiss() })
				Column(Modifier.statusBarsPadding().padding(top = Tokens.s8)) {
					val big by remember { derivedStateOf { lift.value > .5f } }
					// Whether anything of the large sheet shows, so the small one leaves it out completely.
					val rising by remember { derivedStateOf { lift.value > 0f } }
					val panel = remember { mutableStateOf("") }
					val picking = remember { mutableStateOf("") }
					val ground = if (LocalDark.current) Tokens.surface else Tokens.bg
					SnackbarHost(host)
					if (!big) choices(Modifier.padding(horizontal = Tokens.s16, vertical = Tokens.s8).weight(1f, false).heightIn(max = Tokens.suggestions).fillMaxWidth())
					Surface(Modifier.fillMaxWidth().lifted(lift, !busy) { dismiss() }, RoundedCornerShape(topStart = Tokens.sheetRadius, topEnd = Tokens.sheetRadius),
						ground, shadowElevation = Tokens.s8) {
						Column(Modifier.navigationBarsPadding().padding(start = Tokens.s16, end = Tokens.s16, bottom = Tokens.s8)) {
							Grip(lift, Modifier.align(Alignment.CenterHorizontally))
							val place = if (gone) stringResource(R.string.ui_choose_project) else projects.first { it.first == draft.p }.second
							if (rising) Row(Modifier.grown { lift.stage(.3f, .9f) }.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
								Box(Modifier.offset(x = -Tokens.s14)) { Glyph(R.drawable.ic_x, stringResource(R.string.close)) { if (!busy) dismiss() } }
								if (!subtask) Row(Modifier.clip(RoundedCornerShape(Tokens.controlRadius)).clickable(role = Role.Button) { choose("#") }.heightIn(min = Tokens.s48)
									.padding(horizontal = Tokens.s8), Arrangement.spacedBy(Tokens.s4), Alignment.CenterVertically) {
									Text("#" + place + if (draft.section.isBlank()) "" else " /${draft.section}", Modifier.weight(1f, false), color = Tokens.muted, fontWeight = FontWeight.Medium,
										maxLines = 1, overflow = TextOverflow.Ellipsis)
									Icon(painterResource(R.drawable.ic_chevron_down), null, Modifier.size(Tokens.s16), tint = Tokens.muted)
								}
							}
							val scroll = rememberScrollState()
							Column(Modifier.weight(1f, rising).verticalScroll(scroll)) { Column(Modifier.onSizeChanged { lift.content = it.height - scroll.viewportSize }) {
								Box {
									if (rising) NewCheck(draft.priority, Modifier.padding(top = Tokens.s12).graphicsLayer {
										val shown = lift.stage(.35f, .8f)
										alpha = shown
										scaleX = .3f + .7f * lift.value
										scaleY = scaleX
									})
									Bare(field, ::type, if (original.parent != 0L) stringResource(R.string.ui_subtask) else stringResource(R.string.tomorrow_8am_make_tea),
										{ lift.value }, Modifier.indented { lift.stage(0f, .55f) }.focusRequester(focus), marks) { submit() }
								}
								Column(Modifier.indented { lift.stage(0f, .55f) }) {
									if (rising) Box(Modifier.grown { lift.stage(.4f, .95f) }) {
										Values(state, draft, ground) {
											panel.value = ""
											when (it) {
												"due" -> { ranking = false; picking.value = "due" }
												"priority" -> ranking = !ranking
												"labels" -> choose("@")
												else -> { ranking = false; panel.value = it }
											}
										}
									}
									val cardSpace = Modifier.padding(vertical = Tokens.s8)
									if (looking) LoadingCard(cardSpace) else cardOf(draft)?.let { LinkCard(it, cardSpace, 4) }
									val body = MaterialTheme.typography.bodyLarge
									val tone by animateColorAsState(if (big) Tokens.ink else Tokens.muted, tween(Tokens.normal), label = "notes")
									LaunchedEffect(notes) { snapshotFlow { notes.text.toString() }.collect { draft = draft.copy(notes = it) } }
									BasicTextField(notes, Modifier.fillMaxWidth().pastesImages(::paste), inputTransformation = InputTransformation.maxLength(4000),
										lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = if (big) Int.MAX_VALUE else 4), textStyle = body.copy(color = tone),
										cursorBrush = SolidColor(Tokens.ink), decorator = {
											Hinted(notes.text.isEmpty(), stringResource(R.string.description), body, it)
										})
									hints()
									PastedImages(model, busy) { clipboardImage(context)?.let(::paste) }
									if (draft.alarm != 0L || draft.place.isNotEmpty()) EnableReminders()
									// Typed ones stay in view on the small sheet, they are saved from there as well.
									val some = below.any(String::isNotBlank)
									if (!subtask && (rising || some)) Box(Modifier.grown { if (some) 1f else lift.stage(.55f, 1f) }) { NewSubtasks(below, !busy) { below = it } }
								}
							} }
							// The large sheet leaves no room above it.
							if (big) choices(Modifier.padding(vertical = Tokens.s4).heightIn(max = Tokens.suggestionsInside).fillMaxWidth())
							Chips(state, draft, original.parent, true, ranking, { ranking = it }, ::update, choosing == "@", { choose("@") }, big, panel, picking, where = {
								if (subtask) return@Chips
								AnimatedVisibility(!big, enter = fadeIn() + expandHorizontally(), exit = fadeOut() + shrinkHorizontally()) {
									QuickIcon(if (draft.p == 0L) R.drawable.ic_inbox else R.drawable.ic_hash, if (draft.p == 0L) "" else place,
										stringResource(R.string.project) + ": " + place, choosing == "#") { choose("#") }
								}
								val section = stringResource(R.string.section)
								if (draft.parent == 0L && state.sections.any { it.p == draft.p && draft.p != 0L }) QuickIcon(R.drawable.ic_gallery_vertical, if (big) "" else draft.section,
									if (draft.section.isEmpty()) section else "$section: ${draft.section}", choosing == "/") { choose("/") }
							}) {
								// Next to the send button, so it is in reach and not lost among the chips.
								if (!subtask && state.voice && model.voice.isEmpty() && draft.title.isBlank() && notes.text.isBlank() && model.images.isEmpty()) QuickIcon(R.drawable.ic_mic, "", stringResource(R.string.speak_tasks), false) { record() }
								val ready = !busy && !waiting && reading == 0 && draft.title.isNotBlank()
								Box(Modifier.size(Tokens.s44).alpha(if (ready) 1f else .4f).clip(CircleShape).background(Tokens.brand)
									.clickable(ready, role = Role.Button) { haptics.performHapticFeedback(HapticFeedbackType.VirtualKey); submit() }, contentAlignment = Alignment.Center) {
									Icon(painterResource(R.drawable.ic_arrow_up), stringResource(R.string.add_task), Modifier.size(Tokens.s22), tint = Tokens.onBrand)
								}
							}
						}
					}
				}
			}
		} else Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(horizontal = Tokens.s20)) {
			Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
				TextButton(onClose, enabled = !busy) { Text(stringResource(R.string.cancel)) }
				PairButton({ submit() }, enabled = !busy) { Text(save) }
			}
			Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = Tokens.s12),
				verticalArrangement = Arrangement.spacedBy(Tokens.s8)) {
				Text(stringResource(R.string.edit_task), style = MaterialTheme.typography.titleLarge)
				PairField(field, ::type, Modifier.fillMaxWidth().focusRequester(focus),
					label = { Text(stringResource(R.string.task_name)) }, visualTransformation = marks,
					keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
					placeholder = { Text(stringResource(R.string.tomorrow_8am_make_tea)) })
				if (!ranking) choices(Modifier.heightIn(max = Tokens.suggestions).fillMaxWidth())
				PairField(draft.notes, { draft = draft.copy(notes = it.take(4000)) }, Modifier.fillMaxWidth(),
					label = { Text(stringResource(R.string.description)) })
				hints()
				Chips(state, draft, original.parent, false, ranking, { ranking = it }, ::update)
				if (ranking) choices(Modifier.heightIn(max = Tokens.suggestions).fillMaxWidth())
				if (draft.alarm != 0L || draft.place.isNotEmpty()) EnableReminders()
				EditChoice(stringResource(R.string.project), draft.p, projects, ::chooseProject)
				if (draft.p != 0L) {
					PairField(draft.section, { draft = draft.copy(section = it.take(80)) }, Modifier.fillMaxWidth(),
						label = { Text(stringResource(R.string.section)) }, singleLine = true, readOnly = draft.parent != 0L)
					if (draft.parent == 0L) FlowRow {
						for (section in state.sections.filter { it.p == draft.p && it.name.startsWith(draft.section, true) }.take(5)) {
							TextButton({ draft = draft.copy(section = section.name) }) {
								Icon(painterResource(R.drawable.ic_gallery_vertical), null, Modifier.size(Tokens.s16))
								Spacer(Modifier.width(Tokens.s8))
								Text(section.name)
							}
						}
					}
				}
				FlowRow {
					TextButton({ onOpen(Task(0, p = original.p, parent = original.id, section = original.section)) }, enabled = !busy) {
						Text(stringResource(R.string.add_subtask))
					}
					TextButton({ confirm = "delete" }, enabled = !busy) { Text(delete, color = Tokens.danger) }
				}
			}
		}
		LaunchedEffect(quiet) { if (task == null && !quiet) focus.requestFocus() }
		if (task == null && !subtask) VoiceFlow(model, state, original, busy, ::addVoice)
		if (confirm == "discard") ConfirmEdit(stringResource(R.string.ui_discard_draft), stringResource(R.string.ui_discard), { confirm = "" }, onClose)
		if (confirm == "delete") ConfirmEdit(deleteQuestion(state, original), delete, { confirm = "" }) { submit(true) }
		if (confirm == "move") ConfirmEdit(stringResource(R.string.move_the_task_with_its_subtasks_comments_and_files_and_change_who_can_see), save, { confirm = "" }) { submit() }
	}
