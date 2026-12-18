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

// "am 3. Donnerstag", like onText in public/repeat.js.
internal fun onText(rule: String, due: String, locale: Locale): String {
	val text = ruleText(named(rule, due), locale)
	return if (locale.language == "de") "am " + text.replace("letzter", "letzten") else "on the $text"
}

// Rule, name and detail, like presets in public/repeat.js.
internal fun presets(due: String, locale: Locale): List<Triple<String, String, String>> {
	val de = locale.language == "de"
	return listOf(
		Triple("daily", if (de) "Täglich" else "Daily", ""),
		Triple("weekly", if (de) "Wöchentlich" else "Weekly", (if (de) "am " else "on ") + DayOfWeek.of(weekdayOf(due)).getDisplayName(TextStyle.FULL, locale)),
		Triple("weekdays", if (de) "Werktags" else "Weekdays", if (de) "(Mo–Fr)" else "(Mon–Fri)"),
		Triple("monthly", if (de) "Monatlich" else "Monthly", onText("monthly", due, locale)),
		Triple("yearly", if (de) "Jährlich" else "Yearly", onText("yearly", due, locale)),
	)
}

// The line of the date picker. A suggestion counts at once and moves the day to the first one that fits.
@Composable
internal fun RepeatLine(again: Again, due: String, custom: () -> Unit, pick: (Again, String) -> Unit) {
	val locale = LocalConfiguration.current.locales[0]
	val name = tr("Wiederholung", "Repeat")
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
			val offers = presets(due, locale)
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
			item(tr("Keine", "Never"), "", again.repeat.isEmpty()) { pick(Again(), due) }
			for ((rule, title, detail) in offers) item(title, detail, simple == rule) {
				val (repeat, first) = settle(readRule(rule, 1, due)!!, due)
				pick(Again(repeat), first)
			}
			item(tr("Benutzerdefiniert …", "Custom…"), "", again.repeat.isNotEmpty() && offers.none { it.first == simple }, custom)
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
			Text(tr("Wiederholung", "Repeat"), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
			Text(when {
				interval == null -> tr("Zahl von 1 bis 365", "A number from 1 to 365")
				next == null -> tr("Wochentag wählen", "Choose a weekday")
				early -> tr("Endet vor dem ersten Termin", "Ends before the first date")
				else -> againText(Again(next.first, interval, fromDone), next.second)
			}, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = if (early) Tokens.danger else Tokens.muted, maxLines = 2,
				overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
		}
		PairButton({ if (next != null && interval != null) save(Again(next.first, interval, fromDone, until), next.second) }, enabled = ready) { Text(tr("Speichern", "Save")) }
	}
	Column(Modifier.verticalScroll(rememberScrollState()).padding(start = Tokens.s18, end = Tokens.s18, bottom = Tokens.s18)) {
		Part(tr("Alle", "Every")) {
			val style = MaterialTheme.typography.bodyLarge
			fun step(by: Int) { digits = ((interval ?: 1) + by).coerceIn(1, 365).toString() }
			Row(Modifier.clip(RoundedCornerShape(Tokens.s10)).background(fill()), verticalAlignment = Alignment.CenterVertically) {
				IconButton({ step(-1) }, enabled = (interval ?: 1) > 1) { Icon(painterResource(R.drawable.ic_minus), tr("Weniger", "Less"), Modifier.size(Tokens.s18)) }
				val label = tr("Intervall", "Interval")
				BasicTextField(digits, { if (it.length <= 3 && it.all { c -> c in '0'..'9' }) digits = it }, Modifier.width(Tokens.s48).semantics { contentDescription = label },
					singleLine = true, textStyle = style.copy(color = Tokens.ink, textAlign = TextAlign.Center), cursorBrush = SolidColor(Tokens.ink),
					keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
					keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }))
				IconButton({ step(1) }, enabled = (interval ?: 1) < 365) { Icon(painterResource(R.drawable.ic_plus), tr("Mehr", "More"), Modifier.size(Tokens.s18)) }
			}
			val one = interval == 1
			for ((id, name) in listOf(
				"hour" to if (one) tr("Stunde", "hour") else tr("Stunden", "hours"), "day" to if (one) tr("Tag", "day") else tr("Tage", "days"),
				"weekday" to if (one) tr("Werktag", "weekday") else tr("Werktage", "weekdays"), "week" to if (one) tr("Woche", "week") else tr("Wochen", "weeks"),
				"month" to if (one) tr("Monat", "month") else tr("Monate", "months"), "year" to if (one) tr("Jahr", "year") else tr("Jahre", "years"),
			)) Pill(name, unit == id) {
				focus.clearFocus()
				unit = id
				on = if (id == old.unit) old.on else if (id == "month" || id == "year") id + "ly" else ""
			}
		}
		if (unit == "week") {
			Text(tr("Am", "On"), Modifier.padding(top = Tokens.s14, bottom = Tokens.s6), color = Tokens.muted, style = MaterialTheme.typography.labelMedium)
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
		if (rules.size > 1) Part(tr("Am", "On")) {
			// The heading already says "on".
			for (rule in rules) Pill(onText(rule, due, locale).removePrefix("am ").removePrefix("on the "), on == rule) { on = rule }
		}
		Part(tr("Basiert auf", "Based on")) {
			Pill(tr("Fälligkeit", "Due"), fromDone == 0) { fromDone = 0 }
			Pill(tr("Erledigung", "Completion"), fromDone != 0) { fromDone = 1 }
		}
		Part(tr("Endet", "Ends")) {
			Pill(tr("Nie", "Never"), until.isEmpty()) { until = "" }
			Pill(if (until.isEmpty()) tr("Am Datum …", "On date…") else mediumDate(until), until.isNotEmpty()) {
				focus.clearFocus()
				picking = true
			}
		}
	}
	if (picking) WhenPicker(tr("Enddatum", "End date"), dayOr(until.ifEmpty { next?.second ?: due }, LocalDate.now()), null, AskTime.No, { picking = false }) { day, _, _ ->
		until = day.toString()
	}
}
