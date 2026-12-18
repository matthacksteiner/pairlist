package app.pairlist.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import app.pairlist.R
import app.pairlist.shared.*
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

// How a task repeats, apart from its day.
internal data class Again(val repeat: String = "", val interval: Int = 1, val fromDone: Int = 0, val until: String = "")

internal fun Task.again() = Again(repeat, interval.coerceAtLeast(1), fromDone, until)
internal fun Task.repeated(again: Again) = copy(repeat = again.repeat, interval = again.interval, fromDone = again.fromDone, until = again.until)

@Composable
internal fun againText(again: Again, due: String) = repeatText(Task(0, due = due).repeated(again))

// "on the 3rd Thursday", like onText in public/repeat.js. Bare, it is only the day, for a heading that says "on" already.
internal fun onText(rule: String, due: String, locale: Locale, say: Say, bare: Boolean = false): String {
	val text = ruleText(named(rule, due), locale, say, dative = true)
	return if (bare) text else say(R.string.ui_rule_on, text)
}

// Rule, name and detail, like presets in public/repeat.js.
internal fun presets(due: String, locale: Locale, say: Say): List<Triple<String, String, String>> = listOf(
	Triple("daily", say(R.string.daily), ""),
	Triple("weekly", say(R.string.weekly), say(R.string.ui_rule_on_weekday, DayOfWeek.of(weekdayOf(due)).getDisplayName(TextStyle.FULL, locale))),
	Triple("weekdays", say(R.string.ui_weekdays_preset), say(R.string.ui_weekdays_range)),
	Triple("monthly", say(R.string.monthly), onText("monthly", due, locale, say)),
	Triple("yearly", say(R.string.yearly), onText("yearly", due, locale, say)),
)

// The line of the date picker. A suggestion counts at once and moves the day to the first one that fits.
@Composable
internal fun RepeatLine(again: Again, due: String, custom: () -> Unit, pick: (Again, String) -> Unit) {
	val locale = LocalConfiguration.current.locales[0]
	val say = rememberSay()
	val name = stringResource(R.string.text_repeat)
	val value = if (again.repeat.isEmpty()) "" else againText(again, due)
	var open by remember { mutableStateOf(false) }
	Box(Modifier.padding(top = Tokens.s8)) {
		Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(Tokens.s10)).clickable(role = Role.Button) { open = true }.heightIn(min = Tokens.s48)
			.clearAndSetSemantics { contentDescription = if (value.isEmpty()) name else "$name: $value" },
			Arrangement.spacedBy(Tokens.s10), Alignment.CenterVertically) {
			Icon(painterResource(R.drawable.ic_repeat), null, Modifier.size(Tokens.s20), tint = Tokens.muted)
			Text(value.ifEmpty { name }, Modifier.weight(1f), color = if (value.isEmpty()) Tokens.muted else Tokens.ink, maxLines = 2,
				overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
			Icon(painterResource(R.drawable.ic_chevron_right), null, Modifier.size(Tokens.s18), tint = Tokens.muted)
		}
		// In dark it has the color of the sheet, so it needs an edge.
		DropdownMenu(open, { open = false }, border = if (LocalDark.current) BorderStroke(Tokens.s1, Tokens.field) else null) {
			val offers = presets(due, locale, say)
			val simple = again.repeat.takeIf { again == Again(it) }
			@Composable fun item(name: String, detail: String, chosen: Boolean, click: () -> Unit) = DropdownMenuItem({
				Row(horizontalArrangement = Arrangement.spacedBy(Tokens.s6)) {
					Text(name)
					if (detail.isNotEmpty()) Text(detail, color = Tokens.muted)
				}
			}, {
				open = false
				click()
			}, Modifier.semantics { selected = chosen }, trailingIcon = if (!chosen) null else ({ Icon(painterResource(R.drawable.ic_check), null, Modifier.size(Tokens.s18)) }))
			item(stringResource(R.string.ui_never_repeat), "", again.repeat.isEmpty()) { pick(Again(), due) }
			for ((rule, title, detail) in offers) item(title, detail, simple == rule) {
				val (repeat, first) = settle(readRule(rule, 1, due)!!, due)
				pick(Again(repeat), first)
			}
			item(stringResource(R.string.ui_custom), "", again.repeat.isNotEmpty() && offers.none { it.first == simple }, custom)
		}
	}
}

@Composable
private fun Part(name: String, content: @Composable FlowRowScope.() -> Unit) {
	Text(name, Modifier.padding(top = Tokens.s14, bottom = Tokens.s6).semantics { heading() }, color = Tokens.muted, style = MaterialTheme.typography.labelMedium)
	FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(Tokens.s6), Arrangement.spacedBy(Tokens.s8), itemVerticalAlignment = Alignment.CenterVertically, content = content)
}

