package app.pairlist.shared

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.number
import kotlinx.datetime.plus

// Port of public/repeat.js, in the same order and with the same names. The JS is the source of truth.
// Turns a stored repetition into the choices of the date picker and back. Dates are "YYYY-MM-DD".

private val units = mapOf("hourly" to "hour", "daily" to "day", "weekdays" to "weekday", "weekly" to "week", "monthly" to "month",
	"last" to "month", "yearly" to "year")
private val plain = mapOf("hour" to "hourly", "day" to "daily", "weekday" to "weekdays")

fun weekdayOf(due: String): Int = LocalDate.parse(due).dayOfWeek.isoDayNumber

// The same rule with its days spelled out, or "" if it has none.
fun named(repeat: String, due: String): String {
	if (":" in repeat) return repeat
	val day = LocalDate.parse(due)
	return when (repeat) {
		"weekly" -> "weekly:" + weekdayOf(due)
		"monthly" -> "monthly:" + day.day
		"yearly" -> "yearly:" + day.month.number + "/" + day.day
		"last" -> "monthly:-1#" + weekdayOf(due)
		else -> ""
	}
}

// [days] are the weekdays of a week, [on] is the rule for a month or a year.
data class Every(val unit: String, val interval: Int = 1, val days: List<Int> = emptyList(), val on: String = "")

// Null for a rule this version does not know.
fun readRule(repeat: String, interval: Int, due: String): Every? {
	val unit = units[repeat.substringBefore(":")] ?: return null
	return Every(unit, interval, if (unit == "week") named(repeat, due).substringAfter(":").split(",").map(String::toInt) else emptyList(),
		if (unit == "month" || unit == "year") repeat else "")
}

// The rule to store, and the first day from [due] on that fits it.
fun settle(every: Every, due: String): Pair<String, String> {
	var repeat = plain[every.unit] ?: every.on
	var rule = if (every.unit == "weekday") "weekly:1,2,3,4,5" else named(repeat, due)
	if (every.unit == "week") {
		val list = every.days.sorted().joinToString(",")
		rule = "weekly:$list"
		repeat = if (list == "1,2,3,4,5" && every.interval == 1) "weekdays" else if (every.days.size > 1) rule else "weekly"
	}
	var day = LocalDate.parse(due)
	// Eleven years are more than any rule needs. A week has to name a day, the date picker sees to that.
	var left = 4018
	while (left-- > 0 && rule.isNotEmpty() && !fits(rule, day)) day = day.plus(1, DateTimeUnit.DAY)
	return repeat to day.toString()
}

// The rules a month or a year can follow. [current] stays a choice, even if only a title can say it.
fun onChoices(unit: String, due: String, current: String): List<String> {
	val week = (LocalDate.parse(due).day + 6) / 7
	val choices = if (unit == "year") listOf("yearly")
		else listOfNotNull("monthly", if (week < 5) "monthly:$week#${weekdayOf(due)}" else null, "last", "monthly:-1")
	return if (current in choices) choices else choices + current
}
