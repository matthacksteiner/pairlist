package app.pairlist.shared

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.number
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant

// Port of public/input.js. The JS is the source of truth, quirks included.

data class Parsed(
	val title: String,
	val project: Long?,
	val unknown: String?,
	val due: String,
	// "YYYY-MM-DDTHH:MM" in local time, or ""
	val alarm: String,
	val repeat: String,
	val interval: Int,
	val fromDone: Boolean,
	val priority: Int?,
	val section: String?,
	val labels: String,
	val invalid: Boolean,
	// Recognized parts as positions in the raw title, in order.
	val marks: List<Mark> = emptyList(),
)

// kind: "#", "/", "@", "p" or "when"
data class Mark(val start: Int, val end: Int, val kind: String)

private val days = listOf(
	"sonntag", "montag", "dienstag", "mittwoch", "donnerstag", "freitag", "samstag",
	"sunday", "monday", "tuesday", "wednesday", "thursday", "friday", "saturday",
)

// JS \s also covers these; Java's \s is ASCII only.
private const val SPACE = "\\s\\u00a0\\u1680\\u2000-\\u200a\\u2028\\u2029\\u202f\\u205f\\u3000\\ufeff"

// JS: no m flag, so $ is the very end; Java's $ would also match before a final line break.
private fun rx(pattern: String): Regex =
	Regex(pattern.replace("\\s", "[$SPACE]").replace("|$)", "|\\z)"), RegexOption.IGNORE_CASE)

private val spaceChar = Regex("[$SPACE]")
private fun isSpace(c: Char) = spaceChar.matches(c.toString())

private fun jsTrim(s: String): String = s.trim { isSpace(it) }

private val dayNames = days.joinToString("|")
private val markerToken = Regex("(?:^|[$SPACE])([#/])([^$SPACE]*)")
private val labelToken = Regex("(?:^|[$SPACE])@([\\p{L}\\p{M}\\d_-]+)")
private val priorityRe = rx("(?:^|\\s)p([1-4])(?=\\s|$)")
private val fromDoneRe = rx("(?:^|\\s)(jeden|jede|jedes|alle|every)!\\s")
private val cycleRe = rx(
	"(?:^|\\s)(?:alle|every|jeden)\\s+(\\d{1,3})\\s+" +
		"(werktage?|tage?|wochen?|monate?|jahre?|weekdays?|days?|weeks?|months?|years?)(?=\\s|$)",
)
private val lastRe = rx(
	"(?:^|\\s)(?:jeden letzten|every last) ($dayNames)" +
		"(?: im monat| of (?:the |every )?month)?(?=\\s|$)",
)
private val weekdaysCycle = Regex("^(werktag|weekday)", RegexOption.IGNORE_CASE)
private val rules = listOf(
	"weekdays" to rx("(?:^|\\s)(?:jeden werktag|werktags|wochentags|every weekday|weekdays)(?=\\s|$)"),
	"daily" to rx("(?:^|\\s)(?:täglich|taeglich|jeden tag|daily|every day)(?=\\s|$)"),
	"weekly" to rx("(?:^|\\s)(?:wöchentlich|jede woche|weekly|every week)(?=\\s|$)"),
	"monthly" to rx("(?:^|\\s)(?:monatlich|jeden monat|monthly|every month)(?=\\s|$)"),
	"yearly" to rx("(?:^|\\s)(?:jährlich|jedes jahr|yearly|every year)(?=\\s|$)"),
)
private val calendarRe = rx(
	"(?:^|\\s)(?:am |on )?(?:(\\d{1,2})\\.(\\d{1,2})\\.(\\d{4})?|(\\d{4})-(\\d{2})-(\\d{2}))(?=\\s|$)",
)
private val relRe = rx("(?:^|\\s)(heute|morgen|übermorgen|today|tomorrow|day after tomorrow)(?=\\s|$)")
private val tomorrowRe = Regex("^(morgen|tomorrow)$", RegexOption.IGNORE_CASE)
private val weekdayRe = rx("(?:^|\\s)(?:(jeden|every|am|on)\\s+)?($dayNames)(?=\\s|$)")
private val weekdayRepeatRe = Regex("^(jeden|every)$", RegexOption.IGNORE_CASE)
private val timeRe = rx(
	"(?:^|\\s)(?:(?:um|at)\\s+)?([01]?\\d|2[0-3])(?::([0-5]\\d)(?:\\s*(am|pm|uhr))?|\\s*(uhr|am|pm))(?=\\s|$)",
)
private val timeBareRe = rx("(?:^|\\s)(?:um|at)\\s+([01]?\\d|2[0-3])(?=\\s|$)")

