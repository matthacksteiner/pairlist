package app.pairlist

import app.pairlist.shared.Task
import app.pairlist.ui.DueTone
import app.pairlist.ui.dueTone
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Test
import kotlin.test.assertEquals

class DueToneTest {
	private val zone = ZoneId.of("Europe/Vienna")
	private val now = LocalDateTime.parse("2026-12-17T16:00").atZone(zone)
	private fun at(time: String) = LocalDateTime.parse(time).atZone(zone).toInstant().toEpochMilli()

	@Test fun theDayDecides() {
		for ((due, tone) in listOf("" to null, "2026-12-16" to DueTone.Late, "2026-12-17" to DueTone.Today, "2026-12-18" to DueTone.Tomorrow,
			"2026-12-19" to DueTone.Week, "2026-12-23" to DueTone.Week, "2026-12-24" to null, "2027-12-17" to null))
			assertEquals(tone, dueTone(Task(0, due = due), now), due)
	}

	@Test fun aTimeThatPassedTodayIsLate() {
		assertEquals(DueTone.Late, dueTone(Task(0, due = "2026-12-17", alarm = at("2026-12-17T15:00")), now))
		assertEquals(DueTone.Today, dueTone(Task(0, due = "2026-12-17", alarm = at("2026-12-17T18:00")), now))
		// A reminder on another day is not the time the task is due.
		assertEquals(DueTone.Today, dueTone(Task(0, due = "2026-12-17", alarm = at("2026-12-16T15:00")), now))
	}
}
