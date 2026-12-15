package app.pairlist

import app.pairlist.shared.Task
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

// Order and section after a drop, like planDrop in public/extras.js.
data class Drop(val ids: List<Long>, val section: String)

// [target] is the task under the finger; without one, [header] names the section header, which puts the task on top.
// Top-level project tasks may change section; subtasks stay with their parent. Null means nothing would change.
fun planDrop(tasks: List<Task>, source: Task, target: Task?, header: String?, after: Boolean): Drop? {
	if (target?.id == source.id) return null
	val crossable = source.parent == 0L && source.p != 0L
	val section = target?.section ?: header ?: return null
	if (target == null && !crossable) return null
	if (target != null && (target.p != source.p || target.parent != source.parent)) return null
	if (target != null && target.section != source.section && !crossable) return null
	val group = tasks.filter { it.p == source.p && it.parent == source.parent && it.section == section }
	val ids = group.map { it.id }.filter { it != source.id }.toMutableList()
	ids.add(if (target == null) 0 else ids.indexOf(target.id) + if (after) 1 else 0, source.id)
	if (section == source.section && ids == group.map { it.id }) return null
	return Drop(ids, section)
}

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
