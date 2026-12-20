package app.pairlist

import app.pairlist.shared.Reminder
import app.pairlist.shared.Task
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AlarmsTest {
	private val first = Reminder(12, "first", 12000, false)
	private val second = Reminder(13, "second", 15000, false)
	private val notice = Reminder(-1, "A → B", 0, true)

	@Test fun cancelOldAndRestoreEvenUnchangedAlarmsAfterBoot() {
		val diff = planDiff(listOf(first, second, notice), listOf(second, notice))
		assertEquals(listOf(first, second), diff.cancel)
		assertEquals(listOf(second), diff.schedule)
	}

	@Test fun seenNoticesAreScopedToTheServer() {
		val seen = setOf("notice:https://one:-1")
		assertEquals(emptyList(), unseenNotices("https://one", listOf(first, notice), seen))
		assertEquals(listOf(notice), unseenNotices("https://two", listOf(first, notice), seen))
	}

	@Test fun shownNoticesStayOnceAndGoneNoticesArePruned() {
		val shown = setOf("notice:s:-1")
		val seen = markShown("s", listOf(notice), emptySet(), shown)
		assertEquals(shown, seen)
		assertEquals(emptyList(), unseenNotices("s", listOf(notice), seen))
		val kept = setOf("notice:s:-1", "notice:s:-2", "notice:other:-9")
		assertEquals(setOf("notice:s:-1", "notice:other:-9"), markShown("s", listOf(notice), kept, emptySet()))
	}

	// A OnePlus delivered the 10:00 alarm at 09:58:59; it must still remind.
	@Test fun anAlarmThatRingsAMinuteEarlyStillReminds() {
		val at = 1_797_840_000_000L
		assertTrue(ringsNow(Task(1, alarm = at), 7, at - 61_000))
		assertTrue(ringsNow(Task(1, alarm = at), 7, at + 1000))
		assertTrue(ringsNow(Task(1, alarm = at, assigned = 7), 7, at))
		assertFalse(ringsNow(Task(1, alarm = at), 7, at - 30 * 60_000))
		assertFalse(ringsNow(Task(1, alarm = at, done = 1), 7, at))
		assertFalse(ringsNow(Task(1, alarm = at, assigned = 8), 7, at))
		assertFalse(ringsNow(Task(1, alarm = 0), 7, at))
	}

	@Test fun signOutCancelsEverything() {
		val diff = planDiff(listOf(first, second), emptyList())
		assertEquals(listOf(first, second), diff.cancel)
		assertEquals(emptyList(), diff.schedule)
	}

	@Test fun legacyCleanupKeepsOnlyTasksAndIsIdempotent() {
		val keys = setOf("server", "language", "tasks", "notice:a:1")
		assertEquals(setOf("server", "language", "notice:a:1"), legacyKeysToRemove(keys))
		assertEquals(emptySet(), legacyKeysToRemove(setOf("tasks")))
		assertEquals(emptySet(), legacyKeysToRemove(emptySet()))
	}

	@Test fun alarmIdReadsIntExtrasFromTheOldApp() {
		assertEquals(12L, extraId(12))
		assertEquals(12L, extraId(12L))
		assertEquals(0L, extraId(null))
	}
}
