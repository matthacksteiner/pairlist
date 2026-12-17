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
import kotlinx.datetime.toLocalDateTime
import kotlin.math.abs
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

// Port of public/input.js, in the same order and with the same names. The JS is the source of truth.
// Both are checked against phrases.txt, so a new phrase goes there first.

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
	// Last day of the repetition, or ""
	val until: String = "",
	// The title asks for no date at all.
	val noDate: Boolean = false,
)

// kind: "#", "/", "@", "p" or "when"
data class Mark(val start: Int, val end: Int, val kind: String)

// ---- Repetition rules. input.js explains how they are written.

private fun isoDay(d: LocalDate) = d.dayOfWeek.isoDayNumber

private fun monthLength(d: LocalDate) =
	LocalDate(d.year, d.month.number, 1).plus(1, DateTimeUnit.MONTH).plus(-1, DateTimeUnit.DAY).day

private fun workdays(d: LocalDate, until: Int) = (1..until).count { isoDay(LocalDate(d.year, d.month.number, it)) < 6 }

private fun fitsMonth(item: String, d: LocalDate): Boolean {
	val n = item.substringBefore("#").toInt()
	val kind = item.substringAfter("#", "")
	val length = monthLength(d)
	// A month without a 31st uses its last day.
	if (kind.isEmpty()) return d.day == if (n == -1) length else minOf(n, length)
	if (kind == "w") {
		if (isoDay(d) > 5) return false
		val all = workdays(d, length)
		return workdays(d, d.day) == if (n == -1) all else minOf(n, all)
	}
	if (isoDay(d) != kind.toInt()) return false
	return if (n == -1) d.day + 7 > length else (d.day + 6) / 7 == n
}

internal fun fits(rule: String, d: LocalDate): Boolean {
	val unit = rule.substringBefore(":")
	return rule.substringAfter(":").split(",").any {
		when (unit) {
			"weekly" -> isoDay(d) == it.toInt()
			"monthly" -> fitsMonth(it, d)
			else -> it.substringBefore("/").toInt() == d.month.number && fitsMonth(it.substringAfter("/"), d)
		}
	}
}

// ---- Vocabulary

// JS \s also covers these; Java's \s is ASCII only.
private const val SPACE = "\\s\\u00a0\\u1680\\u2000-\\u200a\\u2028\\u2029\\u202f\\u205f\\u3000\\ufeff"

// JS: no m flag, so $ is the very end; Java's $ would also match before a final line break.
private fun rx(pattern: String): Regex =
	Regex(pattern.replace("\\s", "[$SPACE]").replace("|$)", "|\\z)"), RegexOption.IGNORE_CASE)

private val spaceChar = Regex("[$SPACE]")
private fun isSpace(c: Char) = spaceChar.matches(c.toString())

private fun jsTrim(s: String): String = s.trim { isSpace(it) }

private fun several(item: String) = "$item(?:$AND$item)*"

private val WEEKDAY =
	"(?:(?:montag|dienstag|mittwoch|donnerstag|freitag|samstag|sonnabend|sonntag|" +
	"monday|tuesday|wednesday|thursday|friday|saturday|sunday)(?:['’]?s)?|" +
	"(?:mon?|di|mi|do|fri?|sat?|so|tues?|wed|thu|thurs?|sun)\\.?)"
private val FULL_MONTH =
	"(?:januar|january|jänner|februar|february|märz|maerz|march|april|mai|may|juni|june|" +
	"juli|july|august|september|oktober|october|november|dezember|december)"
private val MONTH = "(?:${FULL_MONTH}|(?:jan|jän|febr?|mär|mar|mrz|apr|jun|jul|aug|sept?|okt|oct|nov|dez|dec)\\.?)"
private val YEAR = "(?:19|20|21)\\d\\d"
private val COUNT =
	"(?:\\d{1,4}|ein(?:e[mnrs]?)?|zwei|drei|vierzehn|vier|fünf|sechs|sieben|acht|neun|zehn|elf|zwölf|" +
	"an?|one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve)"
private val ORDINAL_WORD =
	"(?:(?:erste|zweite|dritte|vierte|fünfte|sechste|siebte|achte|neunte|zehnte|elfte|zwölfte)[mnrs]?|" +
	"(?:twenty[- ]|thirty[- ])?(?:first|second|third|fourth|fifth|sixth|seventh|eighth|ninth)|" +
	"tenth|eleventh|twelfth|thirteenth|fourteenth|fifteenth|sixteenth|seventeenth|eighteenth|" +
	"nineteenth|twentieth|thirtieth)"
private val TEEN = "(?:thir|four|fif|six|seven|eigh|nine)teen"
private val ORDINAL = "(?:\\d{1,2}(?:\\.|st|nd|rd|th)|${ORDINAL_WORD})"
private val DAY_NUMBER = "(?:${ORDINAL}|${TEEN}|\\d{1,2})"
private val LAST = "(?:letzte[mnrs]?|last)"
private val NEXT = "(?:nächste[mnrs]?|folgende[mnrs]?|next)"
private val WORKDAY = "(?:werktag(?:e[ns]?|s)?|work\\s?days?|week\\s?days?|(?:business|biz)\\s+days?)"
private val DAY = "(?:tag(?:e[ns]?|s)?|days?)"
private val THIS_MONTH = "(?:monats?|month)"
private val UNIT =
	"(?:min(?:uten?|utes?|s)?\\.?|stunden?|std\\.?|hours?|hrs?|${DAY}|${WORKDAY}|wochen?|weeks?|wks?|" +
	"monat(?:e[ns]?|s)?|months?|jahr(?:e[ns]?|s)?|years?|(?:quartal|vierteljahr)(?:e[ns]?|s)?|quarters?)"
private val EVERY = "(?:(?:(?:repeats?|wiederholen|an|on)\\s+)?(?:jede[mnrs]?|alle|immer(?:\\s+am)?|every|each|evr?)|repeats?)"
private val AND = "(?:\\s*,\\s*(?:(?:und|and)\\s+)?|\\s*[&+]\\s*|\\s+(?:und|and)\\s+)"
private val PART =
	"(?:morgens|früh|vormittags?|mittags?|nachmittags?|abends?|nachts?|vorm\\.|nachm\\.|" +
	"morning|early|noon|midday|afternoon|evening|night)"
private val START = "(?:^|\\s)"
private val END = "[,;.]?(?=\\s|$)"
private val andRe = rx(AND)
private val everyRe = rx("^$EVERY\\s+")
private val workdayRe = rx(WORKDAY)

private val numbers = listOf(
	"thirteen" to 13, "fourteen" to 14, "fifteen" to 15, "sixteen" to 16, "seventeen" to 17, "eighteen" to 18,
	"nineteen" to 19, "twentieth" to 20, "thirtieth" to 30, "vierzehn" to 14, "zwölf" to 12, "twel" to 12,
	"elf" to 11, "eleven" to 11, "zehn" to 10, "ten" to 10, "neun" to 9, "nin" to 9, "acht" to 8, "eight" to 8,
	"sieb" to 7, "seven" to 7, "sech" to 6, "six" to 6, "fünf" to 5, "fif" to 5, "five" to 5, "vier" to 4,
	"four" to 4, "dri" to 3, "drei" to 3, "thi" to 3, "three" to 3, "zwei" to 2, "two" to 2, "second" to 2,
)

