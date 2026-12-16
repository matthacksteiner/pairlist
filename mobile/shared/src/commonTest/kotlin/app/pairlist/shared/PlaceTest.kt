package app.pairlist.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PlaceTest {
	private val shop = Place("Shop", 47.26, 11.39, 250, false)
	private fun task(id: Long, place: Place? = shop, assigned: Long = 0, done: Int = 0) =
		Task(id, place = place?.encoded().orEmpty(), assigned = assigned, done = done)

	@Test fun readsWhatTheServerStores() {
		assertEquals(shop, placeOf(Task(1, place = """{"name":"Shop","lat":47.26,"lon":11.39,"radius":250,"leave":false}""")))
		// Whole numbers come without a decimal point.
		assertEquals(47.0, placeOf(Task(1, place = """{"name":"Shop","lat":47,"lon":11,"radius":250,"leave":true}"""))?.lat)
		assertNull(placeOf(Task(1)))
		assertNull(placeOf(Task(1, place = "{}")))
		assertNull(placeOf(Task(1, place = "broken")))
	}

	@Test fun watchesOwnOpenTasksOnly() {
		val state = State(Me(1, "one"), tasks = listOf(task(1), task(2, assigned = 2), task(3, done = 1), task(4, assigned = 1), task(5, place = null)))
		assertEquals(setOf(4L, 1L), watched(state).keys)
		assertEquals(100, watched(State(Me(1, "one"), tasks = List(120) { task(it + 1L) })).size)
	}

	@Test fun offersEachPlaceOnce() {
		val home = Place("Home", 47.0, 11.0, 100, true)
		assertEquals(listOf("Shop", "Home"), knownPlaces(State(Me(1, "one"), tasks = listOf(task(1), task(2), task(3, home)))).map { it.name })
	}
}
