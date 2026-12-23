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

private val spaces = Regex("[$SPACE]+")

// The same characters as SPACE. JS trim() takes them all as well.
private fun isSpace(c: Char) =
	c in '\u0009'..'\u000d' || c in '\u2000'..'\u200a' || c in " \u00a0\u1680\u2028\u2029\u202f\u205f\u3000\ufeff"

internal fun String.trimJs(): String = trim(::isSpace)

// ---- Words. input.js explains how they are written and why every language has its own.

private class Language(
	val days: List<String>,
	val dayShort: List<String>,
	val months: List<String>,
	val monthShort: List<String>,
	// How a number word starts, longer ones first.
	val numbers: List<Pair<String, Int>>,
	val units: Map<String, String>,
	val parts: Map<String, String>,
	val meanings: Map<String, String>,
	val holidays: List<Triple<String, Int, Int>> = emptyList(),
	// English words the language uses for something else, such as "mon", which is "my" in French.
	val instead: List<String> = emptyList(),
)

private val words = mapOf(
	"de" to Language(
		days = listOf("montag", "dienstag", "mittwoch", "donnerstag", "freitag", "samstag|sonnabend", "sonntag"),
		dayShort = listOf("mo", "di", "mi", "do", "fr", "sa", "so"),
		months = listOf("januar|jänner", "februar", "märz|maerz", "april", "mai", "juni", "juli", "august", "september", "oktober", "november", "dezember"),
		monthShort = listOf("jan|jän", "febr?", "mär|mrz", "apr", "", "jun", "jul", "aug", "sept?", "okt", "nov", "dez"),
		numbers = listOf("vierzehn" to 14, "zwölf" to 12, "elf" to 11, "zehn" to 10, "neun" to 9, "acht" to 8, "sieb" to 7, "sech" to 6, "fünf" to 5, "vier" to 4, "dri" to 3, "drei" to 3, "zwei" to 2),
		units = mapOf("minute" to "min(?:uten?)?\\.?", "hour" to "stunden?|std\\.?", "workday" to "werktag(?:e[ns]?|s)?", "day" to "tag(?:e[ns]?|s)?", "week" to "wochen?", "month" to "monat(?:e[ns]?|s)?", "year" to "jahr(?:e[ns]?|s)?", "quarter" to "(?:quartal|vierteljahr)(?:e[ns]?|s)?"),
		parts = mapOf("morning" to "morgens|früh|vormittags?|vorm\\.", "noon" to "mittags?", "afternoon" to "nachmittags?|nachm\\.", "evening" to "abends?", "night" to "nachts?"),
		holidays = listOf(Triple("silvester|neujahrsabend", 12, 31), Triple("neujahr(?:stag)?", 1, 1), Triple("valentinstag", 2, 14), Triple("(?:tag\\s+der\\s+)?deutschen\\s+einheit", 10, 3)),
		meanings = mapOf(
			"plainDays" to "do|so",
			"count" to "ein(?:e[mnrs]?)?|zwei|drei|vierzehn|vier|fünf|sechs|sieben|acht|neun|zehn|elf|zwölf",
			"ordinals" to "(?:erste|zweite|dritte|vierte|fünfte|sechste|siebte|achte|neunte|zehnte|elfte|zwölfte)[mnrs]?",
			"suffix" to "\\.",
			"last" to "letzte[mnrs]?",
			"next" to "nächste[mnrs]?|folgende[mnrs]?",
			"thisMonth" to "monats?",
			"dayWord" to "tag",
			"yearWord" to "jahre?s",
			"every" to "jede[mnrs]?|alle|immer(?:\\s+am)?",
			"everyLead" to "wiederholen|an",
			"again" to "wiederholen",
			"other" to "andere[mnrs]?",
			"secondEvery" to "zweite[mnrs]?",
			"and" to "und",
			"with" to "mit",
			"rangeTo" to "bis",
			"morningNoun" to "morgen",
			"partAt" to "am|in\\s+der|gegen",
			"partClear" to "morgens|vormittags|mittags|nachmittags|abends|nachts",
			"partTail" to "früh|vormittags?|vorm\\.|mittags?|nachmittags?|nachm\\.|abends?|nachts?",
			"today" to "heute|heu",
			"tomorrow" to "morgen|mor",
			"afterTomorrow" to "übermorgen|uebermorgen",
			"nextDay" to "nächsten\\s+tag",
			"yesterday" to "gestern",
			"nextWeek" to "(?:nächste[mnrs]?|folgende[mnrs]?|kommende)\\s+woche",
			"weekOf" to "der",
			"thisWeek" to "diese[rn]?\\s+woche",
			"laterThisWeek" to "später\\s+(?:in\\s+dieser|diese)\\s+woche",
			"nextMonthStart" to "(?:nächste[mnrs]?|folgende[mnrs]?)\\s+monats?",
			"nextYearStart" to "(?:nächste[mnrs]?|folgende[mnrs]?)\\s+jahr(?:es)?",
			"nextQuarter" to "(?:nächste[mnrs]?|folgende[mnrs]?)\\s+(?:quartal|vierteljahr)",
			"quarterWord" to "quartal|vierteljahr",
			"weekend" to "wochenende",
			"inMonth" to "im|in",
			"ofMonth" to "im|in",
			"of" to "im|in|des",
			"the" to "der|den|dem|diese[mnrs]?|kommende[mnrs]?",
			"on" to "am|ab|bis(?:\\s+zum)?|zum|fällig(?:\\s+(?:bis(?:\\s+zum)?|am))?",
			"onHere" to "am|zum",
			"dayArticle" to "der|den|dem",
			"monthEnd" to "monatsende",
			"endWord" to "ende",
			"partOf" to "des",
			"startWord" to "anfang",
			"midWord" to "mitte\\s+",
			"in" to "in",
			"few" to "ein(?:em|er|en|igen)?\\s+paar|wenigen|einigen",
			"nextN" to "(?:in\\s+(?:den\\s+)?)?nächsten?",
			"fewDays" to "wenige\\s+tage",
			"agoBefore" to "vor",
			"bareUnit" to "tage?|wochen?|monate?|jahre?|quartale?",
			"valentin" to "valentin",
			"someday" to "irgendwann|eines\\s+tages",
			"relative" to "vor|nach|ab",
			"before" to "vor",
			"daily" to "täglich|taeglich",
			"weekly" to "wöchentlich|woechentlich",
			"monthly" to "monatlich",
			"onceAMonth" to "einmal\\s+(?:im|pro)\\s+monat",
			"yearly" to "jährlich|jaehrlich",
			"hourly" to "stündlich|stuendlich",
			"quarterly" to "vierteljährlich",
			"halfYearly" to "halbjährlich",
			"twiceMonthly" to "zweimal\\s+(?:(?:im|pro)\\s+monat|monatlich)",
			"twiceDaily" to "zweimal\\s+(?:täglich|am\\s+tag|pro\\s+tag)",
			"twiceWeekly" to "zweimal\\s+(?:wöchentlich|(?:in\\s+der|pro)\\s+woche)",
			"onWorkdays" to "werktags|wochentags|an\\s+(?:werk|wochen)tagen",
			"onDays" to "an",
			"plural" to "tags|wochs|abends",
			"monthLast" to "monats(?:letzten|ende)",
			"onThe" to "(?:immer\\s+)?am",
			"ofEvery" to "eines|im|in|am",
			"onIn" to "am|im",
			"startsOn" to "ab",
			"after" to "nach",
			"fromWord" to "ab|vom|von|beginnend",
			"fromOn" to "am|ab",
			"fromThe" to "vom",
			"untilWord" to "bis(?:\\s+zum)?|endet|enddatum",
			"untilOn" to "am",
			"theNext" to "die\\s+nächsten?",
			"forWord" to "für|während",
			"during" to "während",
			"to" to "bis(?:\\s+zum)?",
			"clockAt" to "um",
			"clockNear" to "ab|gegen|bis",
			"oclock" to "uhr",
			"notAm" to "montag|dienstag|mittwoch|donnerstag|freitag|samstag|sonnabend|sonntag|mo|di|mi|do|fr|sa|so|\\d{1,2}\\.|wochenende|anfang|ende|letzten|ersten|vormittag|mittag|nachmittag|abend",
			"starting" to "beginnend",
			"noDate" to "kein(?:e[ns]?)?\\s+(?:fälligkeits)?datum|keine\\s+frist",
		),
	),
	"en" to Language(
		days = listOf("monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday"),
		dayShort = listOf("mon|mo", "tues|tue", "wed", "thurs|thur|thu", "fri|fr", "sat|sa", "sun"),
		months = listOf("january", "february", "march", "april", "may", "june", "july", "august", "september", "october", "november", "december"),
		monthShort = listOf("jan", "febr?", "mar", "apr", "", "jun", "jul", "aug", "sept?", "oct", "nov", "dec"),
		numbers = listOf("thirteen" to 13, "fourteen" to 14, "fifteen" to 15, "sixteen" to 16, "seventeen" to 17, "eighteen" to 18, "nineteen" to 19, "twentieth" to 20, "thirtieth" to 30, "twel" to 12, "eleven" to 11, "ten" to 10, "nin" to 9, "eight" to 8, "seven" to 7, "six" to 6, "fif" to 5, "five" to 5, "four" to 4, "thi" to 3, "three" to 3, "two" to 2, "second" to 2),
		units = mapOf("minute" to "min(?:utes?|s)?\\.?", "hour" to "hours?|hrs?", "workday" to "work\\s?days?|week\\s?days?|(?:business|biz)\\s+days?", "day" to "days?", "week" to "weeks?|wks?", "month" to "months?", "year" to "years?", "quarter" to "quarters?"),
		parts = mapOf("morning" to "morning|early", "noon" to "noon|midday", "afternoon" to "afternoon", "evening" to "evening", "night" to "night"),
		holidays = listOf(Triple("halloween", 10, 31), Triple("new\\s+year['’]?s?\\s+(?:eve|night)", 12, 31), Triple("new\\s+year['’]?s?\\s+day", 1, 1), Triple("valentine['’]?s?(?:\\s+day)?", 2, 14)),
		meanings = mapOf(
			"plainDays" to "sun",
			"count" to "an?|one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve",
			"ordinals" to "(?:twenty[- ]|thirty[- ])?(?:first|second|third|fourth|fifth|sixth|seventh|eighth|ninth)|tenth|eleventh|twelfth|thirteenth|fourteenth|fifteenth|sixteenth|seventeenth|eighteenth|nineteenth|twentieth|thirtieth",
			"teen" to "(?:thir|four|fif|six|seven|eigh|nine)teen",
			"suffix" to "st|nd|rd|th",
			"last" to "last",
			"next" to "next",
			"thisMonth" to "month",
			"dayWord" to "day",
			"yearWord" to "year",
			"every" to "every|each|evr?",
			"everyLead" to "repeats?|on",
			"other" to "other",
			"and" to "and",
			"rangeTo" to "to",
			"partAt" to "in\\s+the|at(?:\\s+the)?|this",
			"today" to "today|tod|toay|tdoay",
			"tomorrow" to "tomorrow|tom|tmrw|tmr",
			"afterTomorrow" to "day\\s+after\\s+tomorrow",
			"nextDay" to "(?:next|other)\\s+day",
			"yesterday" to "yesterday",
			"nextWeek" to "(?:next|coming)\\s+week",
			"weekOf" to "of",
			"thisWeek" to "(?:of\\s+)?this\\s+week",
			"laterThisWeek" to "later\\s+this\\s+week",
			"nextMonth" to "next\\s+months?",
			"nextYear" to "next\\s+year",
			"nextQuarter" to "next\\s+quarter",
			"quarterWord" to "quarter",
			"weekend" to "week\\s?end",
			"inMonth" to "in",
			"ofMonth" to "in|of",
			"of" to "in|of",
			"article" to "the",
			"the" to "the|this",
			"on" to "on|from|by|until|due|due\\s+(?:by|on)",
			"onHere" to "on",
			"dayArticle" to "the",
			"endWord" to "end",
			"partOf" to "of",
			"startWord" to "beginning|start",
			"midWord" to "mid(?:\\s|-)",
			"in" to "in",
			"few" to "(?:a\\s+)?few",
			"nextN" to "(?:in\\s+(?:the\\s+)?)?next",
			"fewDays" to "(?:a\\s+)?few\\s+days",
			"agoAfter" to "ago",
			"someday" to "some\\s?day",
			"relative" to "before|after|from",
			"before" to "before",
			"daily" to "daily|everyday",
			"weekly" to "weekly",
			"monthly" to "monthly",
			"onceAMonth" to "once\\s+a\\s+month",
			"yearly" to "yearly|annually",
			"hourly" to "hourly",
			"quarterly" to "quarterly",
			"twiceMonthly" to "twice\\s+a\\s+month",
			"twiceDaily" to "twice\\s+(?:a\\s+day|daily)",
			"twiceWeekly" to "twice\\s+(?:a\\s+week|weekly)",
			"onWorkdays" to "(?:on\\s+)?(?:week|work)\\s?days|m-f",
			"plural" to "days",
			"onThe" to "on|the|on\\s+the",
			"ofEvery" to "of|in",
			"onIn" to "on|in",
			"after" to "after",
			"fromWord" to "beginning|starting|starts?|from",
			"fromOn" to "on|from",
			"untilWord" to "until|till|through|ending|ends?|stops?",
			"untilOn" to "on",
			"theNext" to "the\\s+next|the",
			"forWord" to "for|during",
			"during" to "during",
			"to" to "to|until",
			"clockAt" to "at|@",
			"clockNear" to "from|by|until",
			"starting" to "starting|beginning",
			"noDate" to "no\\s+(?:due\\s+)?date",
		),
	),
	"fr" to Language(
		days = listOf("lundi", "mardi", "mercredi", "jeudi", "vendredi", "samedi", "dimanche"),
		dayShort = listOf("lun", "mar", "mer", "jeu", "ven", "sam", "dim"),
		months = listOf("janvier", "f[ée]vrier", "mars", "avril", "mai", "juin", "juillet", "ao[uû]t", "septembre", "octobre", "novembre", "d[ée]cembre"),
		monthShort = listOf("janv?", "f[ée]vr?", "", "avr", "", "", "juil", "", "sept?", "oct", "nov", "d[ée]c"),
		numbers = listOf("premi" to 1, "deu" to 2, "seco" to 2, "troi" to 3, "quat" to 4, "quinz" to 15, "cinq" to 5, "six" to 6, "sept" to 7, "huit" to 8, "neu" to 9, "dix" to 10, "onz" to 11, "douz" to 12),
		units = mapOf("minute" to "min(?:utes?)?\\.?", "hour" to "heures?|h", "workday" to "jours?\\s+ouvr(?:[ée]|able)s?", "day" to "jours?", "week" to "semaines?", "month" to "mois", "year" to "ann[ée]es?|ans?", "quarter" to "trimestres?"),
		parts = mapOf("morning" to "matin(?:s|[ée]e)?", "noon" to "midi", "afternoon" to "(?:l['’])?apr[eè]s[- ]midis?", "evening" to "soir(?:s|[ée]e)?", "night" to "nuits?"),
		instead = listOf("mon", "mar"),
		meanings = mapOf(
			"bareDays" to "mar|mer|jeu|sam|dim",
			"count" to "une?|deux|trois|quatre|cinq|six|sept|huit|neuf|dix|onze|douze|quinze",
			"ordinals" to "premi(?:er|[eè]re)|deuxi[eè]me|seconde?|troisi[eè]me|quatri[eè]me|cinqui[eè]me",
			"suffix" to "er|re|e|[eè]me",
			"last" to "derni(?:er|[eè]re)",
			"soonAfter" to "prochaine?",
			"thisMonth" to "mois",
			"dayWord" to "jour",
			"every" to "chaque|tou(?:te)?s\\s+les",
			"and" to "et",
			"rangeTo" to "au|à",
			"rangeFrom" to "du",
			"partAt" to "le|ce|cet|cette|du|dans\\s+la|en|à|vers",
			"today" to "aujourd['’]hui",
			"tomorrow" to "demain",
			"afterTomorrow" to "apr[eè]s[- ]demain",
			"nextDay" to "lendemain",
			"yesterday" to "hier",
			"nextWeek" to "semaine\\s+prochaine",
			"weekOf" to "de\\s+la",
			"thisWeek" to "(?:de\\s+)?cette\\s+semaine",
			"nextMonth" to "mois\\s+prochain",
			"nextYear" to "(?:l['’])?(?:ann[ée]e\\s+prochaine|an\\s+prochain)",
			"nextQuarter" to "trimestre\\s+prochain",
			"weekend" to "week[- ]?end",
			"ofMonth" to "en",
			"of" to "de|du",
			"article" to "le|la",
			"the" to "le|la|ce|cet|cette",
			"on" to "pour|avant|d['’]ici|jusqu['’](?:à|au)|d[èe]s",
			"dayArticle" to "le",
			"dayThe" to "le",
			"endWord" to "fin",
			"partOf" to "de|du",
			"startWord" to "d[ée]but",
			"midWord" to "mi-|mi\\s+",
			"in" to "dans|d['’]ici",
			"few" to "quelques",
			"agoBefore" to "il\\s+y\\s+a",
			"daily" to "quotidiennement",
			"weekly" to "hebdomadaire(?:ment)?",
			"monthly" to "mensuel(?:lement)?",
			"onceAMonth" to "une\\s+fois\\s+par\\s+mois",
			"yearly" to "annuel(?:lement)?",
			"onWorkdays" to "en\\s+semaine",
			"onThe" to "le",
			"ofEvery" to "de",
			"onIn" to "le",
			"after" to "apr[eè]s",
			"fromWord" to "à\\s+partir\\s+d[eu]|d[èe]s",
			"fromThe" to "du",
			"untilWord" to "jusqu['’](?:à|au)",
			"forWord" to "pendant",
			"during" to "pendant",
			"to" to "au|jusqu['’]au",
			"clockAt" to "à",
			"afterTime" to "avec|pour|chez|au|à|dans|en|le|la|les",
			"clockNear" to "vers|d[èe]s|avant|jusqu['’]à",
			"oclock" to "heures?",
			"hMark" to "h",
			"noDate" to "sans\\s+date",
		),
	),
	"es" to Language(
		days = listOf("lunes", "martes", "mi[ée]rcoles", "jueves", "viernes", "s[áa]bado", "domingo"),
		dayShort = listOf("lun", "mar", "mi[ée]", "jue", "vie", "s[áa]b", "dom"),
		months = listOf("enero", "febrero", "marzo", "abril", "mayo", "junio", "julio", "agosto", "septiembre|setiembre", "octubre", "noviembre", "diciembre"),
		monthShort = listOf("ene", "feb", "mar", "abr", "may", "jun", "jul", "ago", "sept?|set", "oct", "nov", "dic"),
		numbers = listOf("prim" to 1, "seg" to 2, "dos" to 2, "terc" to 3, "tres" to 3, "cuar" to 4, "cuat" to 4, "quinc" to 15, "quin" to 5, "cinc" to 5, "seis" to 6, "siet" to 7, "ocho" to 8, "nuev" to 9, "diez" to 10, "once" to 11, "doce" to 12),
		units = mapOf("minute" to "min(?:utos?)?\\.?", "hour" to "horas?|h", "workday" to "d[ií]as?\\s+(?:h[aá]bil(?:es)?|laborables?)", "day" to "d[ií]as?", "week" to "semanas?", "month" to "mes(?:es)?", "year" to "a[ñn]os?", "quarter" to "trimestres?"),
		parts = mapOf("morning" to "ma[ñn]anas?", "noon" to "mediod[ií]a", "afternoon" to "tardes?", "evening" to "noches?", "night" to "madrugadas?"),
		meanings = mapOf(
			"bareDays" to "mar|vie",
			"count" to "un[ao]?|dos|tres|cuatro|cinco|seis|siete|ocho|nueve|diez|once|doce|quince",
			"ordinals" to "primer[oa]?|segund[oa]|tercer[oa]?|cuart[oa]|quint[oa]",
			"suffix" to "º|ª|°",
			"last" to "[uú]ltim[oa]",
			"soon" to "pr[oó]xim[oa]",
			"soonAfter" to "pr[oó]xim[oa]|que\\s+viene",
			"thisMonth" to "mes",
			"dayWord" to "d[ií]a",
			"yearWord" to "a[ñn]o",
			"every" to "cada|tod[oa]s\\s+l[oa]s",
			"and" to "y",
			"rangeTo" to "a",
			"rangeFrom" to "de",
			"partAt" to "por\\s+la|de\\s+la|en\\s+la|a\\s+la|esta|al",
			"partBefore" to "la|esta|por|cada|toda",
			"today" to "hoy",
			"tomorrow" to "ma[ñn]ana",
			"afterTomorrow" to "pasado\\s+ma[ñn]ana",
			"nextDay" to "(?:al\\s+)?d[ií]a\\s+siguiente",
			"yesterday" to "ayer",
			"nextWeek" to "(?:la\\s+)?(?:pr[oó]xima\\s+semana|semana\\s+(?:pr[oó]xima|que\\s+viene))",
			"weekOf" to "de\\s+la",
			"thisWeek" to "(?:de\\s+)?esta\\s+semana",
			"nextMonth" to "pr[oó]ximo\\s+mes|mes\\s+(?:pr[oó]ximo|que\\s+viene)",
			"nextYear" to "pr[oó]ximo\\s+a[ñn]o|a[ñn]o\\s+(?:pr[oó]ximo|que\\s+viene)",
			"nextQuarter" to "pr[oó]ximo\\s+trimestre",
			"weekend" to "fin(?:es)?\\s+de\\s+semana|finde",
			"ofMonth" to "en",
			"of" to "de|del",
			"article" to "el|la",
			"the" to "el|este",
			"on" to "para|hasta|antes\\s+del?|desde",
			"dayArticle" to "el",
			"dayThe" to "el",
			"endWord" to "(?:a\\s+)?fin(?:al|ales)?",
			"partOf" to "de|del",
			"startWord" to "(?:a\\s+)?(?:principios|inicios?|comienzos?)",
			"midWord" to "(?:a\\s+)?mediados\\s+",
			"in" to "en|dentro\\s+de",
			"few" to "unos|unas|algunos|algunas|pocos|pocas",
			"agoBefore" to "hace",
			"daily" to "diariamente|a\\s+diario",
			"weekly" to "semanalmente",
			"monthly" to "mensualmente",
			"onceAMonth" to "una\\s+vez\\s+al\\s+mes",
			"yearly" to "anualmente",
			"onWorkdays" to "entre\\s+semana",
			"onThe" to "el",
			"ofEvery" to "de",
			"onIn" to "el",
			"after" to "despu[eé]s\\s+de",
			"fromWord" to "a\\s+partir\\s+del?|desde",
			"fromThe" to "del",
			"untilWord" to "hasta(?:\\s+el)?",
			"forWord" to "durante",
			"during" to "durante",
			"to" to "al|hasta\\s+el",
			"clockAt" to "a\\s+las?",
			"afterTime" to "con|para|en|al|de|el|la|los|las",
			"clockNear" to "hacia\\s+las?|desde\\s+las?|hasta\\s+las?|antes\\s+de\\s+las?",
			"oclock" to "horas?",
			"hMark" to "h",
			"noDate" to "sin\\s+fecha",
		),
	),
	"it" to Language(
		days = listOf("luned[iì]", "marted[iì]", "mercoled[iì]", "gioved[iì]", "venerd[iì]", "sabato", "domenica"),
		dayShort = listOf("lun", "mar", "mer", "gio", "ven", "sab", "dom"),
		months = listOf("gennaio", "febbraio", "marzo", "aprile", "maggio", "giugno", "luglio", "agosto", "settembre", "ottobre", "novembre", "dicembre"),
		monthShort = listOf("gen", "feb", "mar", "apr", "mag", "giu", "lug", "ago", "set", "ott", "nov", "dic"),
		numbers = listOf("prim" to 1, "sec" to 2, "due" to 2, "terz" to 3, "tre" to 3, "quat" to 4, "quar" to 4, "quind" to 15, "quin" to 5, "cinq" to 5, "sei" to 6, "sett" to 7, "ott" to 8, "nove" to 9, "diec" to 10, "undic" to 11, "dodic" to 12),
		units = mapOf("minute" to "min(?:uti|uto)?\\.?", "hour" to "or[ae]|h", "workday" to "giorn[oi]\\s+(?:lavorativ[oi]|feriali)", "day" to "giorn[oi]", "week" to "settiman[ae]", "month" to "mes[ei]", "year" to "ann[oi]", "quarter" to "trimestr[ei]"),
		parts = mapOf("morning" to "mattin[aoe]|stamattina|stamane|domattina", "noon" to "mezzogiorno", "afternoon" to "pomerigg(?:io|i)", "evening" to "ser[ae]|stasera", "night" to "nott[ei]|stanotte"),
		instead = listOf("due"),
		meanings = mapOf(
			"bareDays" to "mar",
			"count" to "un[oa]?|un['’]|due|tre|quattro|cinque|sei|sette|otto|nove|dieci|undici|dodici|quindici",
			"ordinals" to "prim[oa]|second[oa]|terz[oa]|quart[oa]|quint[oa]",
			"suffix" to "°|º|ª",
			"last" to "(?:l['’])?ultim[oa]",
			"soon" to "prossim[oa]",
			"soonAfter" to "prossim[oa]",
			"thisMonth" to "mese",
			"dayWord" to "giorno",
			"yearWord" to "anno",
			"every" to "ogni|tutt[ie]\\s+(?:i|gli|le)",
			"and" to "e|ed",
			"rangeTo" to "al?",
			"rangeFrom" to "dal?",
			"partAt" to "di|la|il|nel(?:la)?|a|questa|questo|verso",
			"partClear" to "stamattina|stamane|stasera|stanotte",
			"tomorrowPart" to "domattina",
			"today" to "oggi",
			"tomorrow" to "domani",
			"afterTomorrow" to "dopodomani",
			"nextDay" to "giorno\\s+dopo|l['’]indomani",
			"yesterday" to "ieri",
			"nextWeek" to "(?:la\\s+)?(?:prossima\\s+settimana|settimana\\s+prossima)",
			"weekOf" to "della",
			"thisWeek" to "(?:di\\s+)?questa\\s+settimana",
			"nextMonth" to "prossimo\\s+mese|mese\\s+prossimo",
			"nextYear" to "(?:l['’])?(?:prossimo\\s+anno|anno\\s+prossimo)",
			"nextQuarter" to "prossimo\\s+trimestre",
			"weekend" to "fine\\s+settimana|week[- ]?end",
			"ofMonth" to "in|a",
			"of" to "di|del",
			"article" to "il|la",
			"the" to "il|lo|questo|questa",
			"on" to "per|entro|prima\\s+di|fino\\s+al?",
			"dayArticle" to "il",
			"dayThe" to "il",
			"endWord" to "(?:a\\s+)?fine",
			"partOf" to "di|del",
			"startWord" to "(?:all['’])?inizio",
			"midWord" to "(?:a\\s+)?met[aà]\\s+",
			"in" to "tra|fra|entro",
			"few" to "qualche|pochi|poche",
			"agoAfter" to "fa",
			"daily" to "quotidianamente|giornalmente",
			"weekly" to "settimanalmente",
			"monthly" to "mensilmente",
			"onceAMonth" to "una\\s+volta\\s+al\\s+mese",
			"yearly" to "annualmente",
			"onWorkdays" to "nei\\s+giorni\\s+feriali",
			"onThe" to "il",
			"ofEvery" to "di",
			"onIn" to "il",
			"after" to "dopo",
			"fromWord" to "a\\s+partire\\s+dal?|dal",
			"fromThe" to "dal",
			"untilWord" to "fino\\s+al?",
			"forWord" to "per",
			"during" to "durante",
			"to" to "al",
			"clockAt" to "alle(?:\\s+ore)?|ore",
			"afterTime" to "con|per|al|allo|alla|in|da|dal|il|la|lo",
			"clockNear" to "verso\\s+le|dalle|fino\\s+alle|entro\\s+le",
			"noDate" to "senza\\s+data",
		),
	),
	"nl" to Language(
		days = listOf("maandag", "dinsdag", "woensdag", "donderdag", "vrijdag", "zaterdag", "zondag"),
		dayShort = listOf("ma", "di", "wo", "do", "vr", "za", "zo"),
		months = listOf("januari", "februari", "maart", "april", "mei", "juni", "juli", "augustus", "september", "oktober", "november", "december"),
		monthShort = listOf("jan", "feb", "mrt|maa", "apr", "", "jun", "jul", "aug", "sept?", "okt", "nov", "dec"),
		numbers = listOf("twaa" to 12, "twee" to 2, "drie" to 3, "der" to 3, "vier" to 4, "vijf" to 5, "zes" to 6, "zev" to 7, "acht" to 8, "neg" to 9, "tie" to 10, "elf" to 11),
		units = mapOf("minute" to "min(?:uten|uut)?\\.?", "hour" to "uur|uren|u", "workday" to "werkdag(?:en)?|weekdag(?:en)?", "day" to "dag(?:en)?", "week" to "weken|week", "month" to "maand(?:en)?", "year" to "jaar|jaren", "quarter" to "kwarta(?:al|len)"),
		parts = mapOf("morning" to "ochtends?|['’]s\\s+(?:ochtends|morgens)|vanochtend|vanmorgen|morgenochtend|morgenvroeg|vroeg", "afternoon" to "middag|['’]s\\s+middags|vanmiddag|morgenmiddag", "evening" to "avonds?|['’]s\\s+avonds|vanavond|morgenavond", "night" to "nacht|['’]s\\s+nachts|vannacht"),
		meanings = mapOf(
			"plainDays" to "do|zo",
			"bareDays" to "ma",
			"count" to "een|één|eén|twee|drie|vier|vijf|zes|zeven|acht|negen|tien|elf|twaalf",
			"ordinals" to "eerste|tweede|derde|vierde|vijfde",
			"suffix" to "ste|de|e",
			"last" to "laatste",
			"soon" to "volgende?",
			"thisMonth" to "maand",
			"dayWord" to "dag",
			"yearWord" to "jaar",
			"every" to "elke?|iedere?",
			"everyOther" to "om\\s+de",
			"and" to "en",
			"rangeTo" to "tot(?:\\s+en\\s+met)?|t/m",
			"rangeFrom" to "van",
			"partAt" to "in\\s+de|deze|tegen\\s+de|om",
			"partClear" to "['’]s\\s+(?:ochtends|morgens|middags|avonds|nachts)|vanochtend|vanmorgen|vanmiddag|vanavond|vannacht",
			"tomorrowPart" to "morgen(?:ochtend|vroeg|middag|avond)",
			"today" to "vandaag",
			"tomorrow" to "morgen",
			"afterTomorrow" to "overmorgen",
			"nextDay" to "volgende\\s+dag|dag\\s+erna",
			"yesterday" to "gisteren",
			"nextWeek" to "(?:volgende|komende)\\s+week",
			"weekOf" to "van",
			"thisWeek" to "(?:van\\s+)?deze\\s+week",
			"nextMonth" to "(?:volgende|komende)\\s+maand",
			"nextYear" to "(?:volgend|komend)\\s+jaar",
			"nextQuarter" to "volgend\\s+kwartaal",
			"weekend" to "weekend",
			"ofMonth" to "in",
			"of" to "van|in",
			"article" to "de|het",
			"the" to "de|het|deze|dit|komende?|aanstaande",
			"on" to "op|voor|tot|vanaf|uiterlijk",
			"endWord" to "eind(?:e)?",
			"partOf" to "van",
			"startWord" to "begin",
			"midWord" to "half\\s+|midden\\s+",
			"in" to "over|binnen|in",
			"few" to "een\\s+paar|enkele",
			"agoAfter" to "geleden",
			"daily" to "dagelijks",
			"weekly" to "wekelijks",
			"monthly" to "maandelijks",
			"onceAMonth" to "(?:eens|een\\s+keer)\\s+per\\s+maand",
			"yearly" to "jaarlijks",
			"onWorkdays" to "doordeweeks|op\\s+werkdagen",
			"plural" to "dags",
			"onThe" to "op(?:\\s+de)?|de",
			"ofEvery" to "van",
			"onIn" to "op",
			"after" to "na",
			"fromWord" to "vanaf",
			"fromThe" to "van",
			"untilWord" to "tot(?:\\s+en\\s+met)?|t/m",
			"forWord" to "gedurende",
			"during" to "gedurende",
			"to" to "tot",
			"clockAt" to "om",
			"afterTime" to "met|voor|in|bij|naar|de|het|op",
			"clockNear" to "rond|vanaf|tot|voor",
			"oclock" to "uur",
			"halfBefore" to "half",
			"noDate" to "geen\\s+datum",
		),
	),
)

