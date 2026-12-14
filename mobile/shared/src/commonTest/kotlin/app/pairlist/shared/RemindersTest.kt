package app.pairlist.shared

import kotlin.test.Test
import kotlin.test.assertEquals

class RemindersTest {
	private fun state(tasks: List<Task>, notices: List<Notice> = emptyList()) =
		State(me = Me(1, "me"), tasks = tasks, notices = notices)

	@Test
	fun onlyOpenFutureOwnOrUnassigned() {
		val s = state(
			listOf(
				Task(1, title = "ok", alarm = 2000, assigned = 0),
				Task(2, title = "mine", alarm = 2000, assigned = 1),
				Task(3, title = "other", alarm = 2000, assigned = 2),
				Task(4, title = "past", alarm = 1000),
				Task(5, title = "now", alarm = 1500),
				Task(6, title = "none", alarm = 0),
				Task(7, title = "done", alarm = 2000, done = 1),
			),
		)
		assertEquals(
			listOf(Reminder(1, "ok", 2000, false), Reminder(2, "mine", 2000, false)),
			reminders(s, 1500),
		)
	}

	@Test
	fun remindersSkipOfflineDone() {
		val s = state(listOf(Task(1, title = "x", alarm = 9000, done = 1)))
		assertEquals(emptyList(), reminders(s, 0))
	}

	@Test
	fun noticesComeAfterTasksWithNegativeId() {
		val s = state(
			listOf(Task(1, title = "a", alarm = 5000)),
			listOf(Notice(id = 7, task = 1, actor = "alice", title = "Milk")),
		)
		assertEquals(
			listOf(Reminder(1, "a", 5000, false), Reminder(-7, "alice → Milk", 0, true)),
			reminders(s, 0),
		)
	}
}