private fun pad(n: Int) = n.toString().padStart(2, '0')

// JS getFullYear() is not padded.
private fun dateString(d: LocalDate) = "${d.year}-${pad(d.month.number)}-${pad(d.day)}"

// JS getDay(): Sunday = 0.
private fun jsDay(d: LocalDate) = d.dayOfWeek.isoDayNumber % 7

private fun isLeap(y: Int) = (y % 4 == 0 && y % 100 != 0) || y % 400 == 0

private fun lastOfMonth(d: LocalDate): LocalDate =
	LocalDate(d.year, d.month.number, 1).plus(1, DateTimeUnit.MONTH).plus(-1, DateTimeUnit.DAY)

fun parseTask(
	raw: String,
	projects: List<Project>,
	now: LocalDateTime,
	sections: List<Section>,
	selectedProject: Long,
): Parsed {
	var text = jsTrim(raw)
	var unknown: String? = null
	var repeat = ""
	var due = ""
	var alarm = ""
	var interval = 1
	var invalid = false
	val labels = mutableListOf<String>()
	var day = now.date

	val marks = mutableListOf<Mark>()
	// Where each character still in [text] stands in [raw], because every match is cut out of [text].
	val offset = raw.indexOfFirst { !isSpace(it) }.coerceAtLeast(0)
	val at = MutableList(text.length) { it + offset }
	fun cut(start: Int, length: Int, kind: String) {
		val lead = if (isSpace(text[start])) 1 else 0
		val first = at[start]
		marks.add(Mark(at[start + lead], at[start + length - 1] + 1, kind))
		text = text.substring(0, start) + " " + text.substring(start + length)
		at.subList(start, start + length).clear()
		at.add(start, first)
	}

	fun take(pattern: Regex, kind: String = "when"): MatchResult? {
		val m = pattern.find(text)
		if (m != null) cut(m.range.first, m.value.length, kind)
		return m
	}

	fun <T> marker(symbol: String, options: List<T>, nameOf: (T) -> String): T? {
		for (token in markerToken.findAll(text)) {
			if (token.groupValues[1] != symbol) continue
			val start = token.range.first + token.value.indexOf(symbol)
			val tail = text.substring(start + 1)
			val match = options
				.sortedByDescending { nameOf(it).length }
				.firstOrNull {
					val name = nameOf(it)
					tail.take(name.length).lowercase() == name.lowercase() &&
						(tail.length <= name.length || isSpace(tail[name.length]))
				}
			if (match == null) {
				if (symbol == "#" && unknown == null) unknown = token.groupValues[2]
				continue
			}
			cut(start, nameOf(match).length + 1, symbol)
			return match
		}
		return null
	}

	val project = marker("#", projects) { it.name }
	val sectionProject = project?.id ?: selectedProject
	val section = marker("/", sections.filter { it.p == sectionProject }) { it.name }?.name ?: ""
	while (true) labels.add("@" + (take(labelToken, "@") ?: break).groupValues[1])
	val priority = take(priorityRe, "p")?.groupValues?.get(1)?.toInt()
	val bang = fromDoneRe.find(text)
	val fromDone = bang != null
	if (bang != null) {
		val end = bang.range.last + 1
		text = text.substring(0, end - 2) + " " + text.substring(end)
		at.removeAt(end - 2)
	}
	val cycle = take(cycleRe)
	val last = take(lastRe)
	if (cycle != null) {
		interval = cycle.groupValues[1].toInt()
		val unit = cycle.groupValues[2]
		repeat = if (weekdaysCycle.containsMatchIn(unit)) {
			"weekdays"
		} else {
			when (unit[0].lowercaseChar()) {
				't', 'd' -> "daily"
				'w' -> "weekly"
				'm' -> "monthly"
				else -> "yearly"
			}
		}
		invalid = interval < 1 || interval > 365
	} else if (last != null) {
		repeat = "last"
	} else {
		for ((key, re) in rules) {
			if (take(re) != null) {
				repeat = key
				break
			}
		}
	}
	val calendar = take(calendarRe)
	val rel = if (calendar == null) take(relRe) else null
	val weekday = if (rel == null && calendar == null) take(weekdayRe) else null
	if (calendar != null) {
		val g = calendar.groups
		val d = (g[1] ?: g[6])!!.value.toInt()
		val m = (g[2] ?: g[5])!!.value.toInt() - 1
		val y = (g[3] ?: g[4])?.value?.toInt()
		// JS Date overflows (31.02. -> 03.03.); the invalid check below relies on it.
		day = LocalDate(y ?: now.year, 1, 1).plus(m, DateTimeUnit.MONTH).plus(d - 1, DateTimeUnit.DAY)
		if (y == null && day < now.date) {
			val ny = day.year + 1
			day = if (day.month.number == 2 && day.day == 29 && !isLeap(ny)) {
				LocalDate(ny, 3, 1)
			} else {
				LocalDate(ny, day.month.number, day.day)
			}
		}
		invalid = invalid || day.month.number - 1 != m || day.day != d
	}
	if (rel != null) {
		val word = rel.groupValues[1].lowercase()
		day = day.plus(
			when {
				word == "heute" || word == "today" -> 0
				tomorrowRe.matches(rel.groupValues[1]) -> 1
				else -> 2
			},
			DateTimeUnit.DAY,
		)
	}
	if (weekday != null) {
		val target = days.indexOf(weekday.groupValues[2].lowercase()) % 7
		day = day.plus((target - jsDay(day) + 7) % 7, DateTimeUnit.DAY)
		if (weekdayRepeatRe.matches(weekday.groupValues[1])) repeat = "weekly"
	}
	val time = take(timeRe) ?: take(timeBareRe)
	if (time != null) {
		var h = time.groupValues[1].toInt()
		// the bare "um 9" pattern has only one group
		val group = { i: Int -> if (i < time.groups.size) time.groups[i]?.value else null }
		val minute = group(2)?.toInt() ?: 0
		val suffix = (group(3) ?: group(4) ?: "").lowercase()
		if (suffix == "am" || suffix == "pm") {
			invalid = invalid || h > 12 || h == 0
			h = (h % 12) + (if (suffix == "pm") 12 else 0)
		}
		if (rel == null && calendar == null && LocalDateTime(day, LocalTime(h, minute)) <= now) {
			day = day.plus(if (weekday != null) 7 else 1, DateTimeUnit.DAY)
		}
		alarm = "T" + pad(h) + ":" + pad(minute)
	}
	if (last != null) {
		val start = day
		val wd = days.indexOf(last.groupValues[1].lowercase()) % 7
		while (true) {
			day = lastOfMonth(day)
			day = day.plus(-((jsDay(day) - wd + 7) % 7), DateTimeUnit.DAY)
			if (day >= start) break
			day = LocalDate(day.year, day.month.number, 1).plus(1, DateTimeUnit.MONTH)
		}
	}
	if (repeat == "weekdays") {
		while (jsDay(day) == 0 || jsDay(day) == 6) day = day.plus(1, DateTimeUnit.DAY)
	}
	if (time != null || rel != null || repeat.isNotEmpty() || weekday != null || calendar != null) {
		due = dateString(day)
	}
	// "morgen 8uhr" is found as a day and a time, but reads as one thing.
	val joined = mutableListOf<Mark>()
	for (mark in marks.sortedBy { it.start }) {
		val last = joined.lastOrNull()
		if (last?.kind == "when" && mark.kind == "when" && raw.substring(last.end, mark.start).all(::isSpace))
			joined[joined.lastIndex] = last.copy(end = mark.end)
		else joined.add(mark)
	}
	return Parsed(
		title = jsTrim(text).replace(Regex("[$SPACE]+"), " "),
		project = project?.id,
		unknown = unknown,
		due = due,
		alarm = if (alarm.isNotEmpty()) due + alarm else "",
		repeat = repeat,
		interval = interval,
		fromDone = fromDone,
		priority = priority,
		section = section,
		labels = labels.distinct().joinToString(" "),
		invalid = invalid,
		marks = joined,
	)
}

/** Converts a parsed local alarm to an instant. Empty means no alarm. Malformed input throws. */
fun localAlarmMillis(alarm: String, zone: TimeZone): Long =
	if (alarm.isEmpty()) 0 else LocalDateTime.parse(alarm).toInstant(zone).toEpochMilliseconds()
