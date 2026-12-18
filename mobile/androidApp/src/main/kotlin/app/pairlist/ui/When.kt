package app.pairlist.ui

import android.text.format.DateFormat
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import app.pairlist.R
import app.pairlist.dueAt
import app.pairlist.scheduled
import app.pairlist.shared.Mark
import app.pairlist.shared.Task
import app.pairlist.shared.parseTask
import java.time.*
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import kotlinx.coroutines.launch
import kotlinx.datetime.toKotlinLocalDateTime

// Whether the picker asks for a time besides the day.
internal enum class AskTime { No, Optional, Required }

private val clockText = Regex("""(\d{1,2})[:.,]?(\d{2})?\s*(?:([ap])\.?(?:m\.?)?)?""", RegexOption.IGNORE_CASE)

// A time from few keys: 9, 930, 18:45, 6:30 pm.
internal fun clock(text: String): LocalTime? {
	val (hours, minutes, half) = clockText.matchEntire(text.trim())?.destructured ?: return null
	val minute = minutes.ifEmpty { "0" }.toInt()
	var hour = hours.toInt()
	if (half.isNotEmpty()) {
		if (hour !in 1..12) return null
		hour = hour % 12 + if (half.equals("p", true)) 12 else 0
	}
	return if (hour < 24 && minute < 60) LocalTime.of(hour, minute) else null
}

// [whole] is false when a part of the text was not understood.
internal class Typed(val day: LocalDate, val time: LocalTime?, val marks: List<Mark>, val whole: Boolean, val again: Again?)

// "Tomorrow 8am" as in a title. Null when there is no single day in it. [repeats] also reads "every Monday".
internal fun typedWhen(text: String, now: LocalDateTime, repeats: Boolean = false): Typed? {
	val found = parseTask(text, emptyList(), now.toKotlinLocalDateTime(), emptyList(), 0, lang = java.util.Locale.getDefault().language)
	if (found.invalid || found.due.isEmpty() || (found.repeat.isNotEmpty() && !repeats)) return null
	val day = runCatching { LocalDate.parse(found.due) }.getOrNull() ?: return null
	return Typed(day, found.alarm.substringAfter("T", "").ifEmpty { null }?.let(LocalTime::parse), found.marks.filter { it.kind == "when" },
		found.title.isEmpty() && found.marks.all { it.kind == "when" },
		if (found.repeat.isEmpty()) null else Again(found.repeat, found.interval, if (found.fromDone) 1 else 0, found.until))
}

// The picked day and time. Without a time, a reminder on the old due day goes, because the picker showed it and it was taken out there.
internal fun Task.dated(day: LocalDate, time: LocalTime?, zone: ZoneId): Task =
	if (time != null) copy(due = day.toString(), alarm = day.atTime(time).atZone(zone).toInstant().toEpochMilli(), zone = zone.id)
	else copy(due = day.toString(), alarm = if (dueAt(this, zone) == null) alarm else 0)

internal fun dayOr(value: String, other: LocalDate): LocalDate = runCatching { LocalDate.parse(value) }.getOrDefault(other)

// A hundred years in both directions.
private const val months = 2400

@Composable
internal fun Pill(name: String, chosen: Boolean, enabled: Boolean = true, click: () -> Unit) =
	Box(Modifier.alpha(if (enabled) 1f else .4f).clip(RoundedCornerShape(Tokens.s10)).background(if (chosen) Tokens.accent else fill())
		.clickable(enabled, role = Role.Button, onClick = click).semantics { selected = chosen }.heightIn(min = Tokens.s40).padding(horizontal = Tokens.s10),
		contentAlignment = Alignment.Center) {
		Text(name, color = if (chosen) Tokens.onAccent else Tokens.ink, maxLines = 1, style = MaterialTheme.typography.bodyMedium)
	}

@Composable
internal fun fill() = Tokens.ink.copy(alpha = .06f).compositeOver(if (LocalDark.current) Tokens.surface else Tokens.bg)

