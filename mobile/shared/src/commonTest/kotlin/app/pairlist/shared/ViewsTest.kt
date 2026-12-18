package app.pairlist.shared

import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals

class ViewsTest {
	private val today = LocalDate(2026, 12, 14)
	private val me = Me(1, "me")
	private val projects = listOf(Project(10, "Home"), Project(11, "Work"))

	private fun state(
		tasks: List<Task>,
		sections: List<Section> = emptyList(),
		history: List<History> = emptyList(),
		notices: List<Notice> = emptyList(),
	) = State(me = me, projects = projects, sections = sections, tasks = tasks, history = history, notices = notices)

	private fun ids(
		s: State,
		v: View,
		filter: Filter = Filter(),
		query: String = "",
		date: LocalDate = today,
	) = visible(s, v, today, date, filter, query).map { it.id }

	@Test
	fun inboxAndProjectViews() {
		val s = state(listOf(Task(1, p = 0), Task(2, p = 10), Task(3, p = 0, done = 1)))
		assertEquals(listOf(1L), ids(s, View.Inbox))
		assertEquals(listOf(2L), ids(s, View.ProjectView(10)))
	}

	@Test
	fun knowsWhetherANewTaskShowsInTheView() {
		val s = state(emptyList())
		fun seen(t: Task, v: View, filter: Filter = Filter(), query: String = "") = shows(s, t, v, today, today, filter, query)
		val dated = Task(1, title = "Call Simon", due = "2026-12-14")
		assertEquals(listOf(true, true, true), listOf(View.Today, View.Inbox, View.Upcoming).map { seen(dated, it) })
		assertEquals(false, seen(dated.copy(due = ""), View.Today))
		assertEquals(false, seen(dated.copy(due = "2026-12-15"), View.Today))
		assertEquals(false, seen(dated.copy(p = 10), View.Inbox))
		assertEquals(true, seen(dated.copy(p = 10), View.ProjectView(10)))
		assertEquals(false, seen(dated, View.Browse))
		assertEquals(false, seen(dated, View.Filters, Filter(priority = 1)))
		assertEquals(false, seen(dated, View.Search, query = "milk"))
	}

	@Test
	fun todayIncludesOverdueButNotUndated() {
		val s = state(
			listOf(
				Task(1, due = "2026-12-10"),
				Task(2, due = "2026-12-14"),
				Task(3, due = "2026-12-15"),
				Task(4, due = ""),
				Task(5, due = "2026-12-10", done = 1),
			),
		)
		assertEquals(listOf(1L, 2L), ids(s, View.Today))
	}

	@Test
	fun upcomingExcludesUndatedAndIncludesTodayAndPast() {
		val s = state(
			listOf(
				Task(1, due = ""),
				Task(2, due = "2026-12-14"),
				Task(3, due = "2026-12-20"),
				Task(4, due = "2026-12-01"),
			),
		)
		// JS compares strings: "" >= today is false, "2026-12-01" >= today is false.
		assertEquals(listOf(2L, 3L), ids(s, View.Upcoming))
	}

	@Test
	fun calendarLeavesOutDoneTasks() {
		val s = state(
			listOf(
				Task(1, due = "2026-12-20"),
				Task(2),
				Task(3, done = 1),
				Task(4, due = "2026-12-20", done = 1),
			),
		)
		assertEquals(listOf(1L), ids(s, View.Calendar, date = LocalDate(2026, 12, 20)))
		assertEquals(emptyList(), ids(s, View.Activity))
	}

	@Test
	fun searchCoversAllFieldsAndDoneTasks() {
		val s = state(
			listOf(
				Task(1, title = "Buy MILK"),
				Task(2, notes = "ask about milk"),
				Task(3, section = "Milkroom", p = 10),
				Task(4, labels = "dairy milky"),
				Task(5, p = 11),
				Task(6, title = "milk", done = 1),
				Task(7, title = "bread"),
			),
		)
		assertEquals(listOf(1L, 2L, 3L, 4L, 6L), ids(s, View.Search, query = "Milk"))
		assertEquals(listOf(5L), ids(s, View.Search, query = "work"))
		assertEquals(7, ids(s, View.Search, query = "").size)
	}