private fun number(word: String): Int {
	val digits = word.takeWhile { it.isDigit() }
	if (digits.isNotEmpty()) return digits.toInt()
	val w = word.lowercase()
	if (w.startsWith("twenty") || w.startsWith("thirty")) return (if (w[1] == 'w') 20 else 30) + number(w.drop(7))
	return numbers.firstOrNull { (start) -> w.startsWith(start) }?.second ?: 1
}

private val weekdayStarts = listOf("mo", "di", "mi", "do", "fr", "sa", "so")
private val weekdayStartsEn = listOf("mo", "tu", "we", "th", "fr", "sa", "su")

private fun weekday(word: String): Int {
	val w = word.lowercase()
	if (w.startsWith("sonna")) return 6
	val german = weekdayStarts.indexOf(w.take(2))
	return 1 + if (german >= 0) german else weekdayStartsEn.indexOf(w.take(2))
}

private val monthStarts = listOf(
	listOf("jan", "jän"), listOf("feb"), listOf("mar", "mär", "mrz", "mae"), listOf("apr"), listOf("mai", "may"),
	listOf("jun"), listOf("jul"), listOf("aug"), listOf("sep"), listOf("okt", "oct"), listOf("nov"), listOf("dez", "dec"),
)

private fun month(word: String) = 1 + monthStarts.indexOfFirst { word.lowercase().take(3) in it }

private val workdayStart = rx("^(?:wer|wor|week\\s?d|b)")

private fun unit(word: String): String {
	val w = word.lowercase()
	return when {
		w.startsWith("min") -> "minute"
		w[0] == 's' || w[0] == 'h' -> "hour"
		workdayStart.containsMatchIn(w) -> "workday"
		w[0] == 't' || w[0] == 'd' -> "day"
		w[0] == 'w' -> "week"
		w[0] == 'm' -> "month"
		w[0] == 'q' || w[0] == 'v' -> "quarter"
		else -> "year"
	}
}

private fun isTime(unit: String) = unit == "hour" || unit == "minute"

// ---- Dates

// Where a match stands in the title, see input.js.
private class Spot(
	val strong: Boolean = true,
	val tail: Boolean = true,
	val whole: Boolean = true,
	val before: String = "",
	val after: String = "",
	val beside: Boolean = false,
) {
	val loose get() = strong || tail
}

// Either a day, or an amount of a unit from now.
private data class Found(
	val day: LocalDate,
	val invalid: Boolean = false,
	val roll: Int = 0,
	val amount: Int = 0,
	val unit: String = "",
	val time: Time? = null,
)

private data class Time(val h: Int, val min: Int, val half: Char? = null, val every: Boolean = false)

private class Reader<T>(val search: Regex, val here: Regex? = null, val read: (List<String>, LocalDate, Spot) -> T?)

// JS Date overflows (31.02. -> 03.03.); the invalid check below relies on it.
private fun at(y: Int, m: Int, d: Int) =
	LocalDate(y, 1, 1).plus(m - 1, DateTimeUnit.MONTH).plus(d - 1, DateTimeUnit.DAY)

private fun plus(day: LocalDate, n: Int) = day.plus(n, DateTimeUnit.DAY)

// The 31st becomes the last day of a shorter month.
private fun plusMonths(day: LocalDate, n: Int) = day.plus(n, DateTimeUnit.MONTH)

private fun shift(from: LocalDate, n: Int, what: String): LocalDate {
	when (what) {
		"day" -> return plus(from, n)
		"week" -> return plus(from, 7 * n)
		"month" -> return plusMonths(from, n)
		"quarter" -> return plusMonths(from, 3 * n)
		"year" -> return plusMonths(from, 12 * n)
	}
	var day = from
	var left = abs(n)
	while (left > 0) {
		day = plus(day, if (n < 0) -1 else 1)
		if (isoDay(day) < 6) left--
	}
	return day
}

// The first day from [from] on that the rule names.
private fun first(rule: String, from: LocalDate): LocalDate {
	var day = from
	while (!fits(rule, day)) day = plus(day, 1)
	return day
}

private fun nextWeekday(day: LocalDate, n: Int) = plus(day, (n - isoDay(day) + 7) % 7)

private fun monthStart(m: Int, day: LocalDate): LocalDate {
	val start = at(day.year, m, 1)
	return if (start < day) at(day.year + 1, m, 1) else start
}

// Names a date. Without a year it is the next one. `invalid` marks the 31.02.
private fun exact(d: Int, m: Int, y: Int, day: LocalDate): Found {
	var found = at(if (y > 0) y else day.year, m, d)
	val invalid = found.month.number != m || found.day != d
	if (y == 0 && found < day) found = at(found.year + 1, found.month.number, found.day)
	return Found(found, invalid)
}

private fun fullYear(y: String) = if (y.isEmpty()) 0 else if (y.length == 2) 2000 + y.toInt() else y.toInt()

// Reads 5/3 as 5 March, but 12/24 as 24 December.
private fun slash(a: String, b: String, y: String, day: LocalDate): Found? {
	val swap = b.toInt() > 12
	val d = (if (swap) b else a).toInt()
	val m = (if (swap) a else b).toInt()
	return if (m > 12 || m == 0 || d == 0 || d > 31) null else exact(d, m, fullYear(y), day)
}

private fun dayOfMonth(n: Int, from: LocalDate): LocalDate {
	var day = from
	while (day.day != n) day = plus(day, 1)
	return day
}

// "3#1" for the third Monday, "3#w" for the third working day, "3" for the 3rd.
private fun monthday(n: Int, dayName: String = "", isWorkday: Boolean = false): String? = when {
	n == 0 || n > 31 -> null
	isWorkday -> if (n > 23) null else "$n#w"
	dayName.isEmpty() -> n.toString()
	else -> if (n > 5) null else "${if (n == 5) -1 else n}#${weekday(dayName)}"
}

private val person = Regex("^[$SPACE]+\\p{Lu}")
private val plainWord = rx("^(?:do|so|sun)\\.?$")
private val afterTo = rx("(?:^|\\s)to\\s*$")

// "Do", "So" and "sun" are also plain words, so they need a hint.
private fun isWeekday(word: String, c: Spot): Boolean {
	// "Fr. Müller" is a person.
	if (word.equals("fr.", ignoreCase = true) && person.containsMatchIn(c.after)) return false
	if (!plainWord.matches(word) || c.strong || c.whole || c.beside) return true
	return word[0] in 'A'..'Z' && (word.endsWith(".") || (c.tail && !afterTo.containsMatchIn(c.before)))
}

private val WITH_WEEKDAY = "(?:${WEEKDAY}\\s*,?\\s+(?:(?:der|den|dem|the)\\s+)?)?"
private val OF = "(?:im|in|of|des)"
private val THE = "(?:(?:the|der|den|dem|this|diese[mnrs]?|kommende[mnrs]?)\\s+)?"
private val ON = "(?:am|on|ab|from|bis(?:\\s+zum)?|zum|by|until|due(?:\\s+(?:by|on))?|fällig(?:\\s+(?:bis(?:\\s+zum)?|am))?)"
private fun date(body: String, read: (List<String>, LocalDate, Spot) -> Found?) = Reader(
	rx("$START(?:($ON)\\s+|at\\s+)?$THE$body$END"),
	// The same date right at the start, after words such as "until".
	rx("^()(?:(?:am|on|zum)\\s+)?$THE$body$END"),
	read,
)

private fun fixed(m: Int, d: Int) = { _: List<String>, day: LocalDate, _: Spot -> exact(d, m, 0, day) }

