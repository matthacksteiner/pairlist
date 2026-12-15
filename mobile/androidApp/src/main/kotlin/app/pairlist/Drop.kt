package app.pairlist

import app.pairlist.shared.Task
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

// Order and section after a drop, like planDrop in public/extras.js.
data class Drop(val ids: List<Long>, val section: String)

// Whether the dragged task may land there at all. Top-level project tasks may change section, subtasks stay with their parent.
fun canDrop(source: Task, target: Task?, header: String?): Boolean {
	val crossable = source.parent == 0L && source.p != 0L
	return when {
		target == null -> header != null && crossable
		target.id == source.id -> false
		else -> target.p == source.p && target.parent == source.parent && (target.section == source.section || crossable)
	}
}

// [target] is the task under the finger; without one, [header] names the section header, which puts the task on top.
// Null means nothing would change or the drop is not allowed; canDrop tells the two apart.
fun planDrop(tasks: List<Task>, source: Task, target: Task?, header: String?, after: Boolean): Drop? {
	if (!canDrop(source, target, header)) return null
	val section = target?.section ?: header ?: return null
	val group = tasks.filter { it.p == source.p && it.parent == source.parent && it.section == section }
	val ids = group.map { it.id }.filter { it != source.id }.toMutableList()
	ids.add(if (target == null) 0 else ids.indexOf(target.id) + if (after) 1 else 0, source.id)
	if (section == source.section && ids == group.map { it.id }) return null
	return Drop(ids, section)
}

// The task the dragged one is compared with when the pointer is over [hovered]: the hovered row itself or its ancestor
// that sits in the dragged task's group. Null for rows of any other group, which are not a target.
fun siblingOf(tasks: List<Task>, source: Task, hovered: Task): Task? {
	val byId = tasks.associateBy { it.id }
	var task = hovered
	repeat(tasks.size + 1) {
		if (task.parent == source.parent) return task
		task = byId[task.parent] ?: return null
	}
	return null
}

// The task and everything below it.
fun subtreeIds(tasks: List<Task>, root: Long): Set<Long> {
	val ids = mutableSetOf(root)
	while (ids.addAll(tasks.filter { it.parent in ids }.map { it.id })) Unit
	return ids
}

// A task with its subtree is one target: the pointer decides before or after by the middle of the whole thing.
fun isAfter(y: Float, top: Float, bottom: Float) = y > (top + bottom) / 2f

// Keyboard and accessibility move by one step within the sibling group.
fun shift(ids: List<Long>, id: Long, to: Int): List<Long>? {
	val from = ids.indexOf(id)
	if (from < 0 || to == from || to !in ids.indices) return null
	return ids.toMutableList().apply { add(to, removeAt(from)) }
}

// The server's "save" needs every field, so a section move resends the task unchanged apart from the section.
fun sectionPayload(task: Task, section: String): JsonObject = buildJsonObject {
	put("id", task.id)
	put("v", task.v)
	put("title", task.title)
	put("notes", task.notes)
	put("labels", task.labels)
	put("p", task.p)
	put("section", section)
	put("parent", task.parent)
	put("assigned", task.assigned)
	put("priority", task.priority)
	put("due", task.due)
	put("alarm", task.alarm)
	put("repeat", task.repeat)
	put("interval", task.interval)
	put("fromDone", task.fromDone)
	put("zone", task.zone)
}
