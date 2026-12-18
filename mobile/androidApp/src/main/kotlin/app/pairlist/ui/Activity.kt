package app.pairlist.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.*
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import app.pairlist.*
import app.pairlist.R
import app.pairlist.shared.*
import app.pairlist.shared.State
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.CancellationException
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toJavaLocalDate
import kotlinx.serialization.json.*

// The loaded events for the filters of the report. Until the server answers, and offline, the newest ones that came with the state stand in.
internal class Events(known: List<History>, private val query: (Long?) -> JsonObject) {
	var items by mutableStateOf(known)
		private set
	// Null until the server has answered.
	var more by mutableStateOf<Boolean?>(null)
		private set
	var loading by mutableStateOf(false)
		private set

	suspend fun load(older: Boolean = false) {
		if (older && loading) return
		if (older) loading = true
		try {
			val before = if (older) items.last().id else null
			val page = json.decodeFromJsonElement<List<History>>(Repo.online("activity", query(before)))
			val full = page.size == reportPage
			if (older) {
				// The list was replaced meanwhile, so this page no longer follows it.
				if (items.last().id != before) return
				items = items + page
				more = full
			} else {
				more = full && (more != false || !overlaps(page, items))
				items = newest(page, items)
			}
		} finally {
			if (older) loading = false
		}
	}
}

@Composable
internal fun rememberEvents(model: PairModel, state: State, offline: Boolean, message: (String) -> Unit): Events {
	val filter = model.report
	// Events of a project that is gone, or no longer shared, go with it.
	val projects = state.projects.map { it.id }
	LaunchedEffect(state.projects) { model.report = filter.valid(state) }
	val context = androidx.compose.ui.platform.LocalContext.current
	val today = model.today
	val events = remember(filter, projects, today) {
		val zone = TimeZone.currentSystemDefault()
		Events(state.history.filter { filter.matches(it, today, zone) }) { filter.query(today, zone, it) }
	}
	LaunchedEffect(events, state.history.firstOrNull()?.id, offline, model.pulls) {
		if (offline) return@LaunchedEffect
		try { events.load() }
		catch (e: CancellationException) { throw e }
		catch (e: Exception) { if (!isTemporary(e)) message(errorText(context, e.message ?: "Request failed")) }
	}
	return events
}

// One filter: its choice as a chip that opens the others. The first choice is "everything". The name is only read aloud.
@Composable
internal fun <T> Pick(selected: T, options: List<Pair<T, String>>, name: String = "", change: (T) -> Unit) {
	var expanded by remember { mutableStateOf(false) }
	Box {
		FilterChip(selected != options[0].first, { expanded = true }, modifier = Modifier.semantics { if (name.isNotEmpty()) stateDescription = name }, label = {
			Text(options.find { it.first == selected }?.second ?: options[0].second, Modifier.widthIn(max = Tokens.suggestions), maxLines = 1, overflow = TextOverflow.Ellipsis)
		}, trailingIcon = { Icon(painterResource(R.drawable.ic_chevron_right), null, Modifier.size(Tokens.s16).rotate(90f)) })
		DropdownMenu(expanded, { expanded = false }) {
			for ((value, name) in options) DropdownMenuItem({ Text(name) }, { expanded = false; change(value) },
				trailingIcon = { if (value == selected) Icon(painterResource(R.drawable.ic_check), null, Modifier.size(Tokens.s18)) })
		}
	}
}

@Composable
private fun ReportFilters(model: PairModel, state: State) {
	val filter = model.report
	val partners = state.projects.filter { it.shared }
		.flatMap { p -> p.people().map { it.id to it.name } }.distinctBy { it.first }.filter { it.first != state.me.id }
	Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = Tokens.s20, vertical = Tokens.s4), Arrangement.spacedBy(Tokens.s8)) {
		Pick(filter.kind, listOf("" to stringResource(R.string.ui_all_activity), "done" to stringResource(R.string.ui_completed_tasks),
			"create" to stringResource(R.string.ui_created_tasks), "edit" to stringResource(R.string.ui_edited_tasks),
			"reopen" to stringResource(R.string.ui_reopened_tasks), "delete" to stringResource(R.string.ui_deleted_tasks),
			"talk" to stringResource(R.string.comments_and_files))) { model.report = filter.copy(kind = it) }
		Pick(filter.p, listOf(null to stringResource(R.string.all_projects), 0L to stringResource(R.string.inbox)) + state.projects.map { it.id to it.name }) {
			model.report = filter.copy(p = it)
		}
		if (partners.isNotEmpty()) Pick(filter.who, listOf(null to stringResource(R.string.ui_everyone), state.me.id to stringResource(R.string.me)) + partners) {
			model.report = filter.copy(who = it)
		}
		Pick(filter.days, listOf(0 to stringResource(R.string.ui_any_time), 1 to stringResource(R.string.today), 7 to stringResource(R.string.ui_last_7_days),
			30 to stringResource(R.string.ui_last_30_days))) { model.report = filter.copy(days = it) }
	}
}