private val notToday = Regex("Heu|HEU|Tod|TOD")
private val notTomorrow = Regex("[MT](?:or|om|OR|OM)")
private val lowercaseMonth = Regex("may|march|mar")
private val unclearMonth = rx("may|march")
private val oneOfThem = rx("^(?:ein|an?$|one)")
private val forSomeone = rx("(?:^|\\s)(?:für|mit|von|bei|an|und|for|with|to|and)\\s*$")
private val given = rx("(?:^|\\s)(?:für|for|seit|since|während|during|von|of|pro|über|noch)\\s*$")
private fun isNumber(s: String) = s.isNotEmpty() && s.all { it.isDigit() }

// What the words mean, from the groups, today and the place of the match. null when they mean something else.
private val dates = listOf(
	// "Tod" and "Tom" are names and nouns, "tod" and "tom" short forms.
	date("(heute|heu|today|tod|toay|tdoay)") { g, day, _ -> if (notToday.matches(g[0])) null else Found(day) },
	date("(morgen|mor|tomorrow|tom|tmrw|tmr)") { g, day, _ -> if (notTomorrow.matches(g[0])) null else Found(plus(day, 1)) },
	date("(?:übermorgen|uebermorgen|day\\s+after\\s+tomorrow)") { _, day, _ -> Found(plus(day, 2)) },
	date("(?:nächsten\\s+tag|(?:next|other)\\s+day)") { _, day, c -> if (c.loose) Found(plus(day, 1)) else null },
	date("(?:gestern|yesterday)") { _, day, _ -> Found(plus(day, -1)) },
	date("(?:${NEXT}|kommende|coming)\\s+(?:woche|week)(?:\\s+(${WEEKDAY}))?") { g, day, _ ->
		Found(plus(day, 8 - isoDay(day) + if (g[0].isEmpty()) 0 else weekday(g[0]) - 1))
	},
	date("(${WEEKDAY})\\s+(?:(?:der|of)\\s+)?${NEXT}\\s+(?:woche|week)") { g, day, _ -> Found(plus(day, 7 - isoDay(day) + weekday(g[0]))) },
	date("(?:später\\s+(?:in\\s+dieser|diese)\\s+woche|later\\s+this\\s+week)") { _, day, _ -> Found(plus(day, 2)) },
	date("(?:nächste[mnrs]?|folgende[mnrs]?)\\s+monats?") { _, day, _ -> Found(at(day.year, day.month.number + 1, 1)) },
	date("next\\s+months?") { _, day, _ -> Found(plusMonths(day, 1)) },
	date("(?:nächste[mnrs]?|folgende[mnrs]?)\\s+jahr(?:es)?") { _, day, _ -> Found(at(day.year + 1, 1, 1)) },
	date("next\\s+year") { _, day, _ -> Found(plusMonths(day, 12)) },
	date("${NEXT}\\s+(?:quartal|vierteljahr|quarter)") { _, day, _ -> Found(plusMonths(day, 3)) },
	date("(${ORDINAL})\\s+(?:quartal|vierteljahr|quarter)") { g, day, _ ->
		val n = number(g[0])
		if (n > 4) null else Found(monthStart(n * 3 - 2, day))
	},
	date("(${NEXT}\\s+)?(?:wochenende|week\\s?end)") { g, day, _ ->
		Found(plus(nextWeekday(day, 6), if (g[0].isEmpty()) 0 else 7))
	},
	date("(${NEXT}\\s+)?(${several(WEEKDAY)})(?:\\s+(?:diese[rn]?\\s+woche|(?:of\\s+)?this\\s+week))?") { g, day, c ->
		val words = g[1].split(andRe)
		if (g[0].isEmpty() && words.size < 2 && !isWeekday(g[1], c)) null
		else Found(plus(words.minOf { nextWeekday(day, weekday(it)) }, if (g[0].isEmpty()) 0 else 7), roll = 7)
	},
	date("(?:(${ORDINAL})|${LAST})\\s+(?:(${WEEKDAY})|(${WORKDAY}))(?:\\s+${OF}\\s+(?:the\\s+)?(?:(${MONTH})|${THIS_MONTH}))?") { g, day, c ->
		val n = if (g[0].isEmpty()) -1 else number(g[0])
		val item = monthday(n, g[1], g[2].isNotEmpty())
		if (item == null || (g[1].isEmpty() && g[0].isEmpty() && g[3].isEmpty() && !c.loose)) null
		else Found(first(if (g[3].isEmpty()) "monthly:$item" else "yearly:${month(g[3])}/$item", day))
	},
	date("(${WEEKDAY})\\s+(${ORDINAL})\\s+(?:im|in)\\s+(${MONTH})") { g, day, _ ->
		monthday(number(g[1]), g[0])?.let { Found(first("yearly:${month(g[2])}/$it", day)) }
	},
	date("${LAST}\\s+(?:im|in|of)\\s+(${MONTH})") { g, day, c -> if (c.loose) Found(first("yearly:${month(g[0])}/-1", day)) else null },
	date("${LAST}\\s+(?:tag|day)(\\s+${OF}\\s+(?:the\\s+)?(?:(${MONTH})|(jahre?s|year)|${THIS_MONTH}))?") { g, day, c ->
		val m = if (g[1].isNotEmpty()) month(g[1]) else if (g[2].isNotEmpty()) 12 else 0
		if (g[0].isEmpty() && !c.loose) null else Found(first(if (m > 0) "yearly:$m/-1" else "monthly:-1", day))
	},
	date("monatsende") { _, day, _ -> Found(first("monthly:-1", day)) },
	date("(?:ende|end)\\s+(?:(?:des|of)\\s+(?:the\\s+)?)?(?:(${MONTH})|${THIS_MONTH})") { g, day, _ ->
		Found(first(if (g[0].isEmpty()) "monthly:-1" else "yearly:${month(g[0])}/-1", day))
	},
	date("(?:anfang|beginning|start)\\s+(?:of\\s+)?(${MONTH})") { g, day, _ -> Found(monthStart(month(g[0]), day)) },
	date("(?:mitte\\s+|mid(?:\\s|-))(?:of\\s+)?(${MONTH})") { g, day, _ -> exact(15, month(g[0]), 0, day) },
	date("${WITH_WEEKDAY}(\\d{1,2})\\.(\\d{1,2})(?:(\\.)(${YEAR}|\\d\\d)?)?") { g, day, c ->
		val d = g[0].toInt()
		val m = g[1].toInt()
		if (g[2].isEmpty() && (!c.loose || m > 12 || d > 31 || m == 0 || d == 0)) null
		else exact(d, m, fullYear(g[3]), day)
	},
	date("${WITH_WEEKDAY}(\\d{1,2})/(\\d{1,2})(?:/(${YEAR}|\\d\\d))?") { g, day, c ->
		if (g[2].isNotEmpty() || c.loose) slash(g[0], g[1], g[2], day) else null
	},
	date("(\\d{1,2})-(\\d{1,2})(?:-(${YEAR}))?") { g, day, c ->
		if (g[2].isNotEmpty() || c.strong || c.whole) slash(g[0], g[1], g[2], day) else null
	},
	date("(\\d{4})[-./](\\d{1,2})[-./](\\d{1,2})") { g, day, _ -> exact(g[2].toInt(), g[1].toInt(), g[0].toInt(), day) },
	date("${WITH_WEEKDAY}(${DAY_NUMBER})(?:\\s+(?:${OF}\\s+)?|[-/])(${MONTH})(?:,?\\s+(${YEAR}))?") { g, day, _ ->
		exact(number(g[0]), month(g[1]), fullYear(g[2]), day)
	},
	date("${WITH_WEEKDAY}(${MONTH})(?:\\s+(?:the\\s+)?|[-/])(${DAY_NUMBER})(?:,?\\s+(${YEAR}))?") { g, day, c ->
		if (lowercaseMonth.matches(g[0]) && isNumber(g[1]) && g[2].isEmpty() && !c.loose) null
		else exact(number(g[1]), month(g[0]), fullYear(g[2]), day)
	},
	date("(${YEAR})\\s+(?:(${ORDINAL}|\\d{1,2})\\s+(${MONTH})|(${MONTH})\\s+(${ORDINAL}|\\d{1,2}))") { g, day, _ ->
		exact(number(g[1].ifEmpty { g[4] }), month(g[2].ifEmpty { g[3] }), g[0].toInt(), day)
	},
	date("(${MONTH})\\s+(${YEAR})") { g, day, _ -> exact(1, month(g[0]), g[1].toInt(), day) },
	date("(${WEEKDAY}),?\\s+(?:(?:der|den|dem|the)\\s+)?(\\d{1,2})(?:\\.|st|nd|rd|th)") { g, day, _ ->
		val n = g[1].toInt()
		if (n == 0 || n > 31) null
		else {
			val found = dayOfMonth(n, day)
			// "Monday 3rd" is otherwise the third Monday.
			if (n > 5 || isoDay(found) == weekday(g[0])) Found(found)
			else Found(first("monthly:" + monthday(n, g[0]), day))
		}
	},
	date("(${ORDINAL})(?:\\s+${OF}\\s+(?:the\\s+)?${THIS_MONTH})?") { g, day, c ->
		val n = number(g[0])
		val word = !g[0][0].isDigit()
		if (n == 0 || n > 31 || !c.loose || (word && n < 11 && !(c.strong && c.tail))) null
		else Found(dayOfMonth(n, day))
	},
	date("the\\s+(\\d{1,2})") { g, day, c ->
		if (c.strong && c.tail && g[0].toInt() in 1..31) Found(dayOfMonth(g[0].toInt(), day)) else null
	},
	date("(?:${NEXT}|other)\\s+${WORKDAY}") { _, day, _ -> Found(shift(day, 1, "workday")) },
	date(WORKDAY) { _, day, c ->
		if (c.loose) Found(if (isoDay(day) < 6) day else nextWeekday(day, 1)) else null
	},
	date("(?:in\\s+\\+?|\\+\\s*)(?:(${COUNT})|(?:ein(?:em|er|en|igen)?\\s+paar|wenigen|einigen|(?:a\\s+)?few))\\s*(${UNIT}|mo)") { g, day, _ ->
		Found(day, amount = if (g[0].isEmpty()) 3 else number(g[0]), unit = unit(g[1]))
	},
	date("(?:in\\s+(?:den\\s+|the\\s+)?)?(?:nächsten?|next)\\s+(${COUNT})\\s*(${UNIT})") { g, day, _ ->
		Found(day, amount = number(g[0]), unit = unit(g[1]))
	},
	date("(?:wenige\\s+tage|(?:a\\s+)?few\\s+days)") { _, day, c -> if (c.loose) Found(plus(day, 3)) else null },
	date("(?:-(\\d{1,4})\\s*(${UNIT})|(${COUNT})\\s*(${UNIT})\\s+ago|vor\\s+(${COUNT})\\s*(${UNIT}))") { g, day, _ ->
		val what = unit(g[1].ifEmpty { g[3].ifEmpty { g[5] } })
		if (isTime(what)) null else Found(shift(day, -number(g[0].ifEmpty { g[2].ifEmpty { g[4] } }), what))
	},
	date("(${COUNT})\\s*(tage?|wochen?|monate?|jahre?|quartale?)") { g, day, c ->
		if (!c.tail || oneOfThem.containsMatchIn(g[0]) || given.containsMatchIn(c.before)) null
		else Found(shift(day, number(g[0]), unit(g[1])))
	},
	date("(${COUNT})\\s*(${UNIT})\\s+from\\s+now") { g, day, _ -> Found(day, amount = number(g[0]), unit = unit(g[1])) },
	date("halloween", fixed(10, 31)),
	date("(?:silvester|neujahrsabend|new\\s+year['’]?s?\\s+(?:eve|night))", fixed(12, 31)),
	date("(?:neujahr(?:stag)?|new\\s+year['’]?s?\\s+day)", fixed(1, 1)),
	date("(?:valentinstag|valentine['’]?s?(?:\\s+day)?)", fixed(2, 14)),
	// Also a first name.
	date("valentin") { g, day, c -> if (c.loose && !forSomeone.containsMatchIn(c.before)) fixed(2, 14)(g, day, c) else null },
	date("(?:tag\\s+der\\s+)?deutschen\\s+einheit", fixed(10, 3)),
	date("memorial\\s+day") { _, day, _ -> Found(first("yearly:5/-1#1", day)) },
	date("(?:im|in|of)\\s+(${MONTH})") { g, day, _ -> Found(monthStart(month(g[0]), day)) },
	date("(${FULL_MONTH})") { g, day, c ->
		if (unclearMonth.matches(g[0]) && !c.strong && !c.whole && !(c.tail && g[0][0] == 'M')) null
		else Found(monthStart(month(g[0]), day))
	},
	date("(?:irgendwann|eines\\s+tages|some\\s?day)") { _, day, _ -> Found(plusMonths(day, 2)) },
)
private val relative = rx(
	"$START(?:(?:in|bis)\\s+|\\+\\s*)?($COUNT)\\s*($UNIT)\\s+(vor|before|nach|after|ab|from)\\s+",
)

