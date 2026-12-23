package app.pairlist.shared.local

import app.pairlist.shared.fits
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.daysUntil
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.number
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlinx.datetime.until
import kotlin.time.Instant

// Port of server/recurrence.js. The JS is the source of truth.

// The first day after base and today that a rule such as "weekly:1,3" names.
private fun nextNamed(rule: String, step: Int, base: LocalDate, today: LocalDate): LocalDate {
	val unit = when (rule.first()) {
		'w' -> DateTimeUnit.WEEK
		'm' -> DateTimeUnit.MONTH
		'y' -> DateTimeUnit.YEAR
		else -> error("Invalid recurrence")
	}
	fun start(day: LocalDate): LocalDate = when (unit) {
		DateTimeUnit.WEEK -> day.plus(1 - day.dayOfWeek.isoDayNumber, DateTimeUnit.DAY)
		DateTimeUnit.MONTH -> LocalDate(day.year, day.month, 1)
		else -> LocalDate(day.year, 1, 1)
	}
	val first = start(base)
	// No day before this week, month or year can be the next one, so a task that is long overdue skips them all.
	var day = maxOf(base.plus(1, DateTimeUnit.DAY), start(today))
	while (true) {
		val period = start(day)
		val passed = first.until(period, unit)
		if (passed % step != 0L) day = period.plus(1, unit)
		else if (day > today && fits(rule, day)) return day
		else day = day.plus(1, DateTimeUnit.DAY)
	}
}

// Counts in real hours, so it also works across a clock change.
private fun nextHour(step: Int, alarm: Long, fromDone: Boolean, now: Long, zoned: (Long) -> LocalDate): Row {
	val interval = step * 3_600_000L
	val from = if (fromDone || alarm == 0L) now - now % 60_000L else alarm
	val steps = maxOf(1L, (now - from).floorDiv(interval) + 1)
	val at = from + steps * interval
	return mapOf("due" to zoned(at).toString(), "alarm" to if (alarm != 0L) at else 0L)
}

// Advance from the original calendar date so that February never erases a 31st.
fun nextOccurrence(task: Row, now: Long): Row? {
	val zone = task.getValue("zone") as String
	val offset = offsetMillis(zone)
	val timeZone = if (offset == null) recurrenceZone(zone) else TimeZone.UTC
	fun zoned(ms: Long): LocalDate =
		Instant.fromEpochMilliseconds(ms + (offset ?: 0L)).toLocalDateTime(timeZone).date

	val repeat = task.getValue("repeat") as String
	val step = (task["interval"] as? Number)?.toInt()?.takeIf { it != 0 } ?: 1
	val alarm = (task["alarm"] as? Number)?.toLong() ?: 0L
	val fromDone = ((task["fromDone"] as? Number)?.toLong() ?: 0L) != 0L
	if (repeat == "hourly") return nextHour(step, alarm, fromDone, now, ::zoned)

	val today = zoned(now)
	val due = LocalDate.parse(task.getValue("due") as String)
	val base = if (fromDone) today else due
	val elapsed = maxOf(0, base.daysUntil(today))
	var next: LocalDate
	when (repeat) {
		"daily", "weekly" -> {
			val days = step * if (repeat == "weekly") 7 else 1
			next = base.plus(days * (elapsed / days + 1), DateTimeUnit.DAY)
		}
		"weekdays" -> {
			// Skip full groups of work weeks while retaining the interval phase.
			val weeks = elapsed / (7 * step) * step
			next = base.plus(7 * weeks + 1, DateTimeUnit.DAY)
			var count = 0
			while (true) {
				if (next.dayOfWeek.isoDayNumber <= 5 && ++count % step == 0 && next > today) break
				next = next.plus(1, DateTimeUnit.DAY)
			}
		}
		"monthly", "yearly", "last" -> {
			val months = step * if (repeat == "yearly") 12 else 1
			val anchor = if (fromDone) base.day else (task.getValue("anchor") as Number).toInt()
			var n = maxOf(1, ((today.year - base.year) * 12 + today.month.number - base.month.number).floorDiv(months))
			do {
				next = base.plus(months * n++, DateTimeUnit.MONTH)
				val last = LocalDate(next.year, next.month, 1).plus(1, DateTimeUnit.MONTH).plus(-1, DateTimeUnit.DAY)
				next = if (repeat == "last") {
					val days = (last.dayOfWeek.isoDayNumber - due.dayOfWeek.isoDayNumber + 7) % 7
					last.plus(-days, DateTimeUnit.DAY)
				} else LocalDate(next.year, next.month, anchor.coerceIn(1, last.day))
			} while (next <= today)
		}
		else -> {
			check(':' in repeat) { "Invalid recurrence" }
			next = nextNamed(repeat, step, base, today)
		}
	}
	return mapOf("due" to next.toString(), "alarm" to shiftAlarm(alarm, zone, due.daysUntil(next)))
}

// Moves a subtask by the same number of days as the parent task.
fun shifted(due: String, alarm: Long, zone: String, from: String, to: String): Row {
	val days = LocalDate.parse(from).daysUntil(LocalDate.parse(to))
	return mapOf(
		"due" to if (due.isEmpty()) "" else LocalDate.parse(due).plus(days, DateTimeUnit.DAY).toString(),
		"alarm" to shiftAlarm(alarm, zone, days),
	)
}

private fun shiftAlarm(alarm: Long, zone: String, days: Int): Long {
	if (alarm == 0L) return 0L
	if (offsetMillis(zone) != null) return alarm + days * 86_400_000L
	val timeZone = recurrenceZone(zone)
	if (days == 0) return alarm
	val time = Instant.fromEpochMilliseconds(alarm).toLocalDateTime(timeZone)
	// Temporal uses the earlier instant in an overlap and moves forward through a gap.
	return LocalDateTime(time.date.plus(days, DateTimeUnit.DAY), time.time).toInstant(timeZone).toEpochMilliseconds()
}

// Temporal accepts fixed offsets beyond the range of a Kotlin UtcOffset.
internal val offsetZone = Regex("[+-](?:[01][0-9]|2[0-3])(?::?[0-5][0-9])?")

internal fun offsetMillis(zone: String): Long? {
	if (!offsetZone.matches(zone)) return null
	val digits = zone.drop(1).replace(":", "")
	val minutes = digits.take(2).toInt() * 60 + (digits.drop(2).toIntOrNull() ?: 0)
	return minutes * if (zone.startsWith('-')) -60_000L else 60_000L
}

internal fun recurrenceZone(zone: String): TimeZone {
	val ids = TimeZone.availableZoneIds
	val id = if (zone in ids) zone else ids.firstOrNull { it.equals(zone, ignoreCase = true) } ?: zone
	return TimeZone.of(id)
}
