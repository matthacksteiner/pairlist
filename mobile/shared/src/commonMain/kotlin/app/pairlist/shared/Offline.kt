package app.pairlist.shared

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

// Port of the queue logic in public/offline.js. Pure functions over an immutable
// Record; persistence, locking between callers and sessions belong to Repo.

/** The server trims operation receipts after 90 days; never retry beyond 89. */
private const val retryWindow = 89L * 86_400_000
private const val expired = "Retry expired. Check the server copy before recreating this task."

@Serializable
data class Entry(
	val action: String,
	val target: Long,
	val repeat: Boolean,
	val created: Long,
	val data: JsonObject,
	/** The subtasks a toggle, delete or move to another project takes along. */
	val below: List<Long> = emptyList(),
)

@Serializable
data class Record(
	val base: State?,
	val queue: List<Entry> = emptyList(),
	val next: Long = -1,
	val conflict: String? = null,
	/** When base last came from the server, in epoch milliseconds. 0 when unknown. */
	val fetched: Long = 0,
)

private fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.longOrNull

private fun JsonObject.ids(key: String): List<Long>? = (this[key] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.longOrNull }

private fun JsonObject.text(key: String): String? =
	(this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content

/** Every task below this one, on all levels. */
fun descendants(tasks: List<Task>, id: Long): List<Task> {
	val ids = mutableSetOf(id)
	while (ids.addAll(tasks.filter { it.parent in ids }.map { it.id })) Unit
	return tasks.filter { it.id != id && it.id in ids }
}

/**
 * Drops the head of the queue plus everything that depends on it: later writes to the same task
 * and to the subtasks it took along, and children that reference a discarded local (negative) parent. Independent writes remain.
 */
fun independentQueue(queue: List<Entry>): List<Entry> {
	val head = queue.firstOrNull() ?: return emptyList()
	val blocked = (head.below + head.target).toMutableSet()
	return queue.drop(1).filter { entry ->
		val parent = entry.data.long("parent")
		val keep = entry.target !in blocked && !(parent != null && parent < 0 && parent in blocked)
		if (!keep) blocked += entry.below + entry.target
		keep
	}
}

/** Clears an open conflict by discarding the conflicting write and its dependents. */
fun resolve(record: Record): Record =
	if (record.conflict == null) record else record.copy(queue = independentQueue(record.queue), conflict = null)

// SQLite NOCASE folds only ASCII letters.
private fun fold(s: String) = s.map { if (it in 'A'..'Z') it + 32 else it }.joinToString("")

fun idArray(ids: List<Long>) = JsonArray(ids.map { JsonPrimitive(it) })

private fun newTask(id: Long) = Task(id = id)

/** Applies one queued write to [state]; [result] is the server's reply, or null for an optimistic preview. */
fun apply(state: State, entry: Entry, result: JsonObject?): State {
	val target = entry.target
	val index = state.tasks.indexOfFirst { it.id == target }
	val current = state.tasks.getOrNull(index)
	// What the server took along, or what it is expected to.
	val along = (result?.ids("below") ?: entry.below).toSet()
	when (entry.action) {
		"delete" -> return state.copy(
			tasks = state.tasks.filter { it.id != target && it.id !in along },
			notices = state.notices.filter { it.task != target && it.task !in along },
		)
		"toggle" -> {
			if (current == null) return state
			val next = result?.text("next")?.takeIf { it.isNotEmpty() }
			val updated = if (next != null) {
				current.copy(due = next, done = 0, alarm = result.long("nextAlarm") ?: current.alarm)
			} else if (current.done == 0) current.copy(done = 1, doneAt = entry.created, past = 0) else current.copy(done = 0, doneAt = 0, past = 0)
			// The subtasks that went on to the next date with it.
			val moved = (result?.get("moved") as? JsonArray).orEmpty().filterIsInstance<JsonObject>().associateBy { it.long("id") }
			val tasks = state.tasks.map {
				if (it.id !in along) return@map it
				val dates = moved[it.id]
				it.copy(done = updated.done, doneAt = if (updated.done == 0) 0 else entry.created, past = 0, v = it.v + 1,
					due = dates?.text("due") ?: it.due, alarm = dates?.long("alarm") ?: it.alarm)
			}.toMutableList()
			tasks[index] = updated.copy(v = result?.long("v") ?: (current.v + 1))
			return state.copy(tasks = tasks)
		}
	}

	val fields = entry.data - setOf("op", "accountId")
	val id = result?.long("id") ?: target
	val version = result?.long("v") ?: ((current?.v ?: 0) + 1)
	val merged: Map<String, JsonElement> =
		(current ?: newTask(id)).toJson() + fields + mapOf("id" to JsonPrimitive(id), "v" to JsonPrimitive(version), "u" to JsonPrimitive(state.me.id))
	var task = JsonObject(merged).toTask()
	val oldP = current?.p
	val oldSection = current?.section
	if (fields["p"]?.let { it is JsonPrimitive && it.longOrNull == 0L } == true) task = task.copy(section = "")
	if (task.parent != 0L) {
		state.tasks.find { it.id == task.parent }?.let { task = task.copy(section = it.section) }
	}
	if (task.section.isNotEmpty()) {
		state.sections.find { it.p == task.p && fold(it.name) == fold(task.section) }?.let { task = task.copy(section = it.name) }
	}
	val tasks = state.tasks.toMutableList()
	if (current == null) tasks.add(0, task)
	else {
		tasks[index] = task
		if (oldP != task.p || oldSection != task.section) {
			// The server increments every descendant version in the same write.
			val below = descendants(tasks, task.id).map { it.id }.toSet()
			val assignable = setOf(0L, state.me.id) + state.projects.find { it.id == task.p }?.people().orEmpty().map { it.id }
			for (k in tasks.indices) {
				val child = tasks[k]
				if (child.id !in below) continue
				val moved = child.copy(section = task.section, v = child.v + 1)
				tasks[k] = if (oldP == task.p) moved
				else moved.copy(p = task.p, u = state.me.id, assigned = child.assigned.takeIf { it in assignable } ?: 0)
			}
		}
	}
	val sections =
		if (task.section.isNotEmpty() && task.p != 0L && state.sections.none { it.p == task.p && it.name == task.section }) {
			state.sections + Section(task.p, task.section)
		} else state.sections
	return state.copy(tasks = tasks, sections = sections)
}

/** The snapshot the UI shows: the server base plus the pending writes (minus a conflicting one). */
fun preview(record: Record): State? {
	val base = record.base ?: return null
	val queue = if (record.conflict != null) independentQueue(record.queue) else record.queue
	return queue.fold(base) { state, entry -> apply(state, entry, null) }
}

/**
 * Appends a write to the queue and returns the new record plus the optimistic result `{id, v}`.
 * Creates (a "save" without id) get the next negative local ID. [now] and [uuid] are injected
 * so callers (and tests) control the clock and the operation IDs.
 *
 * Throws [ApiError]: the open conflict message (409), "Task changed..." (409) for a missing or
 * stale task, "Move or delete subtasks first" (400) for a delete whose `below` misses one, and
 * "Sync first" (409) while a recurring completion of the same task or one above it has not synced.
 */
fun enqueue(record: Record, action: String, data: JsonObject, now: Long, uuid: () -> String): Pair<Record, JsonObject> {
	record.conflict?.let { throw ApiError(409, it) }
	val state = preview(record) ?: throw IllegalStateException("No server snapshot yet")
	val id = data.long("id")?.takeIf { it != 0L }
	val create = action == "save" && id == null
	val task = state.tasks.find { it.id == id }
	if (!create && (task == null || task.v != data.long("v"))) {
		throw ApiError(409, "Task changed. Reopen it to see the latest version.")
	}
	val tree = if (id == null) emptyList() else descendants(state.tasks, id)
	val named = data.ids("below")?.toSet()
	if (action == "delete" && tree.any { named == null || it.id !in named }) throw ApiError(400, "Move or delete subtasks first")
	// Only the server computes the next occurrence. Later edits to a recurring
	// task must wait until its completion has synced.
	val repeat = action == "toggle" && task != null && task.repeat.isNotEmpty() && task.done == 0
	// The same goes for its subtasks, which it may reopen, and for deleting a
	// task above it, which has to name the finished copy it leaves behind.
	if (id != null && record.queue.any { e -> e.repeat && (e.target == id || action == "delete" && tree.any { it.id == e.target } || descendants(state.tasks, e.target).any { it.id == id }) })
		throw ApiError(409, "Sync first")
	// Which subtasks the server will take along, by the same rule.
	val below = when {
		action == "delete" || data.long("p").let { it != null && task != null && it != task.p } -> tree
		action == "toggle" && task != null && !repeat ->
			tree.filter { it.done == task.done && if (named == null) task.done == 0 else it.id in named }
		else -> emptyList()
	}.map { it.id }
	val target = id ?: record.next
	val entry = Entry(
		action = action,
		target = target,
		repeat = repeat,
		created = now,
		data = JsonObject(data + mapOf("op" to JsonPrimitive(uuid()), "accountId" to JsonPrimitive(state.me.id))),
		below = below,
	)
	val updated = record.copy(queue = record.queue + entry, next = if (create) record.next - 1 else record.next)
	val local = JsonObject(mapOf("id" to JsonPrimitive(target), "v" to JsonPrimitive((task?.v ?: 0) + 1)) +
		if (action == "toggle") mapOf("below" to idArray(below)) else emptyMap())
	return updated to local
}

/**
 * Sends the queue head-first through [send] (action, data -> server result) until it is empty,
 * a conflict is recorded, or the server is unreachable. Returns the new record and whether it
 * stopped because the server was unreachable (network failure, 5xx, 408/425/429, anything that
 * is not a 4xx ApiError); the entry then stays queued and is retried later with the same `op`.
 * After a create, later entries get the server ID in `target`, `data.id`, `data.parent` and `below`. An
 * entry older than 89 days is never sent: it becomes a conflict.
 *
 * [persist] is called exactly where public/offline.js calls persist(record): after every
 * acknowledged entry (base updated, temp IDs rewritten), when a conflict is recorded, when an
 * entry expires, and, for a direct failure, with the failed entry and its dependents discarded.
 * It is always called before flush throws, so a throw never loses acknowledged progress.
 *
 * Other 4xx rejections (400..499 except 401, 408, 425, 429): with [direct] the record is
 * persisted without the failed entry and its dependents (discard), so that write is rolled
 * back, and the remaining entries are still sent. The first such ApiError is thrown at the end,
 * also when a later entry cannot be sent and stays queued. In the background the message becomes
 * `conflict` (or "Sync conflict") and the record is returned. [direct] requires a queue that was
 * empty before the enqueue; otherwise the discard would also drop earlier pending writes'
 * dependents wrongly.
 *
 * Throws, keeping the persisted queue: ApiError 401, and ApiError(401, "Sign in again") for the
 * server's 409 "Sign in again" (account mismatch, never a conflict), so the caller can sign out.
 *
 * The caller reads the last server result (needed for direct writes, e.g. a recurring toggle's
 * `next`) by capturing it in [send]. Calls must not overlap for one record.
 */
suspend fun flush(
	record: Record,
	send: suspend (String, JsonObject) -> JsonObject,
	now: Long,
	direct: Boolean,
	persist: suspend (Record) -> Unit,
): Pair<Record, Boolean> {
	var current = record
	// The first refusal of a direct flush. The other writes still go out, so none is left over to become a conflict.
	var refused: ApiError? = null
	while (current.queue.isNotEmpty() && current.conflict == null) {
		val entry = current.queue.first()
		if (now - entry.created >= retryWindow) {
			current = current.copy(conflict = expired)
			persist(current)
			return current to false
		}
		val result = try {
			send(entry.action, entry.data)
		} catch (e: CancellationException) {
			throw e
		} catch (e: Exception) {
			if (e is ApiError) {
				if (e.status == 409 && e.message == "Sign in again") throw ApiError(401, "Sign in again")
				if (e.status == 401) throw e
				if (e.status in 400..499 && e.status !in setOf(408, 425, 429)) {
					if (direct) {
						if (refused == null) refused = e
						current = current.copy(queue = independentQueue(current.queue))
						persist(current)
						continue
					}
					current = current.copy(conflict = e.message.ifEmpty { "Sync conflict" })
					persist(current)
					return current to false
				}
			}
			// Ambiguous failures keep the same UUID for the next refresh.
			refused?.let { throw it }
			return current to true
		}
		val created = result.long("id")
		val isCreate = entry.action == "save" && entry.data.long("id").let { it == null || it == 0L }
		// A create without a usable ID in the reply cannot be reconciled: retry with the same op.
		if (isCreate && created == null) {
			refused?.let { throw it }
			return current to true
		}
		var queue = current.queue.drop(1)
		if (isCreate && created != null) {
			queue = queue.map { next ->
				var data = next.data
				var target = next.target
				if (target == entry.target) {
					target = created
					data = JsonObject(data + ("id" to JsonPrimitive(created)))
				}
				if (data.long("parent") == entry.target) data = JsonObject(data + ("parent" to JsonPrimitive(created)))
				fun renamed(ids: List<Long>) = ids.map { if (it == entry.target) created else it }
				data.ids("below")?.let { data = JsonObject(data + ("below" to idArray(renamed(it)))) }
				next.copy(target = target, data = data, below = renamed(next.below))
			}
		}
		current = current.copy(queue = queue, base = current.base?.let { apply(it, entry, result) })
		persist(current)
	}
	refused?.let { throw it }
	return current to false
}