// ---- Repetitions

// `on` lists the days as in the stored rule, `skip` starts a week later, `start` and `until` limit it,
// `part` is a time of day. `shown` is stored in place of the rule.
private data class Rule(
	val repeat: String,
	val on: String = "",
	val interval: Int = 1,
	val skip: Boolean = false,
	val start: LocalDate? = null,
	val until: LocalDate? = null,
	val part: String = "",
	val fromDone: Boolean = false,
	val twice: Boolean = false,
	val shown: String = "",
)

private val SPEC = "(?:(?:${ORDINAL}|${LAST}|\\d{1,2})(?:\\s+(?:${WEEKDAY}|${WORKDAY}|${DAY}))?)"
private val SPECS = several(SPEC)
private val RANGE = "(?:${WEEKDAY}(?:\\s*[-–]\\s*${WEEKDAY}|\\s+(?:bis|to)\\s+${WEEKDAY})?|${WORKDAY}|wochenende|week\\s?ends?)"
private val RANGES = "${RANGE}(?:${AND}(?:${EVERY}\\s+)?${RANGE})*"
private val YEARLY_DATE = "(?:${SPEC}\\s+(?:${OF}\\s+)?${MONTH}|${MONTH}\\s+(?:the\\s+)?(?:${ORDINAL}|\\d{1,2})|\\d{1,2}\\.\\d{1,2}\\.?|\\d{1,2}/\\d{1,2})"
private val YEARLY = "(?:jährlich|jaehrlich|yearly|annually|recurring)"
private val SECOND = "(?:andere[mnrs]?|other)"
private val specParts = rx("($ORDINAL|$LAST|\\d{1,2})(?:\\s+(?:($WEEKDAY)|($WORKDAY)|($DAY)))?")
private val yearlyParts = rx(
	"($SPEC)\\s+(?:$OF\\s+)?($MONTH)|($MONTH)\\s+(?:the\\s+)?($ORDINAL|\\d{1,2})|(\\d{1,2})[./](\\d{1,2})",
)
private val lastRe = rx(LAST)
private val secondRe = rx(SECOND)