// Always six weeks, so nothing below moves from month to month.
@Composable
private fun Month(month: YearMonth, chosen: LocalDate, today: LocalDate, future: Boolean, pick: (LocalDate) -> Unit) {
	val locale = LocalConfiguration.current.locales[0]
	val start = month.atDay(1).let { it.minusDays(it.dayOfWeek.value - 1L) }
	Column {
		repeat(6) { week ->
			Row {
				repeat(7) { weekday ->
					val day = start.plusDays(week * 7L + weekday)
					val name = viewDate(day, locale)
					if (YearMonth.from(day) != month) Spacer(Modifier.weight(1f).height(Tokens.s42))
					else Box(Modifier.weight(1f).height(Tokens.s42), contentAlignment = Alignment.Center) {
						Box(Modifier.size(Tokens.s40).clip(CircleShape).background(if (day == chosen) Tokens.accent else Color.Transparent)
							.then(if (day == today) Modifier.border(Tokens.s1, Tokens.ink, CircleShape) else Modifier)
							.clickable(!future || day >= today, role = Role.Button) { pick(day) }
							.clearAndSetSemantics { contentDescription = name; selected = day == chosen }, contentAlignment = Alignment.Center) {
							Text(day.dayOfMonth.toString(), color = if (day == chosen) Tokens.onAccent else if (day < today) Tokens.muted else Tokens.ink,
								style = MaterialTheme.typography.labelLarge)
						}
					}
				}
			}
		}
	}
}

// The day, the time and the repetition of [task].
@Composable
internal fun DuePicker(task: Task, close: () -> Unit, change: (Task.() -> Task) -> Unit) {
	val zone = ZoneId.systemDefault()
	WhenPicker(stringResource(R.string.date), dayOr(task.due, LocalDate.now()), dueAt(task, zone)?.toLocalTime()?.truncatedTo(ChronoUnit.MINUTES),
		AskTime.Optional, close, if (task.done == 0) task.again() else null,
		if (task.due.isEmpty()) null else ({ change { scheduled(this, "", ZonedDateTime.now()) } })) { day, time, again ->
		change { dated(day, time, zone).let { if (again == null) it else it.repeated(again) } }
	}
}

