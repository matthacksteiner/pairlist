package app.pairlist

import app.pairlist.shared.*
import kotlinx.datetime.LocalDate
import org.junit.Test
import kotlin.test.assertEquals

class WidgetListTest {
	private val today = LocalDate(2026, 12, 14)
	private fun state(me: Long = 1, projects: List<Long> = listOf(7), tasks: List<Task> = emptyList()) =
		State(Me(me, "A"), projects = projects.map { Project(it, "P$it") }, tasks = tasks)

	@Test fun unknownKeysFallBackToToday() {
		val s = state()
		assertEquals(View.Today, widgetView(null, s))
		assertEquals(View.Today, widgetView("nonsense", s))
		// Placed before favorites became projects.
		assertEquals(View.Today, widgetView("favorites", s))
		assertEquals(View.Today, widgetView("project:99", s))
		assertEquals(View.Today, widgetView("project:7", null))
		assertEquals(View.ProjectView(7), widgetView("project:7", s))
	}

	@Test fun keysRoundTrip() {
		val s = state()
		for (v in listOf(View.Inbox, View.Today, View.Upcoming, View.ProjectView(7)))
			assertEquals(v, widgetView(widgetKey(v), s))
	}

	@Test fun storedListBelongsToOneAccount() {
		val stored = storedKey("https://a", 1, View.ProjectView(7))
		assertEquals(View.ProjectView(7), storedView(stored, "https://a", state()))
		assertEquals(View.Today, storedView(stored, "https://b", state()))
		assertEquals(View.Today, storedView(stored, "https://a", state(me = 2)))
		assertEquals(View.Today, storedView(null, "https://a", state()))
		assertEquals(View.Today, storedView("garbage", "https://a", state()))
		assertEquals(View.Today, storedView("project:7", "https://a", state()))
		// A fixed view chosen while signed out still applies after sign-in.
		assertEquals(View.Inbox, storedView(storedKey("", 0, View.Inbox), "https://a", state()))
	}

	@Test fun todayRowsAreOpenAndDue() {
		val s = state(tasks = listOf(
			Task(1, due = "2026-12-13"),
			Task(2, due = "2026-12-14", done = 1),
			Task(3, due = "2026-12-15"),
			Task(4),
		))
		assertEquals(listOf(1L), widgetTasks(s, View.Today, today).map { it.id })
	}

	@Test fun inboxFollowsManualOrder() {
		val s = state(tasks = listOf(Task(1, pos = 2), Task(2, pos = 1)))
		assertEquals(listOf(2L, 1L), widgetTasks(s, View.Inbox, today).map { it.id })
	}

	@Test fun choicesListFixedViewsThenProjects() {
		assertEquals(listOf(View.Inbox, View.Today, View.Upcoming), widgetChoices(null))
		assertEquals(
			listOf(View.Inbox, View.Today, View.Upcoming, View.ProjectView(5), View.ProjectView(3)),
			widgetChoices(state(projects = listOf(5, 3))),
		)
	}

	@Test fun sessionMustMatch() {
		val s = state()
		val settings = Settings(server = "https://a")
		assertEquals(true, sameSession("https://a", 1, settings, s, true))
		assertEquals(false, sameSession("https://b", 1, settings, s, true))
		assertEquals(false, sameSession("https://a", 2, settings, s, true))
		assertEquals(false, sameSession("https://a", 1, settings, null, true))
		assertEquals(false, sameSession("https://a", 1, settings, s, false))
	}
}
