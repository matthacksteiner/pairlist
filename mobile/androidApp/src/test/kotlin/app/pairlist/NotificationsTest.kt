package app.pairlist

import app.pairlist.shared.Me
import app.pairlist.shared.State
import app.pairlist.shared.Task
import java.time.ZonedDateTime
import java.util.Locale
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class NotificationsTest {
	private val now = ZonedDateTime.parse("2026-12-17T08:21:45+01:00[Europe/Vienna]")
	private fun at(time: String) = ZonedDateTime.parse("$time:00+01:00[Europe/Vienna]").toInstant().toEpochMilli()
	private fun german(due: String, alarm: String = "") = dueText(Task(1, due = due, alarm = if (alarm.isEmpty()) 0 else at(alarm)), now, Locale.GERMAN, say(Locale.GERMAN))
	private fun english(due: String, alarm: String = "") = dueText(Task(1, due = due, alarm = if (alarm.isEmpty()) 0 else at(alarm)), now, Locale.ENGLISH, say(Locale.ENGLISH))

	@Test fun timeOfTheDueDayCounts() {
		assertEquals("Deine Aufgabe war vor 45 Sekunden fällig", german("2026-12-17", "2026-12-17T08:21"))
		assertEquals("Your task was due 45 seconds ago", english("2026-12-17", "2026-12-17T08:21"))
		assertEquals("Deine Aufgabe ist jetzt fällig", german("2026-12-17", "2026-12-17T08:22"))
		assertEquals("Deine Aufgabe war vor 1 Stunde fällig", german("2026-12-17", "2026-12-17T07:21"))
		// The last three percent round up.
		assertEquals("Deine Aufgabe war vor 30 Minuten fällig", german("2026-12-17", "2026-12-17T07:51"))
		assertEquals("Deine Aufgabe wird in 1 Stunde fällig", german("2026-12-17", "2026-12-17T09:20"))
		assertEquals("Deine Aufgabe war vor 2 Tagen fällig", german("2026-12-15", "2026-12-15T08:00"))
		assertEquals("Deine Aufgabe ist morgen fällig", german("2026-12-18", "2026-12-18T10:00"))
	}

	@Test fun otherwiseTheDayCounts() {
		assertEquals("Deine Aufgabe ist heute fällig", german("2026-12-17"))
		assertEquals("Deine Aufgabe ist morgen fällig", german("2026-12-18", "2026-12-17T08:21"))
		assertEquals("Fälligkeit deiner Aufgabe: Samstag", german("2026-12-19"))
		assertEquals("Your task is due Saturday", english("2026-12-19"))
		assertEquals("Fälligkeit deiner Aufgabe: in 8 Tagen", german("2026-12-25"))
		assertEquals("Fälligkeit deiner Aufgabe: gestern", german("2026-12-16"))
		assertEquals("Your task was due 2 days ago", english("2026-12-15"))
		assertEquals("Tippe, um diese Aufgabe zu öffnen", german("", "2026-12-17T08:21"))
	}

	@Test fun aNewDateKeepsTheTime() {
		val task = Task(1, due = "2026-12-17", alarm = at("2026-12-17T08:21"), repeat = "daily", until = "2027-01-31")
		assertEquals(at("2026-12-18T08:21"), scheduled(task, "2026-12-18", now).alarm)
		assertEquals("daily", scheduled(task, "2026-12-18", now).repeat)
		assertEquals(task, scheduled(task, "2026-12-17", now))
		// A time already past would remind at once.
		assertEquals(0, scheduled(task.copy(due = "2026-12-16", alarm = at("2026-12-16T08:00")), "2026-12-17", now).alarm)
		scheduled(task, "", now).let { assertEquals(listOf<Any>("", 0L, "", ""), listOf(it.due, it.alarm, it.repeat, it.until)) }
		// A reminder on another day is its own.
		assertEquals(task.alarm, scheduled(task.copy(due = "2026-12-20"), "2026-12-21", now).alarm)
	}

	@Test fun missedAreThePlannedOnesThatNeverRang() {
		val state = State(me = Me(1, "me"), tasks = listOf(
			Task(1, alarm = 900), Task(2, alarm = 1100), Task(3, alarm = 900, done = 1), Task(4, alarm = 900, assigned = 2), Task(5, alarm = 900),
		))
		assertEquals(listOf(1L), missed(state, setOf("1", "2", "3", "4"), 1000).map { it.id })
	}

	@Test fun snoozedSurvivesARoundTrip() {
		for (snoozed in listOf(Snoozed(12, 5000, "1000 2026-12-17"), Snoozed(12, 5000, "0 ")))
			assertEquals(snoozed, Snoozed.parse(snoozed.toString()))
		assertNull(Snoozed.parse("x"))
	}
}