	@Test
	fun filtersCombine() {
		val s = state(
			listOf(
				Task(1, p = 10, priority = 1, assigned = 1, labels = "a b", due = "2026-12-01"),
				Task(2, p = 10, priority = 1, assigned = 2, labels = "a", due = ""),
				Task(3, p = 0, priority = 2, assigned = 0, labels = "b"),
				Task(4, p = 11, priority = 1, assigned = 1, labels = "ab", due = "2026-12-20"),
				Task(5, p = 10, priority = 1, assigned = 1, labels = "a", done = 1),
			),
		)
		assertEquals(listOf(1L, 2L, 3L, 4L), ids(s, View.Filters))
		assertEquals(listOf(3L), ids(s, View.Filters, Filter(scope = 0)))
		assertEquals(listOf(1L, 2L), ids(s, View.Filters, Filter(scope = 10)))
		assertEquals(listOf(1L, 2L, 4L), ids(s, View.Filters, Filter(priority = 1)))
		assertEquals(listOf(1L, 4L), ids(s, View.Filters, Filter(person = "me")))
		assertEquals(listOf(2L), ids(s, View.Filters, Filter(person = "other")))
		assertEquals(listOf(3L), ids(s, View.Filters, Filter(person = "none")))
		assertEquals(listOf(1L, 2L), ids(s, View.Filters, Filter(tag = "a")))
		assertEquals(listOf(1L), ids(s, View.Filters, Filter(due = "overdue")))
		assertEquals(listOf(2L, 3L), ids(s, View.Filters, Filter(due = "none")))
		assertEquals(listOf(1L), ids(s, View.Filters, Filter(scope = 10, priority = 1, person = "me", tag = "b", due = "overdue")))
		// Filter only applies to the Filters view.
		assertEquals(listOf(3L), ids(s, View.Inbox, Filter(priority = 9)))
	}

	@Test
	fun sortingUsesPosOnlyWhenManual() {
		val a = Task(1, due = "2026-12-20", priority = 1, pos = 2)
		val b = Task(2, due = "2026-12-10", priority = 4, pos = 1)
		val c = Task(3, due = "", priority = 1)
		val d = Task(4, due = "2026-12-10", priority = 2, done = 1, pos = 0)
		assertEquals(listOf(2L, 1L, 3L, 4L), sorted(listOf(a, b, c, d), manual = true).map { it.id })
		assertEquals(listOf(2L, 1L, 3L, 4L), sorted(listOf(c, d, a, b), manual = true).map { it.id })
		assertEquals(listOf(2L, 1L, 3L, 4L), sorted(listOf(a, b, c, d), manual = false).map { it.id })
		// without manual: due, then priority; undated last
		val e = Task(5, due = "2026-12-10", priority = 1, pos = 9)
		assertEquals(listOf(5L, 2L), sorted(listOf(b, e), manual = false).map { it.id })
		assertEquals(listOf(2L, 5L), sorted(listOf(b, e), manual = true).map { it.id })
	}

	@Test
	fun treeNestsAndOrphansGoToRoot() {
		val tasks = listOf(
			Task(1), Task(2, parent = 1), Task(3, parent = 2), Task(4, parent = 99), Task(5, parent = 1),
		)
		val roots = tree(tasks)
		assertEquals(listOf(1L, 4L), roots.map { it.task.id })
		assertEquals(listOf(2L, 5L), roots[0].children.map { it.task.id })
		assertEquals(listOf(3L), roots[0].children[0].children.map { it.task.id })
	}

	@Test
	fun groupedFollowsSectionOrderAndDropsUnknownSections() {
		val s = state(
			emptyList(),
			sections = listOf(Section(10, "Zeta"), Section(11, "Other"), Section(10, "Alpha")),
		)
		val nodes = tree(
			listOf(
				Task(1, section = "Alpha"),
				Task(2, section = ""),
				Task(3, section = "Zeta"),
				Task(4, section = "Gone"),
				Task(5, section = "Alpha"),
			),
		)
		val g = grouped(s, 10, nodes)
		assertEquals(listOf("", "Zeta", "Alpha"), g.map { it.first })
		assertEquals(listOf(2L), g[0].second.map { it.task.id })
		assertEquals(listOf(3L), g[1].second.map { it.task.id })
		assertEquals(listOf(1L, 5L), g[2].second.map { it.task.id })
	}

	@Test
	fun counts() {
		val s = state(
			listOf(
				Task(1, due = "2026-12-01"),
				Task(2, due = "2026-12-14", p = 10),
				Task(3, due = "2026-12-20"),
				Task(4, done = 1),
			),
		)
		assertEquals(2, count(s, View.Today, today))
		assertEquals(2, count(s, View.Upcoming, today))
		assertEquals(2, count(s, View.Inbox, today))
		assertEquals(1, count(s, View.ProjectView(10), today))
		assertEquals(1, count(s, View.Calendar, today))
		assertEquals(1, count(s, View.Calendar, today, LocalDate(2026, 12, 20)))
		assertEquals(0, count(s, View.Calendar, today, LocalDate(2026, 12, 21)))
		assertEquals(0, count(s, View.Search, today))
		assertEquals(0, count(s, View.Filters, today))
		assertEquals(0, count(s, View.Activity, today))
	}

