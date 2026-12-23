package app.pairlist.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import app.pairlist.*
import app.pairlist.R
import app.pairlist.shared.Project
import app.pairlist.shared.State
import app.pairlist.shared.Task
import java.time.LocalDate
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray

fun toggled(selected: Set<Long>, id: Long): Set<Long> = if (id in selected) selected - id else selected + id

// Takes everything the list shows, and clears it once that is all taken.
fun allOrNone(selected: Set<Long>, listed: List<Long>): Set<Long> = if (selected.containsAll(listed)) emptySet() else listed.toSet()

// Nothing that is out of sight gets acted on later.
fun kept(selected: Set<Long>, listed: List<Long>): Set<Long> = selected intersect listed.toSet()

// The day all of them are due, "" when they differ or have none.
fun sharedDay(tasks: List<Task>): String = tasks.map { it.due }.distinct().singleOrNull().orEmpty()

// The subtasks the deletion payloads name, which go along.
fun namedBelow(payloads: List<JsonObject>): Int = payloads.sumOf { it["below"]?.jsonArray?.size ?: 0 }

// Says what happened to the selected tasks and offers to undo it. A new message replaces the one on screen.
@Composable
internal fun DoneMessage(model: PairModel, host: SnackbarHostState, message: (String) -> Unit) {
	val done = model.done
	val scope = rememberCoroutineScope()
	val resources = LocalResources.current
	val undo = stringResource(R.string.undo)
	LaunchedEffect(done) {
		if (done == null) return@LaunchedEffect
		model.done = null
		host.currentSnackbarData?.dismiss()
		scope.launch {
			val back = done.undo
			val result = host.showSnackbar(done.text(resources), back?.let { undo }, duration = SnackbarDuration.Long)
			if (result == SnackbarResult.ActionPerformed && back != null) model.change(message, back)
		}
	}
}

// Takes the place of the view's title while tasks are being selected.
@Composable
fun SelectionTitle(count: Int, all: () -> Unit, close: () -> Unit) =
	Row(Modifier.fillMaxWidth().heightIn(min = Tokens.s48).padding(horizontal = Tokens.s6), verticalAlignment = Alignment.CenterVertically) {
		Glyph(R.drawable.ic_x, stringResource(R.string.close), close)
		Text(pluralStringResource(R.plurals.ui_count_selected, count, count), Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
			style = MaterialTheme.typography.titleMedium)
		TextButton(all) { Text(stringResource(R.string.ui_all)) }
	}

