package app.pairlist

import app.pairlist.shared.Task
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DropTest {
	private fun task(id: Long, section: String = "", parent: Long = 0, p: Long = 1) = Task(id, p = p, parent = parent, section = section)
	private val a = task(1)
	private val b = task(2)
	private val c = task(3, "Küche")
	private val d = task(4, "Küche")
	private val child = task(5, "Küche", 3)
	private val tasks = listOf(a, b, c, d, child)

	@Test fun reordersWithinASection() {
		assertEquals(Drop(listOf(2, 1), ""), planDrop(tasks, a, b, null, true))
		assertNull(planDrop(tasks, a, b, null, false))
	}

	@Test fun movesOntoARowInAnotherSection() {
		assertEquals(Drop(listOf(3, 1, 4), "Küche"), planDrop(tasks, a, c, null, true))
		assertEquals(Drop(listOf(4, 1, 2), ""), planDrop(tasks, d, a, null, false))
	}

	@Test fun dropsOnASectionHeaderAtTheTop() {
		assertEquals(Drop(listOf(1, 3, 4), "Küche"), planDrop(tasks, a, null, "Küche", true))
		assertNull(planDrop(tasks, c, null, "Küche", true))
		assertEquals(Drop(listOf(4, 3), "Küche"), planDrop(tasks, d, null, "Küche", true))
	}

	@Test fun subtasksAndInboxTasksStayInTheirGroup() {
		assertNull(planDrop(tasks, child, a, null, true))
		assertNull(planDrop(tasks, child, null, "", true))
		val inbox = listOf(task(6, p = 0), task(7, "x", p = 0))
		assertNull(planDrop(inbox, inbox[0], null, "x", true))
		assertNull(planDrop(inbox, inbox[0], inbox[1], null, true))
		assertNull(planDrop(tasks + task(8, p = 2), a, task(8, p = 2), null, true))
	}

	@Test fun shiftsByOneStep() {
		assertEquals(listOf(2L, 1L, 3L), shift(listOf(1, 2, 3), 1, 1))
		assertNull(shift(listOf(1, 2, 3), 1, -1))
		assertNull(shift(listOf(1, 2, 3), 3, 3))
	}

	@Test fun sectionPayloadKeepsTheTask() {
		val payload = sectionPayload(Task(9, title = "Rollos ölen", p = 1, v = 4, section = "Wartung", zone = "Europe/Vienna"), "Küche")
		assertEquals("\"Küche\"", payload["section"].toString())
		assertEquals("4", payload["v"].toString())
		assertEquals("\"Rollos ölen\"", payload["title"].toString())
		assertEquals("\"Europe/Vienna\"", payload["zone"].toString())
	}
}
