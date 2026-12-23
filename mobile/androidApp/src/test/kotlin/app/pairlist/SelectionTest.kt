package app.pairlist

import app.pairlist.shared.Task
import app.pairlist.shared.idArray
import app.pairlist.ui.allOrNone
import app.pairlist.ui.kept
import app.pairlist.ui.namedBelow
import app.pairlist.ui.sharedDay
import app.pairlist.ui.toggled
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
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

	@Test fun theDayAllShareOrNone() {
		assertEquals("2026-12-24", sharedDay(listOf(Task(1, due = "2026-12-24"), Task(2, due = "2026-12-24"))))
		assertEquals("", sharedDay(listOf(Task(1, due = "2026-12-24"), Task(2, due = "2026-12-28"))))
		assertEquals("", sharedDay(listOf(Task(1, due = "2026-12-24"), Task(2))))
		assertEquals("", sharedDay(emptyList()))
	}

	@Test fun theQuestionCountsTheNamedSubtasks() {
		fun payload(vararg below: Long) = buildJsonObject { put("below", idArray(below.toList())) }
		assertEquals(3, namedBelow(listOf(payload(2, 3), payload(), payload(5))))
		assertEquals(0, namedBelow(emptyList()))
	}
}