// English is always read, the interface language first. German comes with an English or German interface and where
// no language is set, as before there were others. The rules for a set are made the first time they are needed.
private val grammars = listOf("de", "fr", "es", "it", "nl").associateWith { code -> lazy { Grammar(listOf(code, "en")) } }

private fun grammarFor(code: String) = grammars.getValue(if (code in grammars) code else "de").value

// The alternatives of a meaning, "am|ab|bis(?:\\s+zum)?" as three.
private fun split(pattern: String): List<String> {
	val found = mutableListOf(StringBuilder())
	var depth = 0
	for (c in pattern) {
		if (c == '|' && depth == 0) found.add(StringBuilder()) else found.last().append(c)
		if (c == '(') depth++
		if (c == ')') depth--
	}
	return found.map { it.toString() }.filter { it.isNotEmpty() }
}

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

// Either a day, or an amount of a unit from now. `part` is a time of day named with it, as in "morgenavond".
private data class Found(
	val day: LocalDate,
	val invalid: Boolean = false,
	val roll: Int = 0,
	val amount: Int = 0,
	val unit: String = "",
	val time: Time? = null,
	val part: String = "",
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

// The first day from [from] on that the rule names. A rule that names no day
// gives up after eleven years, the longest wait for a 29 February, instead of
// searching forever.
private fun first(rule: String, from: LocalDate): LocalDate {
	var day = from
	repeat(4018) {
		if (fits(rule, day)) return day
		day = plus(day, 1)
	}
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

private fun fixed(m: Int, d: Int) = { _: List<String>, day: LocalDate, _: Spot -> exact(d, m, 0, day) }

private fun dayOfMonth(n: Int, from: LocalDate): LocalDate {
	var day = from
	// Every day from 1 to 31 comes within two months.
	repeat(62) { if (day.day != n) day = plus(day, 1) }
	return day
}

private fun isNumber(s: String) = s.isNotEmpty() && s.all { it.isDigit() }

private fun isTime(unit: String) = unit == "hour" || unit == "minute"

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

private fun rank(item: String) = item.substringBefore("#").toInt().let { if (it == -1) 99 else it }

private val lastWeekday = Regex("-1#\\d")
private val dayOfYear = Regex("\\d+/\\d+")

// The rule as it is stored. Days that follow from the due date are left out.
private fun stored(repeat: String, on: String): String = when {
	on.length < 2 -> repeat
	repeat == "monthly" && lastWeekday.matches(on) -> "last"
	repeat == "monthly" && isNumber(on) && on.toInt() < 29 -> repeat
	repeat == "yearly" && dayOfYear.matches(on) && on.substringAfter("/").toInt() < 29 -> repeat
	else -> "$repeat:$on"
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

// All the rules for the languages in [codes], the interface language first.
private class Grammar(codes: List<String>) {
	private val langs = codes.map { words.getValue(it) }
	private val instead = langs[0].instead

	// The alternatives a language gives for a meaning, without the words the interface language uses for something else.
	private fun own(lang: Language, pattern: String?) =
		split(pattern.orEmpty()).filter { a -> lang === langs[0] || a !in instead }

	// One group of all the words for a meaning. It matches nothing where no language has any.
	private fun any(pick: (Language) -> String?): String {
		val found = langs.flatMap { own(it, pick(it)) }
		return if (found.isEmpty()) "(?!)" else "(?:${found.joinToString("|")})"
	}

	private fun v(meaning: String) = any { it.meanings[meaning] }

	// ---- Vocabulary

	private val DAYS = any { it.days.joinToString("|") }
	private val DAYS_SHORT = any { it.dayShort.joinToString("|") }
	private val WEEKDAY = "(?:$DAYS(?:['’]?s)?|$DAYS_SHORT\\.?)"
	private val FULL_MONTH = any { it.months.joinToString("|") }
	private val MONTH = "(?:$FULL_MONTH|${any { it.monthShort.joinToString("|") }}\\.?)"
	private val YEAR = "(?:19|20|21)\\d\\d"
	private val COUNT = "(?:\\d{1,4}|${v("count")})"
	private val ORDINAL_WORD = v("ordinals")
	private val TEEN = v("teen")
	private val SUFFIX = v("suffix")
	private val ORDINAL = "(?:\\d{1,2}$SUFFIX|$ORDINAL_WORD)"
	private val DAY_NUMBER = "(?:$ORDINAL|$TEEN|\\d{1,2})"
	private val LAST = v("last")
	private val NEXT = v("next")
	private val SOON = v("soon")
	private val SOON_AFTER = v("soonAfter")
	private val UNITS = listOf("minute", "hour", "workday", "day", "week", "month", "year")
	private val units = (UNITS + "quarter").associateWith { kind -> any { it.units[kind] } }
	private val WORKDAY = units.getValue("workday")
	private val DAY = units.getValue("day")
	private val THIS_MONTH = v("thisMonth")
	private val UNIT = "(?:${units.values.joinToString("|")})"
	private val EVERY = "(?:(?:${v("everyLead")}\\s+)?${v("every")}|repeats?)"
	private val AND_WORD = v("and")
	private val AND = "(?:\\s*,\\s*(?:$AND_WORD\\s+)?|\\s*[&+]\\s*|\\s+$AND_WORD\\s+)"
	private val PARTS = listOf("morning", "noon", "afternoon", "evening", "night")
	private val parts = PARTS.associateWith { kind -> any { it.parts[kind] } }
	private val PART = "(?:${parts.values.joinToString("|")})"
	private val IN = v("in")
	private val OF = v("of")
	private val ARTICLE = v("article")
	private val START = "(?:^|\\s)"
	private val END = "[,;.]?(?=\\s|$)"
	private fun several(item: String) = "$item(?:$AND$item)*"
	private val andRe = rx(AND)
	private val everyRe = rx("^$EVERY\\s+")
	private val workdayRe = rx(WORKDAY)

	// A word is read in the interface language first, then in English.
	private val dayNames = langs.flatMap { lang ->
		lang.days.mapIndexed { i, full ->
			val short = own(lang, lang.dayShort[i]).joinToString("|").ifEmpty { "(?!)" }
			rx("^(?:(?:$full)(?:['’]?s)?|(?:$short)\\.?)$") to i + 1
		}
	}

	fun weekday(word: String) = dayNames.firstOrNull { it.first.matches(word) }?.second ?: 0

	private val monthNames = langs.flatMap { lang ->
		lang.months.mapIndexed { i, full ->
			val short = own(lang, lang.monthShort[i]).joinToString("|").ifEmpty { "(?!)" }
			rx("^(?:$full|$short)\\.?$") to i + 1
		}
	}

	fun month(word: String) = monthNames.firstOrNull { it.first.matches(word) }?.second ?: 0

	fun number(word: String): Int {
		val digits = word.takeWhile { it.isDigit() }
		if (digits.isNotEmpty()) return digits.toInt()
		val w = word.lowercase()
		if (w.startsWith("twenty") || w.startsWith("thirty")) return (if (w[1] == 'w') 20 else 30) + number(w.drop(7))
		// The longest start wins, so "sixteenth" is not the French "six". On a
		// tie the interface language wins.
		var best = "" to 1
		for (lang in langs) for (found in lang.numbers) if (w.startsWith(found.first) && found.first.length > best.first.length) best = found
		return best.second
	}

	private val unitNames = (UNITS + "quarter").map { it to rx("^${units.getValue(it)}$") }

	fun unit(word: String): String {
		if (word.equals("mo", ignoreCase = true)) return "month"
		return unitNames.firstOrNull { it.second.matches(word) }?.first ?: "year"
	}

	// ---- Dates

	private val plainDay = rx("^${v("plainDays")}\\.?$")
	private val bareDay = rx("^${v("bareDays")}\\.?$")
	private val person = Regex("^[$SPACE]+\\p{Lu}")
	private val afterTo = rx("(?:^|\\s)to\\s*$")

	// "Do", "So" and "sun" are also plain words, so they need a hint.
	private fun isWeekday(word: String, c: Spot): Boolean {
		// "Fr. Müller" is a person.
		if (word.equals("fr.", ignoreCase = true) && person.containsMatchIn(c.after)) return false
		// "Mar" is also the sea and "Sam" a name, even after "para" or "voor" or
		// before the period that ends a sentence.
		if (bareDay.matches(word)) return c.whole || c.beside
		if (!plainDay.matches(word) || c.strong || c.whole || c.beside) return true
		return word[0] in 'A'..'Z' && (word.endsWith(".") || (c.tail && !afterTo.containsMatchIn(c.before)))
	}

	// "3#1" for the third Monday, "3#w" for the third working day, "3" for the 3rd.
	private fun monthday(n: Int, dayName: String = "", isWorkday: Boolean = false): String? = when {
		n == 0 || n > 31 -> null
		isWorkday -> if (n > 23) null else "$n#w"
		dayName.isEmpty() -> n.toString()
		else -> if (n > 5) null else "${if (n == 5) -1 else n}#${weekday(dayName)}"
	}

	private val WITH_WEEKDAY = "(?:$WEEKDAY\\s*,?\\s+(?:${v("dayArticle")}\\s+)?)?"
	private val WEEKEND = v("weekend")
	private val partBefore = rx("(?:^|\\s)${v("partBefore")}\\s*$")
	private val partWord = rx("^$PART$")
	private val THE = "(?:${v("the")}\\s+)?"
	private val ON = v("on")
	private val ON_HERE = v("onHere")

	private fun date(body: String, read: (List<String>, LocalDate, Spot) -> Found?) = Reader(
		rx("$START(?:($ON)\\s+|at\\s+)?$THE$body$END"),
		// The same date right at the start, after words such as "until".
		rx("^()(?:$ON_HERE\\s+)?$THE$body$END"),
		read,
	)

	private val notToday = Regex("Heu|HEU|Tod|TOD")
	private val notTomorrow = Regex("[MT](?:or|om|OR|OM)")
	private val lowercaseMonth = Regex("may|march|mar")
	private val unclearMonth = rx("may|march")
	private val oneOfThem = rx("^(?:ein|an?$|one)")
	private val forSomeone = rx("(?:^|\\s)(?:für|mit|von|bei|an|und|for|with|to|and)\\s*$")
	private val given = rx("(?:^|\\s)(?:für|for|seit|since|während|during|von|of|pro|über|noch)\\s*$")

	// What the words mean, from the groups, today and the place of the match. null when they mean something else.
	val dates = listOf(
		// "Tod" and "Tom" are names and nouns, "tod" and "tom" short forms.
		date("(${v("today")})") { g, day, _ -> if (notToday.matches(g[0])) null else Found(day) },
		date("(${v("tomorrow")})") { g, day, c ->
			if (notTomorrow.matches(g[0]) || (partWord.matches(g[0]) && partBefore.containsMatchIn(c.before))) null
			else Found(plus(day, 1))
		},
		// "Morgenavond" is tomorrow evening.
		date("(${v("tomorrowPart")})") { g, day, _ -> Found(plus(day, 1), part = g[0]) },
		date(v("afterTomorrow")) { _, day, _ -> Found(plus(day, 2)) },
		date(v("nextDay")) { _, day, c -> if (c.loose) Found(plus(day, 1)) else null },
		date(v("yesterday")) { _, day, _ -> Found(plus(day, -1)) },
		date("${v("nextWeek")}(?:\\s+($WEEKDAY))?") { g, day, _ ->
			Found(plus(day, 8 - isoDay(day) + if (g[0].isEmpty()) 0 else weekday(g[0]) - 1))
		},
		date("($WEEKDAY)\\s+(?:${v("weekOf")}\\s+)?${v("nextWeek")}") { g, day, _ -> Found(plus(day, 7 - isoDay(day) + weekday(g[0]))) },
		date(v("laterThisWeek")) { _, day, _ -> Found(plus(day, 2)) },
		date(v("nextMonthStart")) { _, day, _ -> Found(at(day.year, day.month.number + 1, 1)) },
		date(v("nextMonth")) { _, day, _ -> Found(plusMonths(day, 1)) },
		date(v("nextYearStart")) { _, day, _ -> Found(at(day.year + 1, 1, 1)) },
		date(v("nextYear")) { _, day, _ -> Found(plusMonths(day, 12)) },
		date(v("nextQuarter")) { _, day, _ -> Found(plusMonths(day, 3)) },
		date("($ORDINAL)\\s+${v("quarterWord")}") { g, day, _ ->
			val n = number(g[0])
			if (n > 4) null else Found(monthStart(n * 3 - 2, day))
		},
		date("(?:($NEXT|$SOON)\\s+)?$WEEKEND(\\s+$SOON_AFTER)?") { g, day, _ ->
			Found(plus(nextWeekday(day, 6), if (g[0].isEmpty() && g[1].isEmpty()) 0 else 7))
		},
		// "Next Monday" is a week later, "lundi prochain" the coming one.
		date("(?:($NEXT)\\s+|($SOON)\\s+)?(${several(WEEKDAY)})(?:\\s+${v("thisWeek")}|\\s+($SOON_AFTER))?") { g, day, c ->
			val words = g[2].split(andRe)
			val hint = g[0].isNotEmpty() || g[1].isNotEmpty() || g[3].isNotEmpty()
			if (!hint && words.size < 2 && !isWeekday(g[2], c)) null
			else Found(plus(words.minOf { nextWeekday(day, weekday(it)) }, if (g[0].isEmpty()) 0 else 7), roll = 7)
		},
		date("(?:($ORDINAL)|$LAST)\\s+(?:($WEEKDAY)|($WORKDAY))(?:\\s+$OF\\s+(?:$ARTICLE\\s+)?(?:($MONTH)|$THIS_MONTH))?") { g, day, c ->
			val n = if (g[0].isEmpty()) -1 else number(g[0])
			val item = monthday(n, g[1], g[2].isNotEmpty())
			if (item == null || (g[1].isEmpty() && g[0].isEmpty() && g[3].isEmpty() && !c.loose)) null
			else Found(first(if (g[3].isEmpty()) "monthly:$item" else "yearly:${month(g[3])}/$item", day))
		},
		date("($WEEKDAY)\\s+($ORDINAL)\\s+${v("inMonth")}\\s+($MONTH)") { g, day, _ ->
			monthday(number(g[1]), g[0])?.let { Found(first("yearly:${month(g[2])}/$it", day)) }
		},
		date("$LAST\\s+${v("ofMonth")}\\s+($MONTH)") { g, day, c -> if (c.loose) Found(first("yearly:${month(g[0])}/-1", day)) else null },
		date("$LAST\\s+${v("dayWord")}(\\s+$OF\\s+(?:$ARTICLE\\s+)?(?:($MONTH)|(${v("yearWord")})|$THIS_MONTH))?") { g, day, c ->
			val m = if (g[1].isNotEmpty()) month(g[1]) else if (g[2].isNotEmpty()) 12 else 0
			if (g[0].isEmpty() && !c.loose) null else Found(first(if (m > 0) "yearly:$m/-1" else "monthly:-1", day))
		},
		date(v("monthEnd")) { _, day, _ -> Found(first("monthly:-1", day)) },
		date("${v("endWord")}\\s+(?:${v("partOf")}\\s+(?:$ARTICLE\\s+)?)?(?:($MONTH)|$THIS_MONTH)") { g, day, _ ->
			Found(first(if (g[0].isEmpty()) "monthly:-1" else "yearly:${month(g[0])}/-1", day))
		},
		date("${v("startWord")}\\s+(?:${v("partOf")}\\s+)?($MONTH)") { g, day, _ -> Found(monthStart(month(g[0]), day)) },
		date("${v("midWord")}(?:${v("partOf")}\\s+)?($MONTH)") { g, day, _ -> exact(15, month(g[0]), 0, day) },
		date("$WITH_WEEKDAY(\\d{1,2})\\.(\\d{1,2})(?:(\\.)($YEAR|\\d\\d)?)?") { g, day, c ->
			val d = g[0].toInt()
			val m = g[1].toInt()
			if (g[2].isEmpty() && (!c.loose || m > 12 || d > 31 || m == 0 || d == 0)) null
			else exact(d, m, fullYear(g[3]), day)
		},
		date("$WITH_WEEKDAY(\\d{1,2})/(\\d{1,2})(?:/($YEAR|\\d\\d))?") { g, day, c ->
			if (g[2].isNotEmpty() || c.loose) slash(g[0], g[1], g[2], day) else null
		},
		date("(\\d{1,2})-(\\d{1,2})(?:-($YEAR))?") { g, day, c ->
			if (g[2].isNotEmpty() || c.strong || c.whole) slash(g[0], g[1], g[2], day) else null
		},
		date("(\\d{4})[-./](\\d{1,2})[-./](\\d{1,2})") { g, day, _ -> exact(g[2].toInt(), g[1].toInt(), g[0].toInt(), day) },
		date("$WITH_WEEKDAY($DAY_NUMBER)(?:\\s+(?:$OF\\s+)?|[-/])($MONTH)(?:,?\\s+(?:$OF\\s+)?($YEAR))?") { g, day, _ ->
			exact(number(g[0]), month(g[1]), fullYear(g[2]), day)
		},
		date("$WITH_WEEKDAY($MONTH)(?:\\s+(?:the\\s+)?|[-/])($DAY_NUMBER)(?:,?\\s+($YEAR))?") { g, day, c ->
			if (lowercaseMonth.matches(g[0]) && isNumber(g[1]) && g[2].isEmpty() && !c.loose) null
			else exact(number(g[1]), month(g[0]), fullYear(g[2]), day)
		},
		date("($YEAR)\\s+(?:($ORDINAL|\\d{1,2})\\s+($MONTH)|($MONTH)\\s+($ORDINAL|\\d{1,2}))") { g, day, _ ->
			exact(number(g[1].ifEmpty { g[4] }), month(g[2].ifEmpty { g[3] }), g[0].toInt(), day)
		},
		date("($MONTH)\\s+($YEAR)") { g, day, _ -> exact(1, month(g[0]), g[1].toInt(), day) },
		date("($WEEKDAY),?\\s+(?:${v("dayArticle")}\\s+)?(\\d{1,2})$SUFFIX") { g, day, _ ->
			val n = g[1].toInt()
			if (n == 0 || n > 31) null
			else {
				val found = dayOfMonth(n, day)
				// "Monday 3rd" is otherwise the third Monday.
				if (n > 5 || isoDay(found) == weekday(g[0])) Found(found)
				else Found(first("monthly:" + monthday(n, g[0]), day))
			}
		},
		date("($ORDINAL)(?:\\s+$OF\\s+(?:$ARTICLE\\s+)?$THIS_MONTH)?") { g, day, c ->
			val n = number(g[0])
			val word = !g[0][0].isDigit()
			if (n == 0 || n > 31 || !c.loose || (word && n < 11 && !(c.strong && c.tail))) null
			else Found(dayOfMonth(n, day))
		},
		date("the\\s+(\\d{1,2})") { g, day, c ->
			if (c.strong && c.tail && g[0].toInt() in 1..31) Found(dayOfMonth(g[0].toInt(), day)) else null
		},
		// "Le 15" at the end is the 15th.
		date("${v("dayThe")}\\s+(\\d{1,2})") { g, day, c ->
			if (c.tail && g[0].toInt() in 1..31) Found(dayOfMonth(g[0].toInt(), day)) else null
		},
		date("(?:$NEXT|other)\\s+$WORKDAY") { _, day, _ -> Found(shift(day, 1, "workday")) },
		date(WORKDAY) { _, day, c ->
			if (c.loose) Found(if (isoDay(day) < 6) day else nextWeekday(day, 1)) else null
		},
		date("(?:$IN\\s+\\+?|\\+\\s*)(?:($COUNT)|${v("few")})\\s*($UNIT|mo)") { g, day, _ ->
			Found(day, amount = if (g[0].isEmpty()) 3 else number(g[0]), unit = unit(g[1]))
		},
		date("${v("nextN")}\\s+($COUNT)\\s*($UNIT)") { g, day, _ -> Found(day, amount = number(g[0]), unit = unit(g[1])) },
		date(v("fewDays")) { _, day, c -> if (c.loose) Found(plus(day, 3)) else null },
		date("(?:-(\\d{1,4})\\s*($UNIT)|($COUNT)\\s*($UNIT)\\s+${v("agoAfter")}|${v("agoBefore")}\\s+($COUNT)\\s*($UNIT))") { g, day, _ ->
			val what = unit(g[1].ifEmpty { g[3].ifEmpty { g[5] } })
			if (isTime(what)) null else Found(shift(day, -number(g[0].ifEmpty { g[2].ifEmpty { g[4] } }), what))
		},
		date("($COUNT)\\s*(${v("bareUnit")})") { g, day, c ->
			if (!c.tail || oneOfThem.containsMatchIn(g[0]) || given.containsMatchIn(c.before)) null
			else Found(shift(day, number(g[0]), unit(g[1])))
		},
		date("($COUNT)\\s*($UNIT)\\s+from\\s+now") { g, day, _ -> Found(day, amount = number(g[0]), unit = unit(g[1])) },
	) + langs.flatMap { lang -> lang.holidays.map { (name, m, d) -> date("(?:$name)", fixed(m, d)) } } + listOf(
		// Also a first name.
		date(v("valentin")) { g, day, c -> if (c.loose && !forSomeone.containsMatchIn(c.before)) fixed(2, 14)(g, day, c) else null },
		date("memorial\\s+day") { _, day, _ -> Found(first("yearly:5/-1#1", day)) },
		date("${v("ofMonth")}\\s+($MONTH)") { g, day, _ -> Found(monthStart(month(g[0]), day)) },
		date("($FULL_MONTH)") { g, day, c ->
			if (unclearMonth.matches(g[0]) && !c.strong && !c.whole && !(c.tail && g[0][0] == 'M')) null
			else Found(monthStart(month(g[0]), day))
		},
		date(v("someday")) { _, day, _ -> Found(plusMonths(day, 2)) },
	)

	private val TO = v("to")
	val relative = rx("$START(?:(?:$IN|$TO)\\s+|\\+\\s*)?($COUNT)\\s*($UNIT)\\s+(${v("relative")})\\s+")
	val before = rx("^${v("before")}")

	// ---- Repetitions

	private val SPEC = "(?:(?:$ORDINAL|$LAST|\\d{1,2})(?:\\s+(?:$WEEKDAY|$WORKDAY|$DAY))?)"
	// "Le 15 et le dernier jour" repeats the article.
	private val SPECS = "$SPEC(?:$AND(?:${v("onThe")}\\s+)?$SPEC)*"
	private val RANGE_TO = v("rangeTo")
	// "Du lundi au vendredi", only in front of a range.
	private val RANGE_FROM = "(?:${v("rangeFrom")}\\s+(?=$WEEKDAY\\s+$RANGE_TO\\s))?"
	private val RANGE = "(?:$RANGE_FROM$WEEKDAY(?:\\s*[-–]\\s*$WEEKDAY|\\s+$RANGE_TO\\s+$WEEKDAY)?|$WORKDAY|${WEEKEND}s?)"
	private val RANGES = "$RANGE(?:$AND(?:$EVERY\\s+)?$RANGE)*"
	private val YEARLY_DATE = "(?:$SPEC\\s+(?:$OF\\s+)?$MONTH|$MONTH\\s+(?:the\\s+)?(?:$ORDINAL|\\d{1,2})|\\d{1,2}\\.\\d{1,2}\\.?|\\d{1,2}/\\d{1,2})"
	private val YEARLY = "(?:${v("yearly")}|recurring)"
	private val SECOND = v("other")
	private val SECOND_EVERY = v("secondEvery")
	private val MONTHLY = v("monthly")
	private val ON_THE = v("onThe")
	private val OF_EVERY = v("ofEvery")
	private val ON_IN = v("onIn")
	// The whole word, because the Italian "giorno" starts like "gio", Thursday.
	private val specParts = rx("($ORDINAL|$LAST|\\d{1,2})(?:\\s+(?:($WEEKDAY)|($WORKDAY)|($DAY)))?(?=[\\s,&+]|$)")
	private val yearlyParts = rx(
		"($SPEC)\\s+(?:$OF\\s+)?($MONTH)|($MONTH)\\s+(?:the\\s+)?($ORDINAL|\\d{1,2})|(\\d{1,2})[./](\\d{1,2})",
	)
	private val lastRe = rx(LAST)
	private val secondRe = rx(SECOND)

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

	private val weekend = rx("^${WEEKEND}s?$")
	private val rangeFrom = rx("(?:^|(?<=\\s))$RANGE_FROM")
	private val rangeSign = rx("\\s*[-–]\\s*|\\s+$RANGE_TO\\s+")

	// The days as in the stored rule, or null if a word is not a weekday.
	private fun weekdays(text: String): String? {
		val found = mutableSetOf<Int>()
		// "Tot en met" holds "en", the Dutch "and", so ranges are joined first.
		val joined = text.replace(rangeFrom, "").replace(rangeSign, "-")
		for (part in joined.split(andRe)) {
			val word = part.replace(everyRe, "")
			if (workdayRe.matches(word)) found.addAll(1..5)
			else if (weekend.matches(word)) found.add(6)
			else {
				val ends = word.split("-").map(::weekday)
				if (0 in ends) return null
				var n = ends[0]
				found.add(n)
				while (n != ends.last()) {
					n = n % 7 + 1
					found.add(n)
				}
			}
		}
		return found.sorted().joinToString(",")
	}

	private fun times(word: String) = if (word.isEmpty()) 1 else if (secondRe.matches(word)) 2 else number(word)

	private val AGAIN = v("again")

	private fun rule(body: String, read: (List<String>, LocalDate, Spot) -> Rule?) =
		Reader(rx("$START()$body(?:\\s+$AGAIN)?$END"), read = read)

	private fun named(body: String, found: Rule) =
		rule("(?:(?:repeats?|every|$AGAIN)\\s+)?$body") { _, _, _ -> found }

	private val secondEvery = rx("^$SECOND_EVERY")
	private val secondEveryWord = rx("^$SECOND_EVERY\\S*\\s")
	private val plural = rx("$START\\S*${v("plural")}$")
	private val range = rx("^$RANGE_FROM$WEEKDAY(?:\\s*[-–]|\\s+$RANGE_TO\\s)")
	private val onlyNumber = rx("(?:\\d+|$ORDINAL_WORD)")
	private val nthDay = rx("$ORDINAL\\s+$DAY")
	private val englishOrdinal = rx("(?:st|nd|rd|th)$")

	val repeatRules = listOf(
		rule("$EVERY\\s+(?:(?:($ORDINAL)|($COUNT))\\s*|($SECOND)\\s+)?($UNIT)") { g, _, _ ->
			val what = unit(g[3])
			val n = if (g[2].isNotEmpty()) 2 else times(g[0].ifEmpty { g[1] })
			// "Every 15th day" is a day of the month, "jeden 3. Tag" every three days.
			if (g[0].isNotEmpty() && what == "day" && (n == 1 || englishOrdinal.containsMatchIn(g[0]))) monthday(n)?.let { Rule("monthly", it) }
			// "Every 3rd working day" counts within the month, see below.
			else if (g[0].isNotEmpty() && what == "workday" && !secondEvery.containsMatchIn(g[0])) null
			else cycle(n, what)
		},
		rule("${v("everyOther")}\\s+(?:($COUNT)\\s+)?($UNIT)") { g, _, _ -> cycle(if (g[0].isEmpty()) 2 else number(g[0]), unit(g[1])) },
		named(v("daily"), Rule("daily")),
		named(v("weekly"), Rule("weekly")),
		named("(?:$MONTHLY|${v("onceAMonth")})", Rule("monthly")),
		named(v("yearly"), Rule("yearly")),
		named(v("hourly"), Rule("hourly")),
		named(v("quarterly"), Rule("monthly", interval = 3)),
		named(v("halfYearly"), Rule("monthly", interval = 6)),
		named("bi(?:\\s|-)?daily", Rule("daily", interval = 2)),
		named("(?:bi(?:\\s|-)?weekly|fortnightly|every\\s+fortnight)", Rule("weekly", interval = 2)),
		named("bi(?:\\s|-)?monthly", Rule("monthly", interval = 2)),
		named(v("twiceMonthly"), Rule("daily", interval = 15)),
		named(v("twiceDaily"), Rule("hourly", interval = 12, twice = true)),
		rule(v("twiceWeekly")) { _, day, _ ->
			Rule("weekly", listOf(isoDay(day), (isoDay(day) + 2) % 7 + 1).sorted().joinToString(","))
		},
		named(v("onWorkdays"), Rule("weekdays")),
		named(
			"(?:(?:${v("onDays")}\\s+)?$WORKDAY\\s+(?:of\\s+)?$EVERY\\s+$THIS_MONTH|(?:$MONTHLY|$EVERY\\s+$THIS_MONTH)\\s+${v("onDays")}\\s+$WORKDAY)",
			Rule("weekdays"),
		),
		named("(?:on\\s+)?weekends", Rule("weekly", "6")),
		named("all\\s+weekend", Rule("weekly", "6,7")),
		rule("($EVERY\\s+)?(?:($SECOND|$SECOND_EVERY)\\s+|($NEXT)\\s+)?($RANGES)") { g, _, _ ->
			val later = g[1].isNotEmpty() || g[2].isNotEmpty()
			val often = g[3].split(andRe).all { plural.containsMatchIn(it) } || range.containsMatchIn(g[3])
			val days = weekdays(g[3])
			if (days == null || (g[0].isEmpty() && (later || !often))) null
			else onDays(days).copy(interval = if (g[1].isEmpty()) 1 else 2, skip = later)
		},
		rule("($RANGES)\\s+recurring") { g, _, _ -> weekdays(g[0])?.let(::onDays) },
		rule("$EVERY\\s+($WEEKDAY)\\s+($ORDINAL)(?:\\s+${v("ofMonth")}\\s+($MONTH))?") { g, _, _ ->
			monthday(number(g[1]), g[0])?.let {
				if (g[2].isEmpty()) Rule("monthly", it) else Rule("yearly", "${month(g[2])}/$it")
			}
		},
		rule("$EVERY\\s+($RANGES)\\s+${v("ofMonth")}\\s+($MONTH)") { g, day, _ ->
			val m = month(g[1])
			val start = if (m == day.month.number) day else monthStart(m, day)
			weekdays(g[0])?.let { onDays(it).copy(start = start, until = first("monthly:-1", start)) }
		},
		rule("$EVERY\\s+($SPECS)(\\s+(?:(?:$OF|of\\s+each)\\s+(?:$ARTICLE\\s+)?)?$THIS_MONTH)?") { g, _, c ->
			val single = g[1].isEmpty() && !andRe.containsMatchIn(g[0])
			// Only a number, as in "every 5 pages".
			if (single && onlyNumber.matches(g[0]) && !c.tail) null
			// "Every 3rd day" and "jeden zweiten Montag" are intervals.
			else if (single && (nthDay.matches(g[0]) || secondEveryWord.containsMatchIn(g[0]))) null
			else monthdays(g[0])?.let { Rule("monthly", it) }
		},
		rule(
			"(?:$EVERY\\s+(?:($COUNT|$ORDINAL|$SECOND)\\s+)?${units.getValue("month")}|$MONTHLY)\\s+$ON_THE\\s+($SPECS)",
		) { g, _, _ -> monthdays(g[1])?.let { Rule("monthly", it, times(g[0])) } },
		rule("(?:$ON_THE\\s+)?($SPECS)\\s+(?:$OF_EVERY\\s+)?(?:$EVERY\\s+$THIS_MONTH|recurring)") { g, _, _ ->
			monthdays(g[0])?.let { Rule("monthly", it) }
		},
		rule("(?:$ON_THE\\s+)?($SPECS)\\s+(?:$OF_EVERY\\s+)?$EVERY\\s+($MONTH)") { g, _, _ ->
			monthdays(g[0])?.let { on -> Rule("yearly", on.split(",").joinToString(",") { "${month(g[1])}/$it" }) }
		},
		named(
			"(?:$EVERY\\s+${v("monthLast")}|(?:$ON_THE\\s+)?${v("endWord")}\\s+(?:(?:${v("partOf")}|$OF_EVERY)\\s+)?$EVERY\\s+$THIS_MONTH)",
			Rule("monthly", "-1"),
		),
		rule(
			"(?:$EVERY\\s+(?:(?:($COUNT|$ORDINAL|$SECOND)\\s+)?${units.getValue("year")}\\s+(?:$ON_IN\\s+)?(?:$ARTICLE\\s+)?)?|${v("yearly")}\\s+(?:(?:$ON_IN|${v("startsOn")})\\s+)?(?:$ARTICLE\\s+)?)(${several(YEARLY_DATE)})",
		) { g, _, _ -> yearlyDays(g[1])?.let { Rule("yearly", it, times(g[0])) } },
		rule("(${several(YEARLY_DATE)})\\s+$YEARLY") { g, _, _ -> yearlyDays(g[0])?.let { Rule("yearly", it) } },
		rule("($MONTH)\\s+$YEARLY") { g, _, _ -> Rule("yearly", "${month(g[0])}/1") },
		rule("$EVERY\\s+($FULL_MONTH)") { g, _, _ -> Rule("yearly", "${month(g[0])}/1") },
		rule("$EVERY\\s+(${v("morningNoun")}|$PART)") { g, _, _ -> Rule("daily", part = g[0]) },
		rule("${v("after")}\\s+($COUNT)\\s*($UNIT)") { g, _, _ -> cycle(number(g[0]), unit(g[1]))?.copy(fromDone = true) },
	)

	private val SPAN = "\\s+(?:${v("theNext")}\\s+)?($COUNT)\\s*($UNIT)$END"
	private val NAMED_DATE = "(?:(?:$ORDINAL|\\d{1,2})\\s+$MONTH|$MONTH\\s+(?:$ORDINAL|\\d{1,2}))"
	val from = rx("$START(?:$AND_WORD\\s+)?${v("fromWord")}\\s+(?:${v("fromOn")}\\s+)?")
	val untilRe = rx("$START(?:(?:$AND_WORD|${v("with")})\\s+)?${v("untilWord")}\\s+(?:${v("untilOn")}\\s+)?")
	val forRe = rx("$START(?:$AND_WORD\\s+)?${v("forWord")}$SPAN")
	val during = rx("$START${v("during")}$SPAN")
	// "From ... to ..." and "5 May to 10 May". "From" alone works with any date.
	val betweenRe = rx("$START(?:from\\s+|(?:${v("fromThe")}\\s+)?(?=$NAMED_DATE\\s+$TO\\s))")
	val untilNext = rx("^\\s+$TO\\s+")
	val ending = rx("${START}ending\\s+")

	// ---- Times

	private val HOUR = "([01]?\\d|2[0-4])"
	private val NOT_GERMAN_AM = "(?!\\s+${v("notAm")}(?:\\s|\\.|$))"
	private val CLOCK_AT = v("clockAt")
	private val CLOCK_NEAR = v("clockNear")
	private val clock = rx(CLOCK_AT)
	// "Over 3 uur" is in three hours, "9 uur" nine o'clock.
	private val afterIn = rx("(?:^|\\s)$IN\\s*$")
	private val isUnit = rx(UNIT)
	// "Elke 2 uur" is every two hours, "elke dag om 2 uur" is at two.
	private val afterEvery = rx("(?:^|\\s)$EVERY\\s*$")
	// In French, Spanish, Italian and Dutch "à 9 euros" is an amount. After the
	// interface language's own word for "at" an hour alone is a time only before
	// the end, a capital, a word that starts a phrase or something the parser
	// reads as a date, a repetition or a part of the day. German and English
	// read it as a time anyway, as does "at" with any interface.
	private val guarded = if ("afterTime" in langs[0].meanings) rx("^(?:${langs[0].meanings["clockAt"]})$") else null
	private val wordAfter = Regex("^[$SPACE]+\\p{Ll}")
	private val amountAfter = Regex("^[$SPACE]*[\\p{Sc}%‰]")
	private val phraseAfter = rx("^${v("afterTime")}(?=\\s|$)")

	// Whether a rule matches right at the start of [rest].
	private fun startsWith(search: Regex, rest: String) = search.find(rest)?.range?.first == 0

	private fun goesOn(rest: String) =
		phraseAfter.containsMatchIn(rest) ||
			dates.any { it.here?.containsMatchIn(rest) == true } ||
			repeatRules.any { startsWith(it.search, rest) } ||
			startsWith(partRe, rest)

	// "Apr 11@12:30" has no space in front of the time.
	private fun time(body: String, read: (List<String>, Spot) -> Time?) =
		Reader(rx("(?:^|\\s|(?<=\\d)(?=@))()(?:${v("starting")}\\s+)?$body$END"), read = { g, _, c -> read(g, c) })

	val timeRules = listOf(
		time(
			"(?:($EVERY)\\s+)?(?:($CLOCK_AT|$CLOCK_NEAR)\\s*)?$HOUR(?:([:.h-])([0-5]\\d)m?|(h))?" +
				"(?:\\s*(${v("oclock")}|p\\.?\\s?m\\.?|(?<=\\d)a\\.?m\\.?|a\\.?\\s?m\\.?$NOT_GERMAN_AM|o['’]?clock)|([ap]))?(?:\\s+sharp)?",
		) { g, c ->
			val named = g[6].isNotEmpty() || (g[7].isNotEmpty() && (g[1].isNotEmpty() || g[7].equals("p", ignoreCase = true)))
			val bare = guarded?.matches(g[1]) == true && !named && g[3].isEmpty() && g[5].isEmpty()
			when {
				g[7].isNotEmpty() && !named -> null
				g[3] == "-" && g[6].isEmpty() -> null
				!named && g[3] != ":" && !clock.matches(g[1]) -> null
				g[6].isNotEmpty() && isUnit.matches(g[6]) && afterIn.containsMatchIn(c.before) -> null
				g[6].isNotEmpty() && isUnit.matches(g[6]) && g[1].isEmpty() && g[3].isEmpty() &&
					(g[0].isNotEmpty() || afterEvery.containsMatchIn(c.before)) -> null
				bare && amountAfter.containsMatchIn(c.after) -> null
				bare && wordAfter.containsMatchIn(c.after) && !goesOn(c.after.trimStart { isSpace(it) }) -> null
				else -> Time(
					g[2].toInt(),
					g[4].ifEmpty { "0" }.toInt(),
					(g[6] + g[7]).firstOrNull()?.lowercaseChar()?.takeIf { it == 'a' || it == 'p' },
					g[0].isNotEmpty(),
				)
			}
		},
		time("$CLOCK_AT\\s*([01]\\d|2[0-3])([0-5]\\d)(?:\\s*${v("oclock")})?") { g, _ -> Time(g[0].toInt(), g[1].toInt()) },
		time("(?:at\\s+half(?:\\s+past)?|half\\s+past)\\s+(1[0-2]|[1-9])") { g, _ -> Time(g[0].toInt(), 30) },
		time("(?:at\\s+)?$HOUR\\s+(fifteen|thirty|forty[- ]?five)") { g, _ ->
			val word = g[1].lowercase()
			Time(g[0].toInt(), if (word.startsWith("fi")) 15 else if (word.startsWith("t")) 30 else 45)
		},
		time("(?:($CLOCK_AT|$CLOCK_NEAR)\\s*)?$HOUR\\s?${v("hMark")}(?:\\s?([0-5]\\d)(?!\\s+$MONTH$END))?") { g, c ->
			val span = afterIn.containsMatchIn(c.before) || (g[2].isEmpty() && afterEvery.containsMatchIn(c.before))
			if (g[0].isEmpty() && span) null else Time(g[1].toInt(), g[2].ifEmpty { "0" }.toInt())
		},
		time("(?:$CLOCK_AT\\s+)?${v("halfBefore")}\\s+(1[0-2]|[1-9])") { g, _ -> Time((g[0].toInt() - 1).let { if (it == 0) 12 else it }, 30) },
	)

	val partRe = rx("$START(?:(${v("partAt")})\\s+)?($PART)$END")
	val clearPart = rx(v("partClear"))
	val partAtEnd = rx(v("partTail"))
	private fun isPart(kind: String, also: String = "(?!)") = rx("^(?:${parts.getValue(kind)}|$also)$")
	private val morning = isPart("morning", v("morningNoun"))
	private val noon = isPart("noon")
	private val evening = isPart("evening")
	private val night = isPart("night")

	fun partHour(part: String) = when {
		morning.matches(part) -> 9
		evening.matches(part) -> 19
		night.matches(part) -> 22
		else -> 12
	}

	// "8 in the evening" is 20:00.
	fun inPart(h: Int, part: String): Int {
		val usual = partHour(part)
		if (h < 1 || h > 11 || usual == 9) return h
		if (usual == 22) return if (h < 6) h else h + 12
		return if (noon.matches(part) && h > 3) h else h + 12
	}

	val noDateRe = rx("$START${v("noDate")}$END")
	val bangRe = rx("$START$EVERY!\\s")
}

private val markerToken = Regex("(?:^|[$SPACE])([#/])([^$SPACE]*)")
private val labelToken = Regex("(?:^|[$SPACE])@([\\p{L}\\p{M}\\d_-]+)")
private val priorityRe = rx("(?:^|\\s)p([1-4])(?=\\s|$)")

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
	// The interface language, such as "fr". Empty reads English and German.
	lang: String = "",
): Parsed {
	val g = grammarFor(lang)
	var text = raw.trimJs()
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
			if (begin >= from) marks.add(Mark(begin, begin + part.trimJs().length, kind))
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
	val bang = g.bangRe.find(text)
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
				val size = m.value.trimJs().length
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
		for (rule in g.dates) {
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
		val word = g.untilNext.find(rest)?.value ?: return begin
		val (last, length) = dateHere(rest.substring(word.length), begin.found.day) ?: return begin
		val found = begin.found.copy(invalid = begin.found.invalid || last.invalid)
		return Dated(found, begin.start, begin.length + word.length + length, last.day)
	}

	val clockTime = longest(g.timeRules)
	if (clockTime != null) cut(clockTime.start, clockTime.length)
	var time = clockTime?.found

	var rule: Rule? = null
	while (true) {
		val more = longest(g.repeatRules) ?: break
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
		val begin = between(if (rule == null) g.betweenRe else g.from)
		if (begin != null && (rule != null || begin.until != null)) {
			cut(begin.start, begin.length)
			start = begin.found.day
			until = begin.until
			dated = true
			invalid = invalid || begin.found.invalid
		}
	}
	if (until == null) {
		val end = after(if (rule == null) g.ending else g.untilRe, start ?: today)
		val span = if (end == null) (if (rule == null) g.during else g.forRe).find(text) else null
		if (end != null) {
			cut(end.start, end.length)
			until = end.found.day
			invalid = invalid || end.found.invalid
		} else if (span != null && !isTime(g.unit(span.groupValues[2]))) {
			cut(span.range.first, span.value.length)
			until = shift(start ?: today, g.number(span.groupValues[1]), g.unit(span.groupValues[2]))
		}
	}
	// Without a rule, a range repeats every day.
	if (until != null && rule == null) rule = Rule("daily")
	var day = start ?: today

	val noDate = rule == null && take(g.noDateRe) != null
	var part = rule?.part ?: ""
	if (start == null && !noDate) {
		var found = longest(g.dates)?.let { Dated(it.found, it.start, it.length) }
		val m = g.relative.find(text)
		val base = m?.let { dateHere(text.substring(it.range.last + 1).trimStart { c -> isSpace(c) }, today) }
		if (base != null && !isTime(g.unit(m.groupValues[2]))) {
			val n = g.number(m.groupValues[1]) * (if (g.before.containsMatchIn(m.groupValues[3])) -1 else 1)
			val length = m.value.length + base.second
			if (length > (found?.length ?: 0))
				found = Dated(base.first.copy(day = shift(base.first.day, n, g.unit(m.groupValues[2]))), m.range.first, length)
		}
		if (found != null) {
			cut(found.start, found.length)
			val meant = resolve(found.found)
			day = meant.day
			roll = meant.roll
			dated = true
			invalid = invalid || meant.invalid
			time = time ?: meant.time
			part = part.ifEmpty { meant.part }
		}
	}

	val partMatch = if (part.isEmpty() && !noDate) g.partRe.find(text) else null
	if (partMatch != null) {
		val where = place(partMatch)
		val word = partMatch.groupValues[2]
		// "12pm Mittag" already says which half of the day it is.
		val half = time?.half != null
		if (where.strong || g.clearPart.matches(word) ||
			(!half && (where.beside || (where.tail && g.partAtEnd.matches(word))))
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
		} else if (part.isNotEmpty()) h = g.inPart(h, part)
		// Midnight still belongs to the day.
		if (h == 24) invalid = invalid || time.min > 0
		time = if (h == 24) Time(23, 59) else Time(h, time.min)
	} else if (part.isNotEmpty()) time = Time(g.partHour(part), 0)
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
		// A rule that names no day is not stored.
		invalid = invalid || !fits(named, day)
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
		title = text.trimJs().replace(spaces, " "),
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
