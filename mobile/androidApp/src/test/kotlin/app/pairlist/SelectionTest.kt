package app.pairlist

import app.pairlist.ui.allOrNone
import app.pairlist.ui.kept
import app.pairlist.ui.toggled
import org.junit.Test
import kotlin.test.assertEquals

class SelectionTest {
	@Test fun aTapAddsAndRemoves() {
		assertEquals(setOf(1L, 2L), toggled(setOf(1), 2))
		assertEquals(emptySet(), toggled(setOf(1), 1))
	}

	@Test fun allTakesTheListAndThenClearsIt() {
		assertEquals(setOf(1L, 2L), allOrNone(setOf(1), listOf(1, 2)))
		assertEquals(emptySet(), allOrNone(setOf(1, 2), listOf(1, 2)))
	}

	@Test fun whatLeavesTheListLeavesTheSelection() {
		assertEquals(setOf(2L), kept(setOf(1, 2), listOf(2, 3)))
	}
}