private fun rank(item: String) = item.substringBefore("#").toInt().let { if (it == -1) 99 else it }

// "1st, 3rd Monday" names the weekday once for both.
private fun monthdays(text: String): String? {
	var noun = listOf("", "")
	val items = mutableListOf<String>()
	for (m in specParts.findAll(text).toList().reversed()) {
		val g = m.groupValues
		if (g[2].isNotEmpty() || g[3].isNotEmpty() || g[4].isNotEmpty()) noun = g.subList(2, 4)
		val n = if (lastRe.matches(g[1])) -1 else number(g[1])
		items.add(monthday(n, noun[0], noun[1].isNotEmpty()) ?: return null)
	}
	return items.distinct().sortedBy(::rank).joinToString(",")
}

private fun yearlyDays(text: String): String? {
	val items = mutableListOf<String>()
	for (p in yearlyParts.findAll(text)) {
		val g = p.groupValues
		var m = if (g[6].isEmpty()) month(g[2].ifEmpty { g[3] }) else g[6].toInt()
		var on = (if (g[1].isNotEmpty()) monthdays(g[1]) else number(g[4].ifEmpty { g[5] }).toString()) ?: return null
		if (m > 12) {
			val day = m
			m = on.toInt()
			on = day.toString()
		}
		if (m !in 1..12 || rank(on) == 0 || (isNumber(on) && on.toInt() > 31)) return null
		items.add("$m/$on")
	}
	return items.joinToString(",")
}

private val rangeSign = rx("\\s*[-–]\\s*|\\s+(?:bis|to)\\s+")

private fun weekdays(text: String): String {
	val found = mutableSetOf<Int>()
	for (part in text.split(andRe)) {
		val word = part.replace(everyRe, "")
		if (workdayRe.matches(word)) found.addAll(1..5)
		else if (word.startsWith("wo", ignoreCase = true) || word.startsWith("week", ignoreCase = true)) found.add(6)
		else {
			val ends = word.split(rangeSign).map(::weekday)
			var n = ends[0]
			while (found.add(n) && ends.size > 1 && n != ends[1]) n = n % 7 + 1
		}
	}
	return found.sorted().joinToString(",")
}

private fun onDays(on: String) = if (on == "1,2,3,4,5") Rule("weekdays") else Rule("weekly", on)

private fun cycle(n: Int, what: String): Rule? = when (what) {
	"hour" -> Rule("hourly", interval = n)
	"day" -> Rule("daily", interval = n)
	"workday" -> Rule("weekdays", interval = n)
	"week" -> Rule("weekly", interval = n)
	"month" -> Rule("monthly", interval = n)
	"quarter" -> Rule("monthly", interval = 3 * n)
	"year" -> Rule("yearly", interval = n)
	else -> null
}

private fun times(word: String) = if (word.isEmpty()) 1 else if (secondRe.matches(word)) 2 else number(word)

private fun rule(body: String, read: (List<String>, LocalDate, Spot) -> Rule?) =
	Reader(rx("$START()$body(?:\\s+wiederholen)?$END"), read = read)

private fun named(body: String, found: Rule) =
	rule("(?:(?:repeats?|every|wiederholen)\\s+)?$body") { _, _, _ -> found }

private val zweite = rx("^zweite")
private val zweiteWord = rx("^zweite\\S*\\s")
private val plural = rx("$START\\S*(?:tags|wochs|abends|days)$")
private val range = rx("^$WEEKDAY(?:\\s*[-–]|\\s+(?:bis|to)\\s)")
private val onlyNumber = rx("(?:\\d+|$ORDINAL_WORD)")
private val nthDay = rx("$ORDINAL\\s+$DAY")

