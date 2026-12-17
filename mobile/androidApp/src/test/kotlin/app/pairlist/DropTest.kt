package app.pairlist

import app.pairlist.shared.Task
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DropTest {
	private fun task(id: Long, section: String = "", parent: Long = 0) = Task(id, p = 1, parent = parent, section = section)
	private fun row(task: Task, depth: Int = 0) = ListEntry(task, task.section, depth)
	private val source = task(9)

	// 1, 2, Küche: 3 > 5 > 6, 4, empty section Bad
	private val entries = listOf(
		row(task(1)), row(task(2)),
		ListEntry(null, "Küche"), row(task(3, "Küche")), row(task(5, "Küche", 3), 1), row(task(6, "Küche", 5), 2), row(task(4, "Küche")),
		ListEntry(null, "Bad"),
	)

	@Test fun dropsIntoAGapBetweenSiblings() {
		assertEquals(Drop(listOf(9, 1, 2), ""), planDrop(entries, source, 0, 0))
		assertEquals(Drop(listOf(1, 9, 2), ""), planDrop(entries, source, 1, 0))
		assertEquals(Drop(listOf(3, 9, 4), "Küche"), planDrop(entries, source, 6, 0))
	}

	@Test fun theHeaderAboveDecidesTheSection() {
		assertEquals(Drop(listOf(1, 2, 9), ""), planDrop(entries, source, 2, 0))
		assertEquals(Drop(listOf(9, 3, 4), "Küche"), planDrop(entries, source, 3, 0))
		assertEquals(Drop(listOf(9), "Bad"), planDrop(entries, source, 8, 0))
	}

	@Test fun theDepthDecidesTheParent() {
		assertEquals(Drop(listOf(9), "", 1), planDrop(entries, source, 1, 1))
		assertEquals(Drop(listOf(9, 5), "Küche", 3), planDrop(entries, source, 4, 1))
		assertEquals(Drop(listOf(5, 9), "Küche", 3), planDrop(entries, source, 6, 1))
		assertEquals(Drop(listOf(6, 9), "Küche", 5), planDrop(entries, source, 6, 2))
		assertEquals(Drop(listOf(9), "Küche", 6), planDrop(entries, source, 6, 3))
	}

	@Test fun aTaskWithAHiddenParentIsNoSibling() {
		val list = listOf(row(task(1)), row(task(7, parent = 99)), row(task(2)))
		assertEquals(Drop(listOf(1, 9, 2), ""), planDrop(list, source, 2, 0))
	}

	@Test fun depthStaysBetweenItsNeighbours() {
		assertEquals(0..0, depths(entries, 0))
		assertEquals(0..1, depths(entries, 1))
		assertEquals(0..1, depths(entries, 2))
		// Right below a header there is nothing to hang it under.
		assertEquals(0..0, depths(entries, 3))
		// Between a task and its subtask only the subtask's level keeps the tree intact.
		assertEquals(1..1, depths(entries, 4))
		assertEquals(2..2, depths(entries, 5))
		assertEquals(0..3, depths(entries, 6))
		assertEquals(0..0, depths(entries, 8))
	}

	@Test fun depthEndsAtTodoistsLimit() {
		val deep = (0..5).map { row(task(it + 1L, parent = it.toLong()), it) }
		assertEquals(4..4, depths(deep, 4))
		assertEquals(5..5, depths(deep, 5))
		assertEquals(0..4, depths(deep, 6))
	}

	@Test fun subtreeHoldsEveryLevel() {
		assertEquals(setOf(3L, 5L, 6L), subtreeIds(entries.mapNotNull { it.task }, 3))
	}

	@Test fun underAFoldedTaskItGoesToTheEnd() {
		val tasks = listOf(task(1), task(2, parent = 1).copy(pos = 1), task(3, parent = 1).copy(pos = 0), task(4, parent = 1).copy(done = 1), task(9))
		assertEquals(listOf<Long>(3, 2, 9), behind(tasks, 1, 9))
	}

	@Test fun shiftsByOneStep() {
		assertEquals(listOf(2L, 1L, 3L), shift(listOf(1, 2, 3), 1, 1))
		assertNull(shift(listOf(1, 2, 3), 1, -1))
		assertNull(shift(listOf(1, 2, 3), 3, 3))
	}

	@Test fun completedSubtasksAreNoPlaceToLandNextTo() {
		// 1 > 2 (open), 3 (completed), then 4
		val list = listOf(row(task(1)), row(task(2, parent = 1), 1), row(task(3, parent = 1).copy(done = 1), 1), row(task(4)))
		assertEquals(0..2, depths(list, 3))
		assertEquals(0..2, depths(list, 2))
		assertEquals(Drop(listOf(2, 9), "", 1), planDrop(list, source, 3, 1))
		assertEquals(Drop(listOf(9), "", 2), planDrop(list, source, 3, 2))
		assertEquals(Drop(listOf(1, 9, 4), ""), planDrop(list, source, 3, 0))
	}

	@Test fun aLowerLimitKeepsItHigher() {
		assertEquals(0..2, depths(entries, 6, 2))
		assertEquals(0..0, depths(entries, 1, 0))
	}
}
