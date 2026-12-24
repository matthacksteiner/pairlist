package app.pairlist

import app.pairlist.shared.*
import app.pairlist.shared.State
import java.time.ZonedDateTime
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.*

// What the task sheet does to a task, like taskMenu in public/app.js.

// The server's "save" needs every field, so a change resends the whole task. Without an id it creates a new one.
fun taskPayload(task: Task): JsonObject = buildJsonObject {
	if (task.id != 0L) {
		put("id", task.id)
		put("v", task.v)
	} else put("anchor", task.anchor)
	put("title", task.title)
	put("notes", task.notes)
	put("labels", task.labels)
	put("place", task.place)
	put("card", task.card)
	put("p", task.p)
	put("section", task.section)
	put("parent", task.parent)
	put("assigned", task.assigned)
	put("priority", task.priority)
	put("due", task.due)
	put("alarm", task.alarm)
	put("repeat", task.repeat)
	put("interval", task.interval)
	put("fromDone", task.fromDone)
	put("until", task.until)
	put("zone", task.zone)
}

// The people of a shared project, nobody for a private one.
fun members(project: Project?): List<Long> = project?.takeIf { it.shared }?.people()?.map { it.id }.orEmpty()

// In the new place the task stands on its own, and only someone who can see it stays assigned.
fun movedTo(task: Task, project: Project?, section: String): Task = task.copy(p = project?.id ?: 0, section = section, parent = 0,
	assigned = if (task.assigned in members(project)) task.assigned else 0)

// Without a day there is nothing left to repeat.
fun onDay(task: Task, day: String): Task =
	task.copy(due = day, repeat = if (day.isEmpty()) "" else task.repeat, until = if (day.isEmpty()) "" else task.until)

// The picked tasks without those that come along with another picked one.
fun topmost(all: List<Task>, picked: List<Task>): List<Task> {
	val below = picked.flatMap { task -> descendants(all, task.id).map { it.id } }.toSet()
	return picked.filter { it.id !in below }
}

// A reminder in the past would go off at once.
fun copied(task: Task, parent: Long, now: Long): Task =
	task.copy(id = 0, v = 0, parent = parent, alarm = if (task.alarm > now) task.alarm else 0)

// The offered reminder times in order: in an hour, today at 18:00, tomorrow at 9:00. Null once it has passed.
fun reminderTimes(now: ZonedDateTime): List<ZonedDateTime?> {
	val day = now.toLocalDate()
	return listOf(now.plusHours(1), day.atTime(18, 0).atZone(now.zone), day.plusDays(1).atTime(9, 0).atZone(now.zone))
		.map { it.takeIf(now::isBefore) }
}

private fun State.task(id: Long) = tasks.find { it.id == id } ?: throw ApiError(404, "Task unavailable")

// Changes fields of the task as it is when the write runs.
suspend fun changeTask(id: Long, next: Task.() -> Task) {
	Repo.writeAll { state, add ->
		val task = state.task(id)
		val changed = task.next()
		if (changed != task) add("save", taskPayload(changed))
	}
}

// Only the server keeps an order, so tasks it does not have yet go without.
private suspend fun order(ids: List<Long>) {
	if (ids.size > 1 && ids.all { it > 0 }) Repo.online("order", buildJsonObject {
		put("accountId", Repo.state.value?.me?.id)
		put("ids", JsonArray(ids.map { JsonPrimitive(it) }))
	})
}

// New subtasks go to the end, in the order they were typed.
suspend fun placeLast(id: Long) {
	// It exists already, so a failed order only leaves it further up.
	try {
		val state = Repo.refresh() ?: return
		val task = state.task(id)
		order(sorted(state.tasks.filter { it.parent == task.parent && it.done == 0 && it.id != id }, true).map { it.id } + id)
	} catch (e: CancellationException) { throw e }
	catch (_: Exception) {}
}

