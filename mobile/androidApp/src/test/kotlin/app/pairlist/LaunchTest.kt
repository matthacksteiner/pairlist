package app.pairlist

import app.pairlist.shared.View
import kotlinx.datetime.LocalDate
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LaunchTest {
	private val day = LocalDate(2026, 12, 14)

	@Test fun parsesAndRoundTrips() {
		val all = listOf(Launch.OpenTask(12), Launch.NewTask("inbox"), Launch.NewTask("project:3"), Launch.OpenView("today"), Launch.Speak)
		assertEquals(Launch.OpenTask(12), parseLaunch("pairlist://task/12"))
		assertEquals(Launch.NewTask("project:3"), parseLaunch("pairlist://new/project:3"))
		assertEquals(Launch.OpenView("upcoming"), parseLaunch("pairlist://view/upcoming"))
		for (l in all) assertEquals(l, parseLaunch(launchUri(l)))
	}

	@Test fun rejectsAnythingElse() {
		for (uri in listOf(
			null, "", "https://x/task/1", "pairlist://task/abc", "pairlist://task/-1", "pairlist://task/0",
			"pairlist://task/1/2", "pairlist://task/1?x=1", "pairlist://task/1#x", "pairlist://view/calendar",
			"pairlist://new/project:abc", "pairlist://new/project:0", "pairlist://other/1", "pairlist://task/", "pairlist://speak/today",
		)) assertNull(parseLaunch(uri), uri)
	}

	@Test fun newTaskDependsOnlyOnTheWidgetList() {
		assertEquals("2026-12-14", newTaskFor(View.Today, day).due)
		assertEquals("2026-12-14", newTaskFor(View.Upcoming, day).due)
		newTaskFor(View.ProjectView(3), day).let { assertEquals(3L, it.p); assertEquals("", it.due) }
		newTaskFor(View.Inbox, day).let { assertEquals(0L, it.p); assertEquals("", it.due) }
	}
}