private val englishOrdinal = rx("(?:st|nd|rd|th)$")
private val repeatRules = listOf(
	rule("${EVERY}\\s+(?:(?:(${ORDINAL})|(${COUNT}))\\s*|(${SECOND})\\s+)?(${UNIT})") { g, _, _ ->
		val what = unit(g[3])
		val n = if (g[2].isNotEmpty()) 2 else times(g[0].ifEmpty { g[1] })
		// "Every 15th day" is a day of the month, "jeden 3. Tag" every three days.
		if (g[0].isNotEmpty() && what == "day" && (n == 1 || englishOrdinal.containsMatchIn(g[0]))) monthday(n)?.let { Rule("monthly", it) }
		// "Every 3rd working day" counts within the month, see below.
		else if (g[0].isNotEmpty() && what == "workday" && !zweite.containsMatchIn(g[0])) null
		else cycle(n, what)
	},
	named("(?:täglich|taeglich|daily|everyday)", Rule("daily")),
	named("(?:wöchentlich|woechentlich|weekly)", Rule("weekly")),
	named("(?:monatlich|monthly|einmal\\s+(?:im|pro)\\s+monat|once\\s+a\\s+month)", Rule("monthly")),
	named("(?:jährlich|jaehrlich|yearly|annually)", Rule("yearly")),
	named("(?:stündlich|stuendlich|hourly)", Rule("hourly")),
	named("(?:vierteljährlich|quarterly)", Rule("monthly", interval = 3)),
	named("halbjährlich", Rule("monthly", interval = 6)),
	named("bi(?:\\s|-)?daily", Rule("daily", interval = 2)),
	named("(?:bi(?:\\s|-)?weekly|fortnightly|every\\s+fortnight)", Rule("weekly", interval = 2)),
	named("bi(?:\\s|-)?monthly", Rule("monthly", interval = 2)),
	named("(?:zweimal\\s+(?:(?:im|pro)\\s+monat|monatlich)|twice\\s+a\\s+month)", Rule("daily", interval = 15)),
	named(
		"(?:zweimal\\s+(?:täglich|am\\s+tag|pro\\s+tag)|twice\\s+(?:a\\s+day|daily))",
		Rule("hourly", interval = 12, twice = true),
	),
	rule("(?:zweimal\\s+(?:wöchentlich|(?:in\\s+der|pro)\\s+woche)|twice\\s+(?:a\\s+week|weekly))") { _, day, _ ->
		Rule("weekly", listOf(isoDay(day), (isoDay(day) + 2) % 7 + 1).sorted().joinToString(","))
	},
	named("(?:werktags|wochentags|an\\s+(?:werk|wochen)tagen|(?:on\\s+)?(?:week|work)\\s?days|m-f)", Rule("weekdays")),
	named(
		"(?:(?:an\\s+)?${WORKDAY}\\s+(?:of\\s+)?${EVERY}\\s+${THIS_MONTH}|(?:monatlich|${EVERY}\\s+monat)\\s+an\\s+${WORKDAY})",
		Rule("weekdays"),
	),
	named("(?:on\\s+)?weekends", Rule("weekly", "6")),
	named("all\\s+weekend", Rule("weekly", "6,7")),
	rule("(${EVERY}\\s+)?(?:(${SECOND}|zweite[mnrs]?)\\s+|(${NEXT})\\s+)?(${RANGES})") { g, _, _ ->
		val later = g[1].isNotEmpty() || g[2].isNotEmpty()
		val often = g[3].split(andRe).all { plural.containsMatchIn(it) } || range.containsMatchIn(g[3])
		if (g[0].isEmpty() && (later || !often)) null
		else onDays(weekdays(g[3])).copy(interval = if (g[1].isEmpty()) 1 else 2, skip = later)
	},
	rule("(${RANGES})\\s+recurring") { g, _, _ -> onDays(weekdays(g[0])) },
	rule("${EVERY}\\s+(${WEEKDAY})\\s+(${ORDINAL})(?:\\s+(?:im|in|of)\\s+(${MONTH}))?") { g, _, _ ->
		monthday(number(g[1]), g[0])?.let {
			if (g[2].isEmpty()) Rule("monthly", it) else Rule("yearly", "${month(g[2])}/$it")
		}
	},
	rule("${EVERY}\\s+(${RANGES})\\s+(?:im|in|of)\\s+(${MONTH})") { g, day, _ ->
		val m = month(g[1])
		val start = if (m == day.month.number) day else monthStart(m, day)
		onDays(weekdays(g[0])).copy(start = start, until = first("monthly:-1", start))
	},
	rule("${EVERY}\\s+(${SPECS})(\\s+(?:(?:${OF}|of\\s+each)\\s+(?:the\\s+)?)?${THIS_MONTH})?") { g, _, c ->
		val single = g[1].isEmpty() && !andRe.containsMatchIn(g[0])
		// Only a number, as in "every 5 pages".
		if (single && onlyNumber.matches(g[0]) && !c.tail) null
		// "Every 3rd day" and "jeden zweiten Montag" are intervals.
		else if (single && (nthDay.matches(g[0]) || zweiteWord.containsMatchIn(g[0]))) null
		else monthdays(g[0])?.let { Rule("monthly", it) }
	},
	rule(
		"(?:${EVERY}\\s+(?:(${COUNT}|${ORDINAL}|${SECOND})\\s+)?(?:monate?|months?)|monatlich|monthly)\\s+(?:(?:immer\\s+)?am|on(?:\\s+the)?)\\s+(${SPECS})",
	) { g, _, _ -> monthdays(g[1])?.let { Rule("monthly", it, times(g[0])) } },
	rule(
		"(?:(?:am|on|the|on\\s+the)\\s+)?(${SPECS})\\s+(?:(?:of|eines|im|in)\\s+)?(?:${EVERY}\\s+${THIS_MONTH}|recurring)",
	) { g, _, _ -> monthdays(g[0])?.let { Rule("monthly", it) } },
	rule("(?:(?:am|on|the|on\\s+the)\\s+)?(${SPECS})\\s+(?:(?:of|am|im|in)\\s+)?${EVERY}\\s+(${MONTH})") { g, _, _ ->
		monthdays(g[0])?.let { on -> Rule("yearly", on.split(",").joinToString(",") { "${month(g[1])}/$it" }) }
	},
	named(
		"(?:${EVERY}\\s+monats(?:letzten|ende)|(?:am\\s+)?(?:ende|end\\s+of)\\s+(?:eines\\s+)?${EVERY}\\s+${THIS_MONTH})",
		Rule("monthly", "-1"),
	),
	rule(
		"(?:${EVERY}\\s+(?:(?:(${COUNT}|${ORDINAL}|${SECOND})\\s+)?(?:jahre?|years?)\\s+(?:(?:am|im|on|in)\\s+)?(?:the\\s+)?)?|(?:jährlich|jaehrlich|yearly|annually)\\s+(?:(?:am|im|on|in|ab)\\s+)?(?:the\\s+)?)(${several(YEARLY_DATE)})",
	) { g, _, _ -> yearlyDays(g[1])?.let { Rule("yearly", it, times(g[0])) } },
	rule("(${several(YEARLY_DATE)})\\s+${YEARLY}") { g, _, _ -> yearlyDays(g[0])?.let { Rule("yearly", it) } },
	rule("(${MONTH})\\s+${YEARLY}") { g, _, _ -> Rule("yearly", "${month(g[0])}/1") },
	rule("${EVERY}\\s+(${FULL_MONTH})") { g, _, _ -> Rule("yearly", "${month(g[0])}/1") },
	rule("${EVERY}\\s+(morgen|${PART})") { g, _, _ -> Rule("daily", part = g[0]) },
	rule("(?:nach|after)\\s+(${COUNT})\\s*(${UNIT})") { g, _, _ -> cycle(number(g[0]), unit(g[1]))?.copy(fromDone = true) },
)

// The rule as it is stored. Days that follow from the due date are left out.
private fun stored(repeat: String, on: String): String = when {
	on.length < 2 -> repeat
	repeat == "monthly" && Regex("-1#\\d").matches(on) -> "last"
	repeat == "monthly" && isNumber(on) && on.toInt() < 29 -> repeat
	repeat == "yearly" && Regex("\\d+/\\d+").matches(on) && on.substringAfter("/").toInt() < 29 -> repeat
	else -> "$repeat:$on"
}

private val SPAN = "\\s+(?:(?:die\\s+nächsten?|the\\s+next|the)\\s+)?(${COUNT})\\s*(${UNIT})${END}"
private val NAMED_DATE = "(?:(?:${ORDINAL}|\\d{1,2})\\s+${MONTH}|${MONTH}\\s+(?:${ORDINAL}|\\d{1,2}))"
private val from = rx(
	"$START(?:(?:und|and)\\s+)?(?:ab|vom|von|beginnend|beginning|starting|starts?|from)\\s+(?:(?:on|from|am|ab)\\s+)?",
)
private val untilRe = rx(
	"$START(?:(?:und|and|mit)\\s+)?(?:bis(?:\\s+zum)?|until|till|through|ending|ends?|stops?|endet|enddatum)\\s+(?:(?:on|am)\\s+)?",
)
private val forRe = rx("$START(?:(?:und|and)\\s+)?(?:für|for|during|während)$SPAN")
private val during = rx("$START(?:during|während)$SPAN")
// "From ... to ..." and "5 May to 10 May". "From" alone works with any date.
private val betweenRe = rx("$START(?:from\\s+|(?:vom\\s+)?(?=$NAMED_DATE\\s+(?:to|until|bis)\\s))")
private val to = rx("^\\s+(?:to|until|bis(?:\\s+zum)?)\\s+")
private val ending = rx("${START}ending\\s+")

// ---- Times

private val HOUR = "([01]?\\d|2[0-4])"
private val NOT_GERMAN_AM =
	"(?!\\s+(?:montag|dienstag|mittwoch|donnerstag|freitag|samstag|sonnabend|sonntag|mo|di|mi|do|fr|sa|so|" +
	"\\d{1,2}\\.|wochenende|anfang|ende|letzten|ersten|vormittag|mittag|nachmittag|abend)(?:\\s|\\.|$))"
// "Apr 11@12:30" has no space in front of the time.
private fun time(body: String, read: (List<String>) -> Time?) =
	Reader(rx("(?:^|\\s|(?<=\\d)(?=@))()(?:(?:starting|beginning|beginnend)\\s+)?$body$END"), read = { g, _, _ -> read(g) })

private val clock = rx("um|at|@")