// A new task with its subtasks in one write. Gives its reply, and whether all of them made it: once the task itself
// is there, a failure must not offer it for saving again.
suspend fun addWithSubtasks(payload: JsonObject, below: List<JsonObject>): kotlin.Pair<JsonObject, Boolean> {
	val before = Repo.state.value?.tasks.orEmpty().map { it.id }.toSet()
	val replies = try {
		Repo.writeAll { _, add ->
			val id = add("save", payload).getValue("id")
			// A new task goes on top of the others, so the last one is first.
			for (task in below.asReversed()) add("save", JsonObject(task + ("parent" to id)))
		}
	} catch (e: CancellationException) { throw e }
	catch (e: Exception) {
		val title = payload["title"]?.jsonPrimitive?.content
		val made = Repo.state.value?.tasks?.find { it.id !in before && it.parent == 0L && it.title == title } ?: throw e
		return buildJsonObject { put("id", made.id) } to false
	}
	// Without a place of their own they go by date and priority. They exist already, so a failed order only leaves it at that.
	try { order(replies.drop(1).asReversed().map { it.getValue("id").jsonPrimitive.long }) }
	catch (e: CancellationException) { throw e }
	catch (_: Exception) {}
	return replies.first() to true
}

// Copies the task with its open subtasks and puts the copy right below it. Comments and files stay behind.
suspend fun duplicate(id: Long) {
	val now = System.currentTimeMillis()
	// Copies with the same parent, as positions in the replies.
	val groups = mutableListOf<List<Int>>()
	var count = 0
	val ids = Repo.writeAll { state, add ->
		fun copy(t: Task, parent: Long): Int {
			val at = count++
			val made = add("save", taskPayload(copied(t, parent, now))).getValue("id").jsonPrimitive.long
			groups += sorted(state.tasks.filter { it.parent == t.id && it.done == 0 }, true).map { copy(it, made) }
			return at
		}
		state.task(id).let { copy(it, it.parent) }
	}.map { it.getValue("id").jsonPrimitive.long }
	if (ids.any { it <= 0 }) return
	// The copies exist already, so a failed order only leaves them further down.
	try {
		for (group in groups) order(group.map { ids[it] })
		val state = Repo.refresh() ?: return
		val task = state.task(id)
		order(sorted(state.tasks.filter { it.p == task.p && it.parent == task.parent && it.section == task.section && (it.done == 0 || it.id == id) }, true)
			.map { it.id }.filter { it != ids[0] }.flatMap { if (it == id) listOf(id, ids[0]) else listOf(it) })
	} catch (e: CancellationException) { throw e }
	catch (_: Exception) {}
}

// The server deletes a task only with all its subtasks, so they have to be named.
fun deletion(state: State, task: Task): JsonObject = buildJsonObject {
	put("id", task.id)
	put("v", task.v)
	put("below", idArray(descendants(state.tasks, task.id).map { it.id }))
}

// Opens the task and the subtasks that were completed along with it. They carry
// the same time, while the ids of those made offline change in a sync.
private fun reopen(state: State, add: (String, JsonObject) -> JsonObject, task: Task) {
	if (task.done != 0) add("toggle", buildJsonObject {
		put("id", task.id)
		put("v", task.v)
		put("below", idArray(descendants(state.tasks, task.id).filter { it.done != 0 && it.doneAt == task.doneAt }.map { it.id }))
	})
}

suspend fun reopen(id: Long) {
	Repo.writeAll { state, add -> reopen(state, add, state.task(id)) }
}

suspend fun reopenAll(ids: List<Long>) {
	Repo.writeAll { state, add -> for (task in state.tasks.filter { it.id in ids }) reopen(state, add, task) }
}

