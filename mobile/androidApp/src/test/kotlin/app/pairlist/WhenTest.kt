package app.pairlist

import app.pairlist.shared.Task
import app.pairlist.ui.Again
import app.pairlist.ui.clock
import app.pairlist.ui.dated
import app.pairlist.ui.onText
import app.pairlist.ui.presets
import app.pairlist.ui.typedWhen
import java.time.*
import java.util.Locale
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class WhenTest {
	private val zone = ZoneId.of("Europe/Vienna")
	private val now = LocalDateTime.parse("2026-12-17T16:00")
	private fun at(time: String) = LocalDateTime.parse(time).atZone(zone).toInstant().toEpochMilli()

	@Test fun digitsBecomeATime() {
		for ((text, time) in listOf("9" to "09:00", "18" to "18:00", "930" to "09:30", "0930" to "09:30", "1845" to "18:45", "18:45" to "18:45",
			"8.15" to "08:15", "8,15" to "08:15", "0" to "00:00", "6:30 pm" to "18:30", "630p" to "18:30", "12 am" to "00:00", "12 PM" to "12:00"))
			assertEquals(LocalTime.parse(time), clock(text), text)
		for (text in listOf("", "24", "184", "1860", "12345", "13 pm", "0 am", "1m", "abc")) assertNull(clock(text), text)
	}

	@Test fun textSetsDayAndTime() {
		fun typed(text: String) = typedWhen(text, now)?.let { it.day.toString() + " " + (it.time ?: "") }
		assertEquals("2026-12-18 08:00", typed("morgen 8 Uhr"))
		assertEquals("2026-12-18 08:00", typed("tomorrow at 8am"))
		assertEquals("2026-12-21 ", typed("Montag"))
		assertEquals("2026-12-31 ", typed("31.12."))
		assertEquals("2026-12-17 18:00", typed("18 Uhr"))
		assertEquals("2026-12-18 08:00", typed("8 Uhr"))
	}

	@Test fun textCanRepeat() {
		val typed = typedWhen("jeden Montag 8 Uhr", now, true)!!
		assertEquals(listOf<Any?>(LocalDate.parse("2026-12-21"), LocalTime.of(8, 0), Again("weekly"), true), listOf(typed.day, typed.time, typed.again, typed.whole))
		assertEquals(Again("weekly", 2), typedWhen("alle 2 Wochen am Montag", now, true)?.again)
		assertEquals(Again("weekly:1,3"), typedWhen("jeden Montag und Mittwoch", now, true)?.again)
		assertNull(typedWhen("morgen 8 Uhr", now, true)!!.again)
	}

	// The wording of repeat.test.js.
	@Test fun suggestionsFollowTheDay() {
		fun texts(locale: Locale) = presets("2026-12-17", locale, say(locale)).map { (_, name, detail) -> "$name $detail".trim() }
		assertEquals(listOf("Täglich", "Wöchentlich am Donnerstag", "Werktags (Mo–Fr)", "Monatlich am 17.", "Jährlich am 17. Dezember"), texts(Locale.GERMAN))
		assertEquals(listOf("Daily", "Weekly on Thursday", "Weekdays (Mon–Fri)", "Monthly on the 17th", "Yearly on the 17th of December"), texts(Locale.ENGLISH))
		assertEquals("am letzten Donnerstag", onText("last", "2026-12-17", Locale.GERMAN, say(Locale.GERMAN)))
		assertEquals("on the last Thursday", onText("last", "2026-12-17", Locale.ENGLISH, say(Locale.ENGLISH)))
	}

	@Test fun unclearTextSetsNothing() {
		for (text in listOf("", "xyz", "jeden Montag", "31.02.2027", "kein Datum", "p1", "0999-01-01")) assertNull(typedWhen(text, now), text)
	}

	// The rest would be lost silently, such as the time here.
	@Test fun partsThatStayUnreadAreKnown() {
		for (text in listOf("morgen um acht", "Zahnarzt morgen 8 Uhr", "morgen 8 Uhr p1", "morgen 8 Uhr @arbeit")) assertEquals(false, typedWhen(text, now)?.whole, text)
		for (text in listOf("morgen 8 Uhr", "tomorrow at 8am", "am Montag", "31.12.", " 18 Uhr ")) assertEquals(true, typedWhen(text, now)?.whole, text)
	}

	@Test fun aTimeOnTheDueDayIsTheReminder() {
		val task = Task(1, due = "2026-12-18", alarm = at("2026-12-18T08:00"))
		val day = LocalDate.parse("2026-12-20")
		assertEquals(task.copy(due = "2026-12-20", alarm = at("2026-12-20T09:30"), zone = zone.id), task.dated(day, LocalTime.of(9, 30), zone))
		// Taken out in the picker.
		assertEquals(task.copy(due = "2026-12-20", alarm = 0), task.dated(day, null, zone))
		// On another day it was not shown, so it stays.
		val apart = task.copy(alarm = at("2026-12-17T20:00"))
		assertEquals(apart.copy(due = "2026-12-20"), apart.dated(day, null, zone))
	}
}
