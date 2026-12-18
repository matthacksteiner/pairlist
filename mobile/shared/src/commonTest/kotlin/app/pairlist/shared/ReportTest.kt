package app.pairlist.shared

import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals

class ReportTest {
	private val today = LocalDate(2026, 12, 16)
	private val zone = TimeZone.of("Europe/Vienna")

	@Test
	fun asksOnlyForWhatIsChosen() {
		assertEquals("{}", Report(kind = "").query(today, zone).toString())
		assertEquals("""{"actions":["complete","repeat"]}""", Report().query(today, zone).toString())
		// Seven days with today start on the 10th at midnight in Vienna.
		assertEquals("""{"p":0,"who":2,"actions":["create"],"since":1796857200000,"before":7}""",
			Report(0, 2, "create", 7).query(today, zone, 7).toString())
	}

	@Test
	fun filtersTheEventsOnTheDeviceLikeTheServer() {
		val midnight = 1797375600000
		val events = listOf(
			History(4, u = 1, p = 0, action = "complete", created = midnight),
			History(3, u = 2, p = 10, action = "repeat", created = midnight - 1),
			History(2, u = 2, p = 10, action = "edit", created = 5),
		)
		fun ids(r: Report) = events.filter { r.matches(it, today, zone) }.map { it.id }
		assertEquals(listOf(4L, 3L), ids(Report()))
		assertEquals(listOf(4L, 3L, 2L), ids(Report(kind = "")))
		assertEquals(listOf(4L), ids(Report(p = 0)))
		assertEquals(listOf(2L), ids(Report(p = 10, who = 2, kind = "edit")))
		assertEquals(listOf(4L), ids(Report(days = 1)))
		assertEquals(listOf(4L, 3L), ids(Report(days = 2)))
	}

	@Test
	fun theNewestPageKeepsOlderEventsBelowIt() {
		fun events(ids: LongProgression) = ids.map { History(it) }
		val known = events(60L downTo 1L)
		assertEquals((61L downTo 1L).toList(), newest(events(61L downTo 12L), known).map { it.id })
		// Some in between are missing, so loading goes on below the page.
		assertEquals((200L downTo 151L).toList(), newest(events(200L downTo 151L), known).map { it.id })
		// A page that is not full is everything there is.
		assertEquals(listOf(3L, 2L), newest(events(3L downTo 2L), known).map { it.id })
	}

	@Test
	fun forgetsProjectsAndPeopleThatAreGone() {
		val state = State(Me(1, "me"), projects = listOf(Project(10, "Home", owner = 1, partner = 2)))
		assertEquals(Report(10, 2), Report(10, 2).valid(state))
		assertEquals(Report(0, 1), Report(0, 1).valid(state))
		assertEquals(Report(null, null), Report(11, 3).valid(state))
		val trip = Project(12, "Trip", owner = 1, members = listOf(Member(2, "anna"), Member(3, "ben")))
		assertEquals(Report(12, 3), Report(12, 3).valid(State(Me(1, "me"), projects = listOf(trip))))
		// Without a shared project there is nobody to choose.
		assertEquals(Report(), Report(who = 1).valid(State(Me(1, "me"), projects = listOf(Project(10, "Home", owner = 1)))))
	}
}