// Takes the place of the tabs while tasks are being selected. [ids] are the picked tasks the list still shows.
@Composable
internal fun SelectionBar(model: PairModel, state: State, ids: Set<Long>, message: (String) -> Unit) {
	val picked = state.tasks.filter { it.id in ids }
	val ready = !model.acting && picked.isNotEmpty()
	val haptics = LocalHapticFeedback.current
	// The open sheet or question: "date", "day", "move", "delete" or none. Saved, so a rotation keeps it.
	var open by rememberSaveable { mutableStateOf("") }
	val close = { open = "" }
	// What it was about has left the list.
	LaunchedEffect(picked.isEmpty()) { if (picked.isEmpty()) close() }

	fun complete() {
		haptics.performHapticFeedback(HapticFeedbackType.Confirm)
		model.act(message) {
			val count = Repo.state.value?.tasks.orEmpty().count { it.id in ids && it.done == 0 }
			val back = completeAll(ids)
			if (count == 0) null
			else PairModel.Done({ it.getQuantityString(R.plurals.ui_count_completed, count, count) }, if (back.isEmpty()) null else ({ reopenAll(back) }))
		}
	}
	fun date(day: String) = model.act(message) {
		val before = changeAll(ids) { onDay(this, day) }
		if (before.isEmpty()) null
		else PairModel.Done({ it.getQuantityString(R.plurals.ui_count_dated, before.size, before.size) }) { undateAll(before) }
	}
	fun move(to: Project?, section: String) = model.act(message) {
		val before = moveAll(ids, to, section)
		// Subtasks that only went along are not counted.
		val count = before.count { it.id in ids }
		if (count == 0) null else PairModel.Done({
			val place = listOf(to?.name ?: it.getString(R.string.inbox), section).filter(String::isNotBlank).joinToString(" / ")
			it.getQuantityString(R.plurals.ui_count_moved, count, count, place)
		}) { unmoveAll(before) }
	}

	// Above the keyboard, which a search field can bring up.
	NavigationBar(windowInsets = NavigationBarDefaults.windowInsets.union(WindowInsets.ime)) {
		// As wide as their names. With very large text they go on a second line instead of squeezing the last one.
		FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly) {
			BarButton(R.drawable.ic_check, R.string.complete, ready && picked.any { it.done == 0 }, click = ::complete)
			BarButton(R.drawable.ic_calendar, R.string.date, ready) { open = "date" }
			BarButton(R.drawable.ic_folder_input, R.string.ui_move, ready) { open = "move" }
			BarButton(R.drawable.ic_trash2, R.string.text_delete, ready, Tokens.danger) { open = "delete" }
		}
	}

	if (picked.isEmpty()) return
	val day = sharedDay(picked)
	when (open) {
		"date" -> ChoiceSheet(stringResource(R.string.date), close) { leave ->
			DayChoices(day, picked.any { it.due.isNotEmpty() }) { on -> leave { date(on) } }
			HorizontalDivider(Modifier.padding(vertical = Tokens.s8), color = if (LocalDark.current) Tokens.field else Tokens.line)
			Entry(R.drawable.ic_calendar_range, stringResource(R.string.ui_another_day)) { leave { open = "day" } }
		}
		"day" -> WhenPicker(stringResource(R.string.date), dayOr(day, LocalDate.now()), null, AskTime.No, close) { on, _, _ -> date(on.toString()) }
		"move" -> ChoiceSheet(stringResource(R.string.ui_move), close) { leave ->
			PlaceChoices(state, null) { to, section -> leave { move(to, section) } }
		}
		"delete" -> {
			// Made once, so the question counts exactly what confirming sends.
			val payloads = remember { deletions(state, ids) }
			val count = payloads.size
			val below = namedBelow(payloads)
			val subtasks = subtaskCount(below)
			ConfirmEdit(if (below == 0) pluralStringResource(R.plurals.ui_delete_count, count, count)
				else pluralStringResource(R.plurals.ui_delete_count_with, count, count, subtasks), stringResource(R.string.text_delete), close) {
				close()
				model.act(message) { deleteAll(payloads); null }
			}
		}
	}
}

// One of the four actions, the icon above its name.
@Composable
private fun BarButton(icon: Int, name: Int, enabled: Boolean, tint: Color = Tokens.ink, click: () -> Unit) =
	Column(Modifier.widthIn(min = Tokens.s64).alpha(if (enabled) 1f else .4f).clip(RoundedCornerShape(Tokens.controlRadius))
		.clickable(enabled, role = Role.Button, onClick = click).heightIn(min = Tokens.s64).padding(horizontal = Tokens.s2),
		Arrangement.spacedBy(Tokens.s4, Alignment.CenterVertically), Alignment.CenterHorizontally) {
		Icon(painterResource(icon), null, Modifier.size(Tokens.s22), tint = tint)
		Text(stringResource(name), color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
	}

// A sheet with one choice to make. [leave] slides it out and then does what was chosen, once.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChoiceSheet(title: String, close: () -> Unit, content: @Composable ColumnScope.(leave: (() -> Unit) -> Unit) -> Unit) {
	val scope = rememberCoroutineScope()
	val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
	var closing by remember { mutableStateOf(false) }
	val leave: (() -> Unit) -> Unit = { then ->
		if (!closing) {
			closing = true
			scope.launch { sheet.hide() }.invokeOnCompletion {
				close()
				then()
			}
		}
	}
	ModalBottomSheet({ if (!closing) close() }, sheetState = sheet, shape = RoundedCornerShape(topStart = Tokens.sheetRadius, topEnd = Tokens.sheetRadius),
		containerColor = if (LocalDark.current) Tokens.surface else Tokens.bg, contentColor = Tokens.ink, dragHandle = {
			Box(Modifier.padding(vertical = Tokens.s10).size(Tokens.s24, Tokens.s4).background(Tokens.field, CircleShape))
		}) {
		Text(title, Modifier.padding(horizontal = Tokens.s16, vertical = Tokens.s8), style = MaterialTheme.typography.titleMedium)
		Column(Modifier.verticalScroll(rememberScrollState())) { content(leave) }
	}
}