// Returns the tasks Undo can reopen. A recurring one that moved on would not get its previous date back.
suspend fun completeAll(ids: Set<Long>): List<Long> {
	var open = emptyList<Task>()
	val replies = Repo.writeAll { state, add ->
		val picked = state.tasks.filter { it.id in ids && it.done == 0 }
		val top = topmost(state.tasks, picked)
		// A recurring task leaves subtasks that repeat themselves alone, so picked ones are completed on their own,
		// the deepest first: once a recurring one waits for the server, those below it cannot be changed.
		val own = top.filter { it.repeat.isNotEmpty() }.flatMap { descendants(state.tasks, it.id) }.filter { it in picked && it.repeat.isNotEmpty() }
		open = own.sortedBy { descendants(state.tasks, it.id).size } + top
		for (task in open) add("toggle", buildJsonObject { put("id", task.id); put("v", task.v) })
	}
	// A reply made offline does not tell whether a recurring task moved on.
	val synced = Repo.status.value.pending == 0
	return open.zip(replies).filter { (task, reply) -> "next" !in reply && (task.repeat.isEmpty() || synced) }.map { it.first.id }
}

// Saves every task that [next] changes, and returns those as they were.
suspend fun changeAll(ids: Set<Long>, next: Task.() -> Task): List<Task> {
	val before = mutableListOf<Task>()
	Repo.writeAll { state, add ->
		for (task in state.tasks.filter { it.id in ids }) {
			val changed = task.next()
			if (changed == task) continue
			add("save", taskPayload(changed))
			before += task
		}
	}
	return before
}

// Returns the moved tasks and their subtasks as they were.
suspend fun moveAll(ids: Set<Long>, to: Project?, section: String): List<Task> {
	var before = emptyList<Task>()
	Repo.writeAll { state, add ->
		val moved = topmost(state.tasks, state.tasks.filter { it.id in ids }).filter { it.p != (to?.id ?: 0) || it.section != section }
		before = moved.flatMap { listOf(it) + descendants(state.tasks, it.id) }
		for (task in moved) add("save", taskPayload(movedTo(task, to, section)))
	}
	return before
}

// Puts some fields back on the tasks as they are by now, so other changes made since stay.
private suspend fun putBack(before: List<Task>, back: Task.(Task) -> Task) {
	Repo.writeAll { state, add ->
		for (was in before) {
			val task = state.tasks.find { it.id == was.id } ?: continue
			val next = task.back(was)
			if (next != task) add("save", taskPayload(next))
		}
	}
}

suspend fun undateAll(before: List<Task>) = putBack(before) { copy(due = it.due, repeat = it.repeat, until = it.until) }

suspend fun unmoveAll(before: List<Task>) {
	val moved = topmost(before, before)
	val state = Repo.state.value
	// Only assignees the move took away. One removed since on purpose stays removed.
	val lost = (before - moved.toSet()).filter { was ->
		val now = state?.tasks?.find { it.id == was.id }
		now != null && was.assigned != state.me.id && was.assigned !in members(state.projects.find { it.id == now.p })
	}
	putBack(moved) { copy(p = it.p, section = it.section, parent = it.parent, assigned = it.assigned) }
	// A second write, because moving back raises the version of the subtasks. Someone assigned since the move stays.
	// Where the task itself did not come back, the assignee still cannot see the subtask.
	putBack(lost) { if (assigned == 0L && p == it.p) copy(assigned = it.assigned) else this }
}

fun deletions(state: State, ids: Set<Long>): List<JsonObject> =
	topmost(state.tasks, state.tasks.filter { it.id in ids }).map { deletion(state, it) }

// Takes what was made when the question was asked, so a subtask added since makes the server refuse.
suspend fun deleteAll(payloads: List<JsonObject>) {
	Repo.writeAll { _, add -> for (payload in payloads) add("delete", payload) }
}

// Ends the repetition first, otherwise completing only moves the task to its next date.
suspend fun completeForGood(id: Long) {
	Repo.writeAll { state, add ->
		val saved = add("save", taskPayload(state.task(id).copy(repeat = "", interval = 1, fromDone = 0, until = "")))
		add("toggle", saved)
	}
}