private val timeRules = listOf(
	time(
		"(?:(${EVERY})\\s+)?(?:(um|at|@|ab|from|gegen|bis|by|until)\\s*)?${HOUR}(?:([:.h-])([0-5]\\d)m?|h)?" +
			"(?:\\s*(uhr|p\\.?\\s?m\\.?|(?<=\\d)a\\.?m\\.?|a\\.?\\s?m\\.?${NOT_GERMAN_AM}|o['’]?clock)|([ap]))?(?:\\s+sharp)?",
	) { g ->
		val named = g[5].isNotEmpty() || (g[6].isNotEmpty() && (g[1].isNotEmpty() || g[6].equals("p", ignoreCase = true)))
		when {
			g[6].isNotEmpty() && !named -> null
			g[3] == "-" && g[5].isEmpty() -> null
			!named && g[3] != ":" && !clock.matches(g[1]) -> null
			else -> Time(
				g[2].toInt(),
				g[4].ifEmpty { "0" }.toInt(),
				(g[5] + g[6]).firstOrNull()?.lowercaseChar()?.takeIf { it == 'a' || it == 'p' },
				g[0].isNotEmpty(),
			)
		}
	},
	time("(?:um|at|@)\\s*([01]\\d|2[0-3])([0-5]\\d)(?:\\s*uhr)?") { g -> Time(g[0].toInt(), g[1].toInt()) },
	time("(?:at\\s+half(?:\\s+past)?|half\\s+past)\\s+(1[0-2]|[1-9])") { g -> Time(g[0].toInt(), 30) },
	time("(?:at\\s+)?${HOUR}\\s+(fifteen|thirty|forty[- ]?five)") { g ->
		val word = g[1].lowercase()
		Time(g[0].toInt(), if (word.startsWith("fi")) 15 else if (word.startsWith("t")) 30 else 45)
	},
)

private val partRe = rx("$START(?:(am|in\\s+der|in\\s+the|at(?:\\s+the)?|gegen|this)\\s+)?($PART)$END")
private val clearPart = rx("morgens|.*(?:mittags|abends|nachts)")
private val partAtEnd = rx("^(?:früh|vorm|mitt|nach|abend)")
private val morning = rx("^(?:vorm|morg|morn|fr|ear)")
private val evening = rx("^(?:ab|ev)")
private val night = rx("^(?:nachts?$|ni)")
private val noon = rx("^(?:mi|no)")

private fun partHour(part: String) = when {
	morning.containsMatchIn(part) -> 9
	evening.containsMatchIn(part) -> 19
	night.containsMatchIn(part) -> 22
	else -> 12
}

// "8 in the evening" is 20:00.
private fun inPart(h: Int, part: String): Int {
	val usual = partHour(part)
	if (h < 1 || h > 11 || usual == 9) return h
	if (usual == 22) return if (h < 6) h else h + 12
	return if (noon.containsMatchIn(part) && h > 3) h else h + 12
}

private val noDateRe = rx(
	"$START(?:kein(?:e[ns]?)?\\s+(?:fälligkeits)?datum|keine\\s+frist|no\\s+(?:due\\s+)?date)$END",
)

private val markerToken = Regex("(?:^|[$SPACE])([#/])([^$SPACE]*)")
private val labelToken = Regex("(?:^|[$SPACE])@([\\p{L}\\p{M}\\d_-]+)")
private val priorityRe = rx("(?:^|\\s)p([1-4])(?=\\s|$)")
private val bangRe = rx("$START$EVERY!\\s")

private fun pad(n: Int) = n.toString().padStart(2, '0')

// JS getFullYear() is not padded.
private fun dateString(d: LocalDate) = "${d.year}-${pad(d.month.number)}-${pad(d.day)}"

// A match with its meaning. `size` leaves out the spaces around it.
private class Match<T>(val found: T, val start: Int, val length: Int, val size: Int)

// A date at a place in the text, with the end of its range.
private class Dated(val found: Found, val start: Int, val length: Int, val until: LocalDate? = null)