// Day and time on one sheet. What is typed wins over what was tapped, until the next tap.
// With [again] it also asks for the repetition, with [clear] it offers to have no date.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WhenPicker(title: String, start: LocalDate, startTime: LocalTime?, ask: AskTime, close: () -> Unit,
	again: Again? = null, clear: (() -> Unit)? = null, pick: (LocalDate, LocalTime?, Again?) -> Unit) {
	val context = LocalContext.current
	val locale = LocalConfiguration.current.locales[0]
	val scope = rememberCoroutineScope()
	val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
	var now by remember { mutableStateOf(LocalDateTime.now()) }
	val today = now.toLocalDate()
	var tappedDay by remember { mutableStateOf(start) }
	var tappedTime by remember { mutableStateOf(startTime) }
	var tappedAgain by remember { mutableStateOf(again) }
	var custom by remember { mutableStateOf(false) }
	var text by remember { mutableStateOf("") }
	// The digits while the time field has the focus.
	var digits by remember { mutableStateOf<String?>(null) }
	var closing by remember { mutableStateOf(false) }

	val typed = remember(text, today) { typedWhen(text, LocalDateTime.now(), again != null) }
	val day = typed?.day ?: tappedDay
	// Digits count at once, but replace the time before only when the field is left with a whole time.
	val time = if (ask == AskTime.No) null else digits?.let(::clock) ?: typed?.time ?: tappedTime
	val repeats = typed?.again ?: tappedAgain
	fun choose(on: LocalDate = day, at: LocalTime? = time, every: Again? = repeats) {
		tappedDay = on
		tappedTime = at
		tappedAgain = every
		text = ""
		now = LocalDateTime.now()
	}
	fun leave(then: () -> Unit = {}) {
		if (closing) return
		closing = true
		scope.launch { sheet.hide() }.invokeOnCompletion {
			close()
			then()
		}
	}

	val clock24 = DateFormat.is24HourFormat(context)
	val pattern = remember(locale, clock24) { datePattern(locale, if (clock24) "Hm" else "hma") }
	val misread = !digits.isNullOrEmpty() && clock(digits.orEmpty()) == null
	val unclear = misread || (text.isNotBlank() && typed?.whole != true)
	fun passed() = time != null && day.atTime(time) <= now
	val past = passed()
	val missing = ask == AskTime.Required && time == null
	val ready = !unclear && !past && !missing

	ModalBottomSheet({ if (!closing) close() }, sheetState = sheet, shape = RoundedCornerShape(topStart = Tokens.sheetRadius, topEnd = Tokens.sheetRadius),
		containerColor = if (LocalDark.current) Tokens.surface else Tokens.bg, contentColor = Tokens.ink, dragHandle = {
			Box(Modifier.padding(top = Tokens.s10, bottom = Tokens.s4).size(Tokens.s24, Tokens.s4).background(Tokens.field, CircleShape))
		}) {
		if (custom && repeats != null) {
			CustomRepeat(repeats, day.toString(), { custom = false }) { every, on ->
				custom = false
				choose(on = LocalDate.parse(on), every = every)
			}
			return@ModalBottomSheet
		}
		// The sheet is its own window with its own focus.
		val focus = LocalFocusManager.current
		fun save() {
			// The time may have passed while the sheet was open.
			now = LocalDateTime.now()
			if (ready && !passed()) leave { pick(day, time, repeats) } else focus.clearFocus()
		}
		Row(Modifier.padding(start = Tokens.s8, end = Tokens.s18, bottom = Tokens.s8), verticalAlignment = Alignment.CenterVertically) {
			Glyph(R.drawable.ic_arrow_left, stringResource(R.string.back)) { leave() }
			Column(Modifier.weight(1f).padding(horizontal = Tokens.s8)) {
				Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
				// The choice in words, or what still keeps it from being saved.
				Text(when {
					unclear -> stringResource(R.string.ui_not_recognized)
					past -> stringResource(R.string.ui_is_in_the_past)
					missing -> shortDate(day.toString(), today) + " · " + stringResource(R.string.ui_choose_a_time)
					else -> shortDate(day.toString(), today) + (if (time == null) "" else ", " + time.format(pattern)) +
						if (repeats == null || repeats.repeat.isEmpty()) "" else " · " + againText(repeats, day.toString())
				}, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = if (past) Tokens.danger else Tokens.muted, maxLines = 2,
					overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
			}
			PairButton(::save, enabled = ready) { Text(stringResource(R.string.save)) }
		}
		Column(Modifier.verticalScroll(rememberScrollState()).padding(start = Tokens.s18, end = Tokens.s18, bottom = Tokens.s12)) {
			val body = MaterialTheme.typography.bodyLarge
			val hint = if (ask == AskTime.No) stringResource(R.string.ui_next_friday) else stringResource(R.string.ui_tomorrow_8am)
			BasicTextField(text, {
				text = it.take(100)
				now = LocalDateTime.now()
			}, Modifier.fillMaxWidth().semantics { contentDescription = hint }, singleLine = true,
				textStyle = body.copy(color = Tokens.ink), cursorBrush = SolidColor(Tokens.ink), visualTransformation = highlight(typed?.marks.orEmpty()),
				keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { save() })) { field ->
				Box(Modifier.clip(RoundedCornerShape(Tokens.controlRadius)).background(fill()).heightIn(min = Tokens.s48).padding(horizontal = Tokens.s14),
					contentAlignment = Alignment.CenterStart) {
					if (text.isEmpty()) Text(hint, color = Tokens.muted, style = body)
					field()
				}
			}
			Row(Modifier.padding(top = Tokens.s10).fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(Tokens.s6)) {
				@Composable fun day(name: String, on: LocalDate) = Pill(name, day == on) { choose(on = on) }
				day(stringResource(R.string.today), today)
				day(stringResource(R.string.tomorrow), today.plusDays(1))
				day(stringResource(R.string.ui_weekend), today.with(TemporalAdjusters.next(DayOfWeek.SATURDAY)))
				// Not last, where it would be out of sight.
				if (clear != null) Pill(stringResource(R.string.no_date), false) { leave(clear) }
				day(DayOfWeek.MONDAY.getDisplayName(TextStyle.FULL, locale), today.with(TemporalAdjusters.next(DayOfWeek.MONDAY)))
			}

			val first = YearMonth.from(today)
			fun page(of: LocalDate) = (months / 2 + ChronoUnit.MONTHS.between(first, YearMonth.from(of))).coerceIn(0, months - 1L).toInt()
			val pager = rememberPagerState(page(day)) { months }
			LaunchedEffect(day) { pager.animateScrollToPage(page(day)) }
			Row(Modifier.padding(top = Tokens.s8), verticalAlignment = Alignment.CenterVertically) {
				Text(first.plusMonths(pager.currentPage - months / 2L).format(DateTimeFormatter.ofPattern("LLLL yyyy", locale)), Modifier.weight(1f),
					style = MaterialTheme.typography.titleMedium)
				for ((step, name) in listOf(-1 to stringResource(R.string.ui_previous_month), 1 to stringResource(R.string.ui_next_month)))
					IconButton({ scope.launch { pager.animateScrollToPage((pager.targetPage + step).coerceIn(0, months - 1)) } }) {
						Icon(painterResource(R.drawable.ic_chevron_right), name, Modifier.size(Tokens.s20).rotate(if (step < 0) 180f else 0f), tint = Tokens.muted)
					}
			}
			Row(Modifier.clearAndSetSemantics {}) {
				for (weekday in DayOfWeek.entries) Text(weekday.getDisplayName(TextStyle.SHORT, locale).removeSuffix("."), Modifier.weight(1f),
					textAlign = TextAlign.Center, color = Tokens.muted, style = MaterialTheme.typography.labelSmall)
			}
			HorizontalPager(pager, Modifier.padding(top = Tokens.s4), pageSpacing = Tokens.s18) {
				Month(first.plusMonths(it - months / 2L), day, today, ask == AskTime.Required) { on -> choose(on = on) }
			}

			if (ask != AskTime.No) FlowRow(Modifier.padding(top = Tokens.s8).fillMaxWidth(), Arrangement.spacedBy(Tokens.s6), Arrangement.spacedBy(Tokens.s8),
				itemVerticalAlignment = Alignment.CenterVertically) {
				val label = stringResource(R.string.ui_time)
				Icon(painterResource(R.drawable.ic_alarm_clock), null, Modifier.size(Tokens.s20), tint = Tokens.muted)
				for (hour in listOf(9, 12, 18)) {
					val at = LocalTime.of(hour, 0)
					Pill(at.format(pattern), time == at, day.atTime(at) > now) {
						focus.clearFocus()
						choose(at = at)
					}
				}
				val style = MaterialTheme.typography.bodyMedium
				val shown = time?.format(pattern)
				Row(Modifier.clip(RoundedCornerShape(Tokens.s10)).background(fill()).heightIn(min = Tokens.s40), verticalAlignment = Alignment.CenterVertically) {
					val width = (if (clock24) Tokens.s56 else Tokens.s64 + Tokens.s16) * LocalDensity.current.fontScale.coerceAtLeast(1f)
					BasicTextField(digits ?: shown.orEmpty(), {
						digits = it.take(8)
						now = LocalDateTime.now()
					}, Modifier.width(width).onFocusChanged { state ->
						digits?.let(::clock)?.let { choose(at = it) }
						digits = if (state.isFocused) "" else null
					}.semantics { contentDescription = label }, singleLine = true, textStyle = style.copy(color = Tokens.ink, textAlign = TextAlign.Center),
						cursorBrush = SolidColor(Tokens.ink), keyboardOptions = KeyboardOptions(keyboardType = if (clock24) KeyboardType.Number else KeyboardType.Text,
							imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { if (!misread) focus.clearFocus() })) { field ->
						Box(Modifier.heightIn(min = Tokens.s40), contentAlignment = Alignment.Center) {
							if (digits?.isEmpty() ?: (shown == null)) Text(shown ?: "--:--", color = Tokens.muted, style = style)
							field()
						}
					}
					if (ask == AskTime.Optional && time != null) Icon(painterResource(R.drawable.ic_x), stringResource(R.string.ui_remove_time),
						Modifier.clip(CircleShape).clickable(role = Role.Button) {
							focus.clearFocus()
							choose(at = null)
						}.padding(Tokens.s8).size(Tokens.s18), tint = Tokens.muted)
				}
			}
			if (repeats != null) RepeatLine(repeats, day.toString(), {
				focus.clearFocus()
				custom = true
			}) { every, on ->
				focus.clearFocus()
				choose(on = LocalDate.parse(on), every = every)
			}
		}
	}
}