	@Test
	fun todayProgressCountsRepeatAndCompleteOfTodayWithoutOpenTodayTasks() {
		val zone = TimeZone.of("Europe/Vienna")
		// 2026-12-14 12:00 Vienna = 11:00 UTC; 2026-12-14 00:30 Vienna = 2026-12-13 23:30 UTC
		val noon = 1797246000000L
		val justAfterMidnightVienna = noon - 11L * 3600_000 - 30L * 60_000
		val yesterday = noon - 24L * 3600_000
		val s = state(
			tasks = listOf(Task(1, due = "2026-12-14"), Task(2, due = "2026-12-10")),
			history = listOf(
				History(1, task = 100, action = "complete", created = noon),
				History(2, task = 101, action = "repeat", created = justAfterMidnightVienna),
				History(3, task = 100, action = "complete", created = noon),
				History(4, task = 102, action = "complete", created = yesterday),
				History(5, task = 103, action = "create", created = noon),
				History(6, task = 1, action = "complete", created = noon),
			),
		)
		assertEquals(Progress(done = 2, open = 2), todayProgress(s, today, zone))
	}

	@Test
	fun todayProgressLeavesOutATaskReopenedAfterItsCompletion() {
		val zone = TimeZone.of("Europe/Vienna")
		val noon = 1797246000000L
		val reopened = state(
			tasks = emptyList(),
			history = listOf(
				History(2, task = 100, action = "reopen", created = noon),
				History(1, task = 100, action = "complete", created = noon),
			),
		)
		assertEquals(Progress(done = 0, open = 0), todayProgress(reopened, today, zone))
		val completedAgain = state(
			tasks = emptyList(),
			history = listOf(
				History(4, task = 101, action = "complete", created = noon),
				History(3, task = 101, action = "reopen", created = noon),
			),
		)
		assertEquals(Progress(done = 1, open = 0), todayProgress(completedAgain, today, zone))
	}

	@Test
	fun emptyProgress() {
		assertEquals(Progress(0, 0), todayProgress(state(emptyList()), today, TimeZone.UTC))
	}

	@Test
	fun completedTasksOfTheShownProjectOnly() {
		val s = state(listOf(Task(1, p = 10), Task(2, p = 10, done = 1), Task(3, p = 11, done = 1), Task(4, done = 1)))
		fun ids(view: View) = visible(s, view, today, today, Filter(), "", withDone = true).map { it.id }
		assertEquals(listOf(1L, 2L), ids(View.ProjectView(10)))
		assertEquals(listOf(4L), ids(View.Inbox))
		assertEquals(emptyList(), ids(View.Today))
	}

	@Test
	fun todayListsWhatWasCompletedToday() {
		val zone = TimeZone.of("Europe/Vienna")
		val noon = 1797246000000L
		val midnight = noon - 12L * 3600_000
		val s = state(listOf(Task(1, due = "2026-12-14"), Task(2, p = 10, done = 1, doneAt = midnight), Task(3, due = "2026-12-14", done = 1, doneAt = midnight - 1),
			Task(4, due = "2026-12-20", done = 1, doneAt = noon), Task(5, due = "2026-12-14", done = 1)))
		fun ids(withDone: Boolean) = visible(s, View.Today, today, today, Filter(), "", withDone, zone).map { it.id }
		assertEquals(listOf(1L, 2L, 4L), ids(true))
		assertEquals(listOf(1L), ids(false))
	}

	@Test
	fun completedTasksComeLastWithTheNewestFirst() {
		val tasks = listOf(Task(1, done = 1, doneAt = 5, pos = 0), Task(2, pos = 1), Task(3, done = 1, doneAt = 9, pos = 2), Task(4, pos = 0))
		assertEquals(listOf(4L, 2L, 3L, 1L), sorted(tasks, true).map { it.id })
	}

	@Test
	fun anOpenTaskNeverHangsBelowACompletedOne() {
		val nodes = tree(listOf(Task(1, done = 1), Task(2, parent = 1), Task(3, parent = 1, done = 1), Task(4), Task(5, parent = 4, done = 1)))
		assertEquals(listOf(1L to listOf(3L), 2L to emptyList(), 4L to listOf(5L)), nodes.map { n -> n.task.id to n.children.map { it.task.id } })
	}
}
