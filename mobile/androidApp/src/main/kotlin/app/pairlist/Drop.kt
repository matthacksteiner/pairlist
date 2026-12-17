package app.pairlist

import app.pairlist.shared.Task
import app.pairlist.shared.descendants
import app.pairlist.shared.sorted

// A line of the list from top to bottom: a task with its depth, or a section header (no task).
data class ListEntry(val task: Task?, val section: String, val depth: Int = 0)

// Where a task ends up: its new siblings in order, their section and their parent.
data class Drop(val ids: List<Long>, val section: String, val parent: Long = 0)

// Todoist's limit. Deeper tasks from elsewhere keep their place.
internal const val DEEPEST = 4

// Completed subtasks stay below their open parent, but are no place to land next to.
private fun open(entry: ListEntry) = entry.task?.done != 1

// How far a task may be indented at [index]: at most one step below the task above it, and never less than the task
// after it, which would otherwise end up under the wrong parent. Same rule as Todoist.
fun depths(entries: List<ListEntry>, index: Int, deepest: Int = DEEPEST): IntRange {
	val above = entries.take(index).lastOrNull(::open)?.takeIf { it.task != null } ?: return 0..0
	val least = entries.drop(index).firstOrNull(::open)?.takeIf { it.task != null }?.depth ?: 0
	return least..maxOf(least, minOf(above.depth + 1, deepest))
}

// [entries] is the list without the dragged task and its subtasks, [index] the gap it is dropped into.
fun planDrop(entries: List<ListEntry>, source: Task, index: Int, depth: Int): Drop {
	val above = entries.take(index).filter(::open)
	val section = above.lastOrNull { it.task == null }?.section.orEmpty()
	val parent = if (depth == 0) 0 else above.takeLastWhile { it.task != null }.lastOrNull { it.depth < depth }?.task?.id ?: 0
	// A task whose parent is not in the list shows on root level but has other siblings, so it does not count.
	fun siblings(list: List<ListEntry>) = list.mapNotNull { it.task }.filter { it.parent == parent && it.section == section }.map { it.id }
	return Drop(siblings(above) + source.id + siblings(entries.drop(index).filter(::open)), section, parent)
}

// The order of the open subtasks of [parent] with the task [id] as the last one.
fun behind(tasks: List<Task>, parent: Long, id: Long): List<Long> =
	sorted(tasks.filter { it.parent == parent && it.done == 0 && it.id != id }, true).map { it.id } + id

// The task and everything below it.
fun subtreeIds(tasks: List<Task>, root: Long): Set<Long> = descendants(tasks, root).map { it.id }.toSet() + root

// Keyboard and accessibility move by one step within the sibling group.
fun shift(ids: List<Long>, id: Long, to: Int): List<Long>? {
	val from = ids.indexOf(id)
	if (from < 0 || to == from || to !in ids.indices) return null
	return ids.toMutableList().apply { add(to, removeAt(from)) }
}