fun parseTask(
	raw: String,
	projects: List<Project>,
	now: LocalDateTime,
	sections: List<Section>,
	selectedProject: Long,
): Parsed {
	var text = jsTrim(raw)
	var unknown: String? = null
	var invalid = false
	val labels = mutableListOf<String>()
	val today = now.date

	val marks = mutableListOf<Mark>()
	// Where each character still in [text] stands in [raw], because every match is cut out of [text].
	val offset = raw.indexOfFirst { !isSpace(it) }.coerceAtLeast(0)
	val origin = MutableList(text.length) { it + offset }
	fun cut(start: Int, length: Int, kind: String = "when") {
		val first = origin[start]
		val last = origin[start + length - 1]
		// What was cut out before, such as the time in "every month at 14 on the 4th monday", keeps its own mark.
		val inside = marks.filter { it.start > first && it.end <= last }.sortedBy { it.start }
		var from = first
		for (next in inside + null) {
			val part = raw.substring(from, next?.start ?: (last + 1))
			val begin = from + part.indexOfFirst { !isSpace(it) }
			if (begin >= from) marks.add(Mark(begin, begin + jsTrim(part).length, kind))
			from = next?.end ?: from
		}
		text = text.substring(0, start) + " " + text.substring(start + length)
		origin.subList(start, start + length).clear()
		origin.add(start, first)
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
	val bang = bangRe.find(text)
	if (bang != null) {
		val end = bang.range.last + 1
		text = text.substring(0, end - 2) + " " + text.substring(end)
		origin.removeAt(end - 2)
	}

	// Whether a match stands next to something already recognized.
	fun beside(start: Int, end: Int): Boolean {
		fun open(a: Int, b: Int) = a <= b && raw.substring(a, b).all { it == ',' || isSpace(it) }
		return marks.any { it.kind == "when" && (open(it.end, start) || open(end, it.start)) }
	}

	fun place(m: MatchResult): Spot {
		val start = m.range.first
		val end = start + m.value.length
		val before = text.substring(0, start)
		val after = text.substring(end)
		val lead = if (isSpace(m.value[0])) 1 else 0
		return Spot(
			strong = m.groupValues[1].isNotEmpty(),
			tail = after.isBlank(),
			whole = after.isBlank() && before.isBlank(),
			before = before,
			after = after,
			beside = beside(origin[start + lead], origin[end - 1] + 1),
		)
	}

	// The longest match wins, so "last Monday of May" beats "Monday".
	fun <T : Any> longest(rules: List<Reader<T>>): Match<T>? {
		var best: Match<T>? = null
		for (rule in rules) {
			var m = rule.search.find(text)
			while (m != null) {
				val size = jsTrim(m.value).length
				if (size > (best?.size ?: 0)) {
					val found = rule.read(m.groupValues.drop(2), today, place(m))
					if (found != null) best = Match(found, m.range.first, m.value.length, size)
				}
				m = if (m.range.first < text.length) rule.search.find(text, m.range.first + 1) else null
			}
		}
		return best
	}

	// Turns "in 3 hours" or "in 3 months" into a date.
	fun resolve(found: Found): Found {
		if (found.unit.isEmpty()) return found
		if (!isTime(found.unit)) return Found(shift(found.day, found.amount, found.unit))
		val zone = TimeZone.currentSystemDefault()
		val span = if (found.unit == "hour") found.amount.hours else found.amount.minutes
		val then = (now.toInstant(zone) + span).toLocalDateTime(zone)
		return Found(then.date, time = Time(then.hour, then.minute))
	}

	// The date at the start of [rest] and its length.
	fun dateHere(rest: String, day: LocalDate): Pair<Found, Int>? {
		var best: Pair<Found, Int>? = null
		for (rule in dates) {
			val m = rule.here!!.find(rest) ?: continue
			if (m.value.length <= (best?.second ?: 0)) continue
			val found = rule.read(m.groupValues.drop(2), day, Spot()) ?: continue
			best = resolve(found) to m.value.length
		}
		return best
	}

	// A date after one of the words in [head], such as "until Friday".
	fun after(head: Regex, day: LocalDate): Dated? {
		for (m in head.findAll(text)) {
			val start = m.range.first
			val (found, length) = dateHere(text.substring(start + m.value.length), day) ?: continue
			return Dated(found, start, m.value.length + length)
		}
		return null
	}

	// A range such as "from 5 May to 10 May".
	fun between(head: Regex): Dated? {
		val begin = after(head, today) ?: return null
		val rest = text.substring(begin.start + begin.length)
		val word = to.find(rest)?.value ?: return begin
		val (last, length) = dateHere(rest.substring(word.length), begin.found.day) ?: return begin
		val found = begin.found.copy(invalid = begin.found.invalid || last.invalid)
		return Dated(found, begin.start, begin.length + word.length + length, last.day)
	}

	val clockTime = longest(timeRules)
	if (clockTime != null) cut(clockTime.start, clockTime.length)
	var time = clockTime?.found

	var rule: Rule? = null
	while (true) {
		val more = longest(repeatRules) ?: break
		val next = more.found
		if (rule == null) {
			cut(more.start, more.length)
			rule = next
			continue
		}
		// "Every Monday every 2 weeks" names the day and the interval, in any order.
		val (named, cycled) = if (next.on.isNotEmpty() && rule.on.isEmpty()) next to rule else rule to next
		if (cycled.on.isNotEmpty() || cycled.interval < 2) break
		cut(more.start, more.length)
		rule = named.copy(shown = if (cycled.repeat == named.repeat) "" else cycled.repeat, interval = cycled.interval)
		break
	}
	if (rule == null && time?.every == true) rule = Rule("daily")

	var start = rule?.start
	var until = rule?.until
	var roll = 1
	var dated = start != null
	if (start == null) {
		val begin = between(if (rule == null) betweenRe else from)
		if (begin != null && (rule != null || begin.until != null)) {
			cut(begin.start, begin.length)
			start = begin.found.day
			until = begin.until
			dated = true
			invalid = invalid || begin.found.invalid
		}
	}
	if (until == null) {
		val end = after(if (rule == null) ending else untilRe, start ?: today)
		val span = if (end == null) (if (rule == null) during else forRe).find(text) else null
		if (end != null) {
			cut(end.start, end.length)
			until = end.found.day
			invalid = invalid || end.found.invalid
		} else if (span != null && !isTime(unit(span.groupValues[2]))) {
			cut(span.range.first, span.value.length)
			until = shift(start ?: today, number(span.groupValues[1]), unit(span.groupValues[2]))
		}
	}
	// Without a rule, a range repeats every day.
	if (until != null && rule == null) rule = Rule("daily")
	var day = start ?: today

	val noDate = rule == null && take(noDateRe) != null
	if (start == null && !noDate) {
		var found = longest(dates)?.let { Dated(it.found, it.start, it.length) }
		val m = relative.find(text)
		val base = m?.let { dateHere(text.substring(it.range.last + 1).trimStart { c -> isSpace(c) }, today) }
		if (base != null && !isTime(unit(m.groupValues[2]))) {
			val word = m.groupValues[3].lowercase()
			val n = number(m.groupValues[1]) * (if (word == "vor" || word == "before") -1 else 1)
			val length = m.value.length + base.second
			if (length > (found?.length ?: 0))
				found = Dated(base.first.copy(day = shift(base.first.day, n, unit(m.groupValues[2]))), m.range.first, length)
		}
		if (found != null) {
			cut(found.start, found.length)
			val meant = resolve(found.found)
			day = meant.day
			roll = meant.roll
			dated = true
			invalid = invalid || meant.invalid
			time = time ?: meant.time
		}
	}

	var part = rule?.part ?: ""
	val partMatch = if (part.isEmpty() && !noDate) partRe.find(text) else null
	if (partMatch != null) {
		val where = place(partMatch)
		val word = partMatch.groupValues[2]
		// "12pm Mittag" already says which half of the day it is.
		val half = time?.half != null
		if (where.strong || clearPart.matches(word) ||
			(!half && (where.beside || (where.tail && partAtEnd.containsMatchIn(word))))
		) {
			cut(partMatch.range.first, partMatch.value.length)
			part = word
		}
	}
	if (time != null) {
		var h = time.h
		if (time.half != null) {
			invalid = invalid || h > 12 || h == 0
			h = h % 12 + (if (time.half == 'p') 12 else 0)
		} else if (part.isNotEmpty()) h = inPart(h, part)
		// Midnight still belongs to the day.
		if (h == 24) invalid = invalid || time.min > 0
		time = if (h == 24) Time(23, 59) else Time(h, time.min)
	} else if (part.isNotEmpty()) time = Time(partHour(part), 0)
	else if (rule?.shown?.ifEmpty { rule.repeat } == "hourly") {
		if (rule.twice) {
			// Twice a day means 8:00 and 20:00.
			time = Time(if (now.hour in 8..19) 20 else 8, 0)
		} else {
			val soon = resolve(Found(today, amount = rule.interval, unit = "hour"))
			time = soon.time
			if (!dated) day = soon.day
		}
	}

	var repeat = ""
	var interval = 1
	fun passed(d: LocalDate) = time?.let { LocalDateTime(d, LocalTime(it.h, it.min)) <= now } ?: false
	if (rule != null) {
		interval = rule.interval
		invalid = invalid || interval < 1 || interval > 365
		repeat = rule.shown.ifEmpty { stored(rule.repeat, rule.on) }
	}
	if (rule != null && rule.on.isNotEmpty()) {
		val named = rule.repeat + ":" + rule.on
		day = first(named, day)
		if (passed(day)) day = first(named, plus(day, 1))
		if (rule.skip && day != today) day = plus(day, 7)
	} else if (passed(day) && (roll > 0 || rule != null)) {
		day = when {
			!dated || roll > 0 || rule == null -> plus(day, maxOf(roll, 1))
			rule.repeat == "weekly" -> plus(day, 7)
			rule.repeat == "monthly" -> plusMonths(day, 1)
			rule.repeat == "yearly" -> plusMonths(day, 12)
			else -> plus(day, 1)
		}
	}
	if (repeat == "weekdays") while (isoDay(day) > 5) day = plus(day, 1)
	invalid = invalid || day.year > 9999 || (until != null && until < day)
	val due = if (!noDate && (time != null || rule != null || dated)) dateString(day) else ""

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
		alarm = if (due.isNotEmpty() && time != null) due + "T" + pad(time.h) + ":" + pad(time.min) else "",
		repeat = repeat,
		interval = interval,
		fromDone = bang != null || rule?.fromDone == true,
		priority = priority,
		section = section,
		labels = labels.distinct().joinToString(" "),
		invalid = invalid,
		marks = joined,
		until = if (due.isNotEmpty() && until != null) dateString(until) else "",
		noDate = noDate,
	)
}

/** Converts a parsed local alarm to an instant. Empty means no alarm. Malformed input throws. */
fun localAlarmMillis(alarm: String, zone: TimeZone): Long =
	if (alarm.isEmpty()) 0 else LocalDateTime.parse(alarm).toInstant(zone).toEpochMilliseconds()
