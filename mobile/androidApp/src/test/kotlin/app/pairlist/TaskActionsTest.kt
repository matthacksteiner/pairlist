package app.pairlist

import app.pairlist.shared.Me
import app.pairlist.shared.Project
import app.pairlist.shared.State
import app.pairlist.shared.Task
import java.time.ZonedDateTime
import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.junit.Test

class TaskActionsTest {
	private val task = Task(9, title = "Rollos ölen", p = 1, v = 4, section = "Wartung", zone = "Europe/Vienna", anchor = 31, assigned = 2, parent = 5, alarm = 100)

	@Test fun payloadKeepsTheTask() {
		val payload = taskPayload(task.copy(section = "Küche"))
		assertEquals("\"Küche\"", payload["section"].toString())
		assertEquals("4", payload["v"].toString())
		assertEquals("\"Rollos ölen\"", payload["title"].toString())
		assertEquals("\"Europe/Vienna\"", payload["zone"].toString())
		assertNull(payload["anchor"])
		assertEquals("\"2027-01-31\"", taskPayload(task.copy(repeat = "daily", until = "2027-01-31"))["until"].toString())
	}

	@Test fun deletingNamesEverySubtask() {
		val state = State(Me(1, "Me"), tasks = listOf(task, Task(10, parent = 9), Task(11, parent = 10, done = 1), Task(12)))
		assertEquals("""{"id":9,"v":4,"below":[10,11]}""", deletion(state, task).toString())
	}

	@Test fun copyIsANewTaskWithoutPastReminder() {
		val payload = taskPayload(copied(task, 7, 100))
		assertNull(payload["id"])
		assertNull(payload["v"])
		assertEquals("31", payload["anchor"].toString())
		assertEquals("7", payload["parent"].toString())
		assertEquals("0", payload["alarm"].toString())
		assertEquals(100, copied(task, 7, 99).alarm)
	}

	@Test fun moveKeepsOnlyAnAssigneeWhoCanSeeIt() {
		val shared = movedTo(task, Project(3, "Haus", owner = 1, partner = 2), "Bad")
		assertEquals(listOf<Any>(3L, "Bad", 0L, 2L), listOf(shared.p, shared.section, shared.parent, shared.assigned))
		assertEquals(0, movedTo(task, Project(3, "Haus", owner = 2), "").assigned)
		assertEquals(0, movedTo(task, null, "").p)
	}

	@Test fun pastReminderTimesAreLeftOut() {
		fun times(hour: String) = reminderTimes(ZonedDateTime.parse("2026-12-15T$hour:00+01:00[Europe/Vienna]")).map { it?.toLocalDateTime()?.toString() }
		assertEquals(listOf("2026-12-15T11:30", "2026-12-15T18:00", "2026-12-16T09:00"), times("10:30"))
		assertEquals(listOf("2026-12-15T19:00", null, "2026-12-16T09:00"), times("18:00"))
	}
}