// Takes the place of the date picker until it is saved or left.
@Composable
internal fun CustomRepeat(again: Again, due: String, back: () -> Unit, save: (Again, String) -> Unit) {
	val locale = LocalConfiguration.current.locales[0]
	val say = rememberSay()
	val focus = LocalFocusManager.current
	val old = remember { readRule(again.repeat.ifEmpty { "weekly" }, again.interval, due) ?: Every("week", 1, listOf(weekdayOf(due))) }
	var unit by remember { mutableStateOf(old.unit) }
	var digits by remember { mutableStateOf(old.interval.toString()) }
	var days by remember { mutableStateOf(old.days.ifEmpty { listOf(weekdayOf(due)) }) }
	var on by remember { mutableStateOf(old.on) }
	var fromDone by remember { mutableIntStateOf(again.fromDone) }
	var until by remember { mutableStateOf(again.until) }
	var picking by remember { mutableStateOf(false) }

	val interval = digits.toIntOrNull()?.takeIf { it in 1..365 }
	val next = if (interval == null || (unit == "week" && days.isEmpty())) null else settle(Every(unit, interval, days, on), due)
	val early = next != null && until.isNotEmpty() && until < next.second
	val ready = next != null && !early
	BackHandler(onBack = back)
	Row(Modifier.padding(start = Tokens.s8, end = Tokens.s18, bottom = Tokens.s8), verticalAlignment = Alignment.CenterVertically) {
		Glyph(R.drawable.ic_arrow_left, stringResource(R.string.back), back)
		Column(Modifier.weight(1f).padding(horizontal = Tokens.s8)) {
			Text(stringResource(R.string.text_repeat), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
			Text(when {
				interval == null -> stringResource(R.string.ui_a_number_from_1_to_365)
				next == null -> stringResource(R.string.ui_choose_a_weekday)
				early -> stringResource(R.string.ui_ends_before_the_first_date)
				else -> againText(Again(next.first, interval, fromDone), next.second)
			}, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = if (early) Tokens.danger else Tokens.muted, maxLines = 2,
				overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
		}
		PairButton({ if (next != null && interval != null) save(Again(next.first, interval, fromDone, until), next.second) }, enabled = ready) { Text(stringResource(R.string.save)) }
	}
	Column(Modifier.verticalScroll(rememberScrollState()).padding(start = Tokens.s18, end = Tokens.s18, bottom = Tokens.s18)) {
		Part(stringResource(R.string.every)) {
			val style = MaterialTheme.typography.bodyLarge
			fun step(by: Int) { digits = ((interval ?: 1) + by).coerceIn(1, 365).toString() }
			Row(Modifier.clip(RoundedCornerShape(Tokens.s10)).background(fill()), verticalAlignment = Alignment.CenterVertically) {
				IconButton({ step(-1) }, enabled = (interval ?: 1) > 1) { Icon(painterResource(R.drawable.ic_minus), stringResource(R.string.ui_less), Modifier.size(Tokens.s18)) }
				val label = stringResource(R.string.interval)
				BasicTextField(digits, { if (it.length <= 3 && it.all { c -> c in '0'..'9' }) digits = it }, Modifier.width(Tokens.s48).semantics { contentDescription = label },
					singleLine = true, textStyle = style.copy(color = Tokens.ink, textAlign = TextAlign.Center), cursorBrush = SolidColor(Tokens.ink),
					keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
					keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }))
				IconButton({ step(1) }, enabled = (interval ?: 1) < 365) { Icon(painterResource(R.drawable.ic_plus), stringResource(R.string.more), Modifier.size(Tokens.s18)) }
			}
			// Without a number, the form of "2".
			val count = if (interval == 1) 1 else 2
			for ((id, name) in listOf(
				"hour" to R.plurals.ui_unit_hour, "day" to R.plurals.ui_unit_day, "weekday" to R.plurals.ui_unit_weekday,
				"week" to R.plurals.ui_unit_week, "month" to R.plurals.ui_unit_month, "year" to R.plurals.ui_unit_year,
			).map { (id, plural) -> id to pluralStringResource(plural, count) }) Pill(name, unit == id) {
				focus.clearFocus()
				unit = id
				on = if (id == old.unit) old.on else if (id == "month" || id == "year") id + "ly" else ""
			}
		}
		if (unit == "week") {
			Text(stringResource(R.string.ui_on), Modifier.padding(top = Tokens.s14, bottom = Tokens.s6), color = Tokens.muted, style = MaterialTheme.typography.labelMedium)
			Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
				for (day in DayOfWeek.entries) {
					val chosen = day.value in days
					val name = day.getDisplayName(TextStyle.FULL, locale)
					Box(Modifier.size(Tokens.s42).clip(CircleShape).background(if (chosen) Tokens.accent else fill())
						.toggleable(chosen, role = Role.Checkbox) { days = if (chosen) days - day.value else days + day.value }
						.clearAndSetSemantics { contentDescription = name },
						contentAlignment = Alignment.Center) {
						Text(day.getDisplayName(TextStyle.SHORT, locale).take(2), color = if (chosen) Tokens.onAccent else Tokens.ink, style = MaterialTheme.typography.labelLarge)
					}
				}
			}
		}
		val rules = if (unit == "month" || unit == "year") onChoices(unit, due, if (unit == old.unit) old.on else unit + "ly") else emptyList()
		if (rules.size > 1) Part(stringResource(R.string.ui_on)) {
			// The heading already says "on".
			for (rule in rules) Pill(onText(rule, due, locale, say, bare = true), on == rule) { on = rule }
		}
		Part(stringResource(R.string.ui_based_on)) {
			Pill(stringResource(R.string.ui_due), fromDone == 0) { fromDone = 0 }
			Pill(stringResource(R.string.ui_completion), fromDone != 0) { fromDone = 1 }
		}
		Part(stringResource(R.string.ui_ends)) {
			Pill(stringResource(R.string.ui_never), until.isEmpty()) { until = "" }
			Pill(if (until.isEmpty()) stringResource(R.string.ui_on_date) else mediumDate(until), until.isNotEmpty()) {
				focus.clearFocus()
				picking = true
			}
		}
	}
	if (picking) WhenPicker(stringResource(R.string.ui_end_date), dayOr(until.ifEmpty { next?.second ?: due }, LocalDate.now()), null, AskTime.No, { picking = false }) { day, _, _ ->
		until = day.toString()
	}
}
