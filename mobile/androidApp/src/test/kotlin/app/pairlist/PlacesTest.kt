package app.pairlist

import app.pairlist.shared.Place
import app.pairlist.shared.encoded
import org.junit.Assert.assertEquals
import org.junit.Test

class PlacesTest {
	private val shop = Place("Shop", 47.26, 11.39, 250, false)
	private val home = shop.copy(name = "Home")
	private fun key(id: Long, place: Place) = "$id:${place.encoded()}"

	@Test fun registersOnlyWhatChanged() {
		val old = setOf(key(1, shop), key(2, shop), key(-3, shop))
		// 1 stays, 2 moves to another place, -3 was synced and is now 4.
		assertEquals(PlacePlan(listOf("-3"), mapOf(2L to home, 4L to shop)), placeDiff(old, mapOf(1L to shop, 2L to home, 4L to shop)))
		assertEquals(PlacePlan(emptyList(), emptyMap()), placeDiff(setOf(key(1, shop)), mapOf(1L to shop)))
		assertEquals(PlacePlan(listOf("1"), emptyMap()), placeDiff(setOf(key(1, shop)), emptyMap()))
	}
}