// The events grouped by day, below the filters.
internal fun LazyListScope.report(events: Events, model: PairModel, state: State, offline: Boolean, open: (Task) -> Unit, older: () -> Unit) {
	item(key = "filters") { ReportFilters(model, state) }
	if (events.items.isEmpty()) item(key = "empty") {
		// Nothing on the device says nothing about the server.
		if (events.more != null || offline) Empty(View.Activity)
	}
	val zone = ZoneId.systemDefault()
	val days = events.items.groupBy { Instant.ofEpochMilli(it.created).atZone(zone).toLocalDate() }.entries.toList()
	days.forEachIndexed { i, (day, list) ->
		// The last day may go on, so it shows no number yet.
		item(key = "day:$day") { DayHeader(day, model.today.toJavaLocalDate(), if (events.more == true && i == days.lastIndex) null else list.size) }
		items(list, key = { "event:${it.id}" }) { Event(it, state, open) }
	}
	if (events.more == true) item(key = "older") {
		TextButton(older, Modifier.padding(horizontal = Tokens.s8, vertical = Tokens.s8), enabled = !events.loading) { Text(stringResource(R.string.ui_load_more)) }
	}
}

@Composable
private fun DayHeader(day: LocalDate, today: LocalDate, count: Int?) {
	val locale = LocalConfiguration.current.locales[0]
	val near = when (day) {
		today -> stringResource(R.string.today)
		today.minusDays(1) -> stringResource(R.string.ui_yesterday)
		else -> null
	}
	val text = listOfNotNull(day.format(datePattern(locale, if (day.year == today.year) "dMMM" else "dMMMyyyy")), near, day.format(datePattern(locale, "EEEE")))
		.joinToString(" · ")
	Row(Modifier.fillMaxWidth().padding(start = Tokens.s20, end = Tokens.s20, top = Tokens.s24, bottom = Tokens.s8), Arrangement.spacedBy(Tokens.s8), Alignment.CenterVertically) {
		Text(text, style = MaterialTheme.typography.titleMedium)
		if (count != null) Text("$count", color = Tokens.muted, style = MaterialTheme.typography.bodyMedium)
	}
	HorizontalDivider(Modifier.padding(start = Tokens.s20), color = Tokens.line)
}

// The sentence around the task name, with the person first and the task where TITLE stands, and the icon on the avatar.
private const val TITLE = "\uE000"

@Composable
private fun sentence(action: String, who: String): Pair<String, Int> = when (action) {
	"create" -> stringResource(R.string.ui_activity_created, who, TITLE) to R.drawable.ic_plus
	"edit" -> stringResource(R.string.ui_activity_edited, who, TITLE) to R.drawable.ic_pencil
	"complete" -> stringResource(R.string.ui_activity_completed, who, TITLE) to R.drawable.ic_check
	"repeat" -> stringResource(R.string.ui_activity_completed, who, TITLE) to R.drawable.ic_repeat
	"delete" -> stringResource(R.string.ui_activity_deleted, who, TITLE) to R.drawable.ic_trash2
	"reopen" -> stringResource(R.string.ui_activity_reopened, who, TITLE) to R.drawable.ic_circle
	"comment" -> stringResource(R.string.ui_activity_commented, who, TITLE) to R.drawable.ic_message_circle
	"upload" -> stringResource(R.string.ui_activity_attached, who, TITLE) to R.drawable.ic_paperclip
	"removeFile" -> stringResource(R.string.ui_activity_removed_file, who, TITLE) to R.drawable.ic_paperclip
	else -> stringResource(R.string.ui_activity_removed_comment, who, TITLE) to R.drawable.ic_message_circle
}

@Composable
private fun Event(h: History, state: State, open: (Task) -> Unit) {
	val task = state.tasks.find { it.id == h.task }
	val own = h.u == state.me.id
	val (words, icon) = sentence(h.action, if (own) stringResource(R.string.ui_activity_you) else stringResource(R.string.ui_activity_actor, h.actor))
	val done = h.action == "complete" || h.action == "repeat"
	Row(Modifier.fillMaxWidth().clickable(enabled = task != null) { task?.let(open) }.padding(horizontal = Tokens.s20, vertical = Tokens.s10), Arrangement.spacedBy(Tokens.s14)) {
		Box(Modifier.size(Tokens.s36)) {
			Avatar(h.actor, own)
			Box(Modifier.align(Alignment.BottomEnd).size(Tokens.s20).background(Tokens.bg, CircleShape).padding(Tokens.s2)
				.background(if (done) Tokens.finished else if (h.action == "delete") Tokens.danger else Tokens.ink, CircleShape), contentAlignment = Alignment.Center) {
				Icon(painterResource(icon), null, Modifier.size(Tokens.s12), tint = Tokens.bg)
			}
		}
		Column(Modifier.weight(1f), Arrangement.spacedBy(Tokens.s2)) {
			Text(buildAnnotatedString {
				append(words.substringBefore(TITLE))
				withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(h.title) }
				append(words.substringAfter(TITLE))
			})
			Row(horizontalArrangement = Arrangement.spacedBy(Tokens.s8)) {
				Text(state.projects.find { it.id == h.p }?.name ?: stringResource(R.string.inbox), Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
					color = Tokens.muted, style = MaterialTheme.typography.bodySmall)
				Text(Instant.ofEpochMilli(h.created).atZone(ZoneId.systemDefault())
					.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(LocalConfiguration.current.locales[0])), color = Tokens.muted, style = MaterialTheme.typography.bodySmall)
			}
		}
	}
}
