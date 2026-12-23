package app.pairlist.shared

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val day = 86_400_000L

private fun obj(vararg pairs: Pair<String, Any?>): JsonObject = buildJsonObject {
	for ((k, v) in pairs) put(
		k,
		when (v) {
			null -> JsonNull
			is Boolean -> JsonPrimitive(v)
			is Number -> JsonPrimitive(v)
			is List<*> -> JsonArray(v.map { it as? JsonObject ?: JsonPrimitive(it as Long) })
			else -> JsonPrimitive(v.toString())
		},
	)
}

private fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.longOrNull
private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content

private fun uuids(): () -> String {
	var n = 0
	return { "00000000-0000-4000-8000-" + (++n).toString(16).padStart(12, '0') }
}

private fun state(id: Long = 1, tasks: List<Task> = listOf(Task(id = 10, v = 1, title = "Initial"))) =
	State(me = Me(id, "Me"), tasks = tasks)

private fun fresh(base: State = state()) = Record(base = base)

private fun recurringState(): State = state(
	tasks = listOf(Task(id = 10, v = 1, title = "Initial", repeat = "daily", due = "2030-01-02", alarm = 1_893_574_800_000)),
)

private fun denied(status: Int): suspend (String, JsonObject) -> JsonObject =
	{ _, _ -> throw ApiError(status, "rejected") }

private val down: suspend (String, JsonObject) -> JsonObject = { _, _ -> throw Exception("network") }

/** Queues like Repo does when offline: enqueue only, no flush. */
private fun add(record: Record, action: String, data: JsonObject, uuid: () -> String, now: Long = 0): Pair<Record, JsonObject> =
	enqueue(record, action, data, now, uuid)

class OfflineTest {
	@Test
	fun offlineReloadParentIdsChainedVersionsAndFifoReplay() = runTest {
		val uuid = uuids()
		var record = fresh()
		fun queue(action: String, data: JsonObject): JsonObject {
			val (next, local) = add(record, action, data, uuid)
			record = next
			return local
		}
		val parent = queue("save", obj("title" to "Parent"))
		val child = queue("save", obj("title" to "Child", "parent" to parent.long("id")))
		queue("save", obj("id" to child.long("id"), "v" to child.long("v"), "title" to "Edited", "parent" to parent.long("id")))
		queue("toggle", obj("id" to child.long("id"), "v" to 2))
		queue("delete", obj("id" to 10, "v" to 1))
		// Reload from disk.
		record = json.decodeFromString(json.encodeToString(record))
		val cached = preview(record)!!
		assertEquals(listOf(Triple("Edited", 1, 3L), Triple("Parent", 0, 1L)), cached.tasks.map { Triple(it.title, it.done, it.v) })
		assertEquals(5, record.queue.size)

		val sent = mutableListOf<Pair<String, JsonObject>>()
		val (after, offline) = flush(record, { a, d ->
			sent += a to d
			obj("id" to (d.long("id") ?: (sent.size + 20L)), "v" to ((d.long("v") ?: 0) + 1))
		}, now = 0, direct = false, persist = {})
		assertEquals(false, offline)
		assertEquals(
			listOf(
				listOf("save", null, null, null),
				listOf("save", null, 21L, null),
				listOf("save", 22L, 21L, 1L),
				listOf("toggle", 22L, null, 2L),
				listOf("delete", 10L, null, 1L),
			),
			sent.map { (a, d) -> listOf(a, d.long("id"), d.long("parent"), d.long("v")) },
		)
		assertEquals(5, sent.map { it.second.text("op") }.toSet().size)
		for ((_, d) in sent) {
			assertTrue(Regex("^[a-f0-9-]{36}$").matches(d.text("op")!!))
			assertEquals(1L, d.long("accountId"))
		}
		assertEquals(0, after.queue.size)
		assertNull(after.conflict)
	}

	@Test
	fun lostAcknowledgementRetriesTheSameUuid() = runTest {
		val (record) = add(fresh(), "toggle", obj("id" to 10, "v" to 1), uuids())
		val committed = mutableSetOf<String>()
		val server: suspend (String, JsonObject) -> JsonObject = { _, d ->
			if (committed.add(d.text("op")!!)) throw Exception("network") else JsonObject(emptyMap())
		}
		val (stuck, offline) = flush(record, server, now = 0, direct = false, persist = {})
		assertTrue(offline)
		assertEquals(1, stuck.queue.size)
		// Restart: the persisted record is flushed again.
		val reloaded = json.decodeFromString<Record>(json.encodeToString(stuck))
		val (done, offline2) = flush(reloaded, server, now = 0, direct = false, persist = {})
		assertEquals(false, offline2)
		assertEquals(1, committed.size)
		assertEquals(0, done.queue.size)
	}

	@Test
	fun conflictKeepsServerStateAndDiscardsDependentWritesOnly() = runTest {
		val uuid = uuids()
		var record = fresh()
		record = add(record, "save", obj("id" to 10, "v" to 1, "title" to "Local"), uuid).first
		record = add(record, "toggle", obj("id" to 10, "v" to 2), uuid).first
		record = add(record, "save", obj("title" to "Independent"), uuid).first
		val live = state(tasks = listOf(Task(id = 10, v = 1, title = "Remote")))
		val (flushed, offline) = flush(record, denied(409), now = 0, direct = false, persist = {})
		assertEquals(false, offline)
		// Repo replaces the base with the fresh server state after the flush.
		record = flushed.copy(base = live)
		assertEquals(listOf("Independent" to 0, "Remote" to 0), preview(record)!!.tasks.map { it.title to it.done })
		assertEquals("rejected", record.conflict)
		record = resolve(record)
		assertEquals(1, record.queue.size)
		assertNull(record.conflict)
		val sent = mutableListOf<String?>()
		val (done) = flush(record, { _, d -> sent += d.text("title"); obj("id" to 23, "v" to 1) }, now = 0, direct = false, persist = {})
		assertEquals(listOf<String?>("Independent"), sent)
		assertEquals(0, done.queue.size)
	}

	// JS test 4 (expired session): the token/session half is browser-only; the queue half is a 401 that keeps the queue.
	@Test
	fun unauthorizedFlushThrowsAndTheCallersQueueSurvives() = runTest {
		val uuid = uuids()
		var record = fresh()
		record = add(record, "save", obj("title" to "Parent"), uuid).first
		record = add(record, "save", obj("title" to "Child", "parent" to -1), uuid).first
		val persisted = mutableListOf<Record>()
		var calls = 0
		val e = assertFailsWith<ApiError> {
			flush(record, { _, _ -> if (++calls == 1) obj("id" to 30, "v" to 1) else throw ApiError(401, "no") }, now = 0, direct = false, persist = { persisted += it })
		}
		assertEquals(401, e.status)
		// The acknowledged create was persisted before the throw; the child now points at the server ID.
		val last = persisted.last()
		assertEquals(1, last.queue.size)
		assertEquals(30L, last.queue[0].data.long("parent"))
		assertEquals(30L, last.base!!.tasks.first { it.title == "Parent" }.id)
	}

	@Test
	fun ackOnDay88ThenUnauthorizedDoesNotExpireTheChildOnDay90() = runTest {
		val uuid = uuids()
		var record = fresh(state(tasks = emptyList()))
		record = add(record, "save", obj("title" to "Parent"), uuid, now = 0).first
		record = add(record, "save", obj("title" to "Child", "parent" to -1), uuid, now = 87 * day).first
		var persisted = record
		var calls = 0
		assertFailsWith<ApiError> {
			flush(record, { _, _ -> if (++calls == 1) obj("id" to 30, "v" to 1) else throw ApiError(401, "no") }, now = 88 * day, direct = false, persist = { persisted = it })
		}
		assertEquals(1, persisted.queue.size)
		// Re-run on the persisted record two days later: the create is not re-sent, the child goes out.
		val sent = mutableListOf<JsonObject>()
		val (done) = flush(persisted, { _, d -> sent += d; obj("id" to 31, "v" to 1) }, now = 90 * day, direct = false, persist = {})
		assertNull(done.conflict)
		assertEquals(0, done.queue.size)
		assertEquals(1, sent.size)
		assertEquals(30L, sent[0].long("parent"))
	}

	@Test
	fun onlineValidationFailuresRollBackTransientErrorsRemainPending() = runTest {
		val uuid = uuids()
		val start = fresh()
		val (queued) = add(start, "save", obj("title" to "Invalid"), uuid)
		var persisted: Record? = null
		val e = assertFailsWith<ApiError> { flush(queued, denied(400), now = 0, direct = true, persist = { persisted = it }) }
		assertEquals(400, e.status)
		// The failed entry is discarded in the persisted record.
		assertEquals(0, persisted!!.queue.size)
		assertNull(persisted!!.conflict)

		val (deleted) = add(start, "delete", obj("id" to 10, "v" to 1), uuid)
		val (after, offline) = flush(deleted, denied(503), now = 0, direct = true, persist = {})
		assertTrue(offline)
		assertEquals(1, after.queue.size)
		assertEquals(0, preview(after)!!.tasks.size)
	}

	@Test
	fun aRefusedDirectWriteIsDroppedAndTheOthersStillGoOut() = runTest {
		val uuid = uuids()
		val (first, parent) = add(fresh(), "save", obj("title" to "A"), uuid)
		var queued = add(first, "save", obj("title" to "Child of A", "parent" to parent.long("id")), uuid).first
		for (title in listOf("B", "C", "D")) queued = add(queued, "save", obj("title" to title), uuid).first
		val sent = mutableListOf<String?>()
		var persisted: Record? = null
		val e = assertFailsWith<ApiError> {
			flush(queued, { _, data ->
				val title = data.text("title")
				sent += title
				if (title == "A" || title == "C") throw ApiError(400, "No $title")
				obj("id" to 20 + sent.size, "v" to 1)
			}, now = 0, direct = true, persist = { persisted = it })
		}
		assertEquals("No A", e.message)
		assertEquals(listOf<String?>("A", "B", "C", "D"), sent)
		assertEquals(0, persisted!!.queue.size)
		assertNull(persisted!!.conflict)
		assertEquals(setOf("B", "D", "Old"), preview(persisted!!)!!.tasks.map { if (it.id == 10L) "Old" else it.title }.toSet())
	}

	@Test
	fun aRefusalIsReportedAlsoWhenALaterWriteCannotBeSent() = runTest {
		val uuid = uuids()
		var queued = add(fresh(), "save", obj("title" to "A"), uuid).first
		queued = add(queued, "save", obj("title" to "B"), uuid).first
		var persisted: Record? = null
		val e = assertFailsWith<ApiError> {
			flush(queued, { _, data -> throw if (data.text("title") == "A") ApiError(400, "No A") else ApiError(503, "Later") },
				now = 0, direct = true, persist = { persisted = it })
		}
		assertEquals("No A", e.message)
		assertEquals(listOf<String?>("B"), persisted!!.queue.map { it.data.text("title") })
		assertNull(persisted!!.conflict)
	}

	// JS test 8: 409 "Sign in again" is an account-guard mismatch, thrown as 401, never a conflict.
	@Test
	fun accountGuardMismatchThrowsAndKeepsTheQueue() = runTest {
		val (record) = add(fresh(), "toggle", obj("id" to 10, "v" to 1), uuids())
		val persisted = mutableListOf<Record>()
		val e = assertFailsWith<ApiError> {
			flush(record, { _, _ -> throw ApiError(409, "Sign in again") }, now = 0, direct = false, persist = { persisted += it })
		}
		assertEquals(401, e.status)
		assertEquals("Sign in again", e.message)
		// Nothing was discarded or marked as conflict: either nothing persisted or the queue is intact.
		assertTrue(persisted.all { it.queue.size == 1 && it.conflict == null })
	}

	@Test
	fun savesShareOneOrderedQueueAndRejectStaleEdits() = runTest {
		val uuid = uuids()
		var record = fresh()
		for (i in 1..3) record = add(record, "save", obj("title" to i.toString()), uuid).first
		assertEquals(listOf(-3L, -2L, -1L, 10L), preview(record)!!.tasks.map { it.id })
		record = add(record, "toggle", obj("id" to -2, "v" to 1), uuid).first
		val e = assertFailsWith<ApiError> { add(record, "delete", obj("id" to -2, "v" to 1), uuid) }
		assertEquals(409, e.status)
		assertEquals(4, record.queue.size)
	}

	@Test
	fun recurringToggleReturnsAndCachesTheServerOccurrenceIncludingClearedAlarm() = runTest {
		val (record, local) = add(fresh(recurringState()), "toggle", obj("id" to 10, "v" to 1), uuids())
		assertEquals(obj("id" to 10L, "v" to 2L, "below" to emptyList<Long>()), local)
		val result = obj("id" to 10, "v" to 2, "next" to "2030-01-03", "nextAlarm" to 0)
		var last: JsonObject? = null
		val (done) = flush(record, { _, _ -> result.also { last = it } }, now = 0, direct = true, persist = {})
		assertEquals(result, last)
		val task = preview(done)!!.tasks.single()
		assertEquals(2L, task.v)
		assertEquals(0, task.done)
		assertEquals("2030-01-03", task.due)
		assertEquals(0L, task.alarm)
	}

	@Test
	fun rejectedRecurringTogglesRestoreTheOccurrenceAndPreserveIndependentEdits() = runTest {
		val uuid = uuids()
		val start = fresh(recurringState())
		val toggle = obj("id" to 10, "v" to 1)
		val (queued) = add(start, "toggle", toggle, uuid)
		var persisted: Record? = null
		assertFailsWith<ApiError> { flush(queued, denied(409), now = 0, direct = true, persist = { persisted = it }) }
		assertEquals(0, persisted!!.queue.size)
		assertEquals(recurringState(), preview(persisted!!))

		var record = add(start, "toggle", toggle, uuid).first
		assertEquals(1, preview(record)!!.tasks[0].done)
		// The next occurrence is unknown offline, so edits wait for the sync.
		val sync = assertFailsWith<ApiError> { add(record, "save", obj("id" to 10, "v" to 2, "title" to "Dependent"), uuid) }
		assertEquals("Sync first", sync.message)
		val (withIndependent, independent) = add(record, "save", obj("title" to "Independent"), uuid)
		record = withIndependent
		val (flushed) = flush(record, denied(409), now = 0, direct = false, persist = {})
		record = flushed.copy(base = recurringState().copy())
		val view = preview(record)!!
		assertEquals(recurringState().tasks[0], view.tasks.single { it.id == 10L })
		assertEquals("Independent", view.tasks.single { it.id == independent.long("id") }.title)
		assertEquals(2, record.queue.size)
		record = resolve(record)
		assertEquals(1, record.queue.size)
		assertEquals(view.tasks, preview(record)!!.tasks)
	}

	@Test
	fun unsyncedRecurringCompletionBlocksASecondToggle() = runTest {
		val uuid = uuids()
		var record = fresh(recurringState())
		record = add(record, "save", obj("title" to "Queued"), uuid).first
		record = add(record, "toggle", obj("id" to 10, "v" to 1), uuid).first
		val e = assertFailsWith<ApiError> { add(record, "toggle", obj("id" to 10, "v" to 2), uuid) }
		assertEquals("Sync first", e.message)
		assertEquals(2, record.queue.size)
	}

	@Test
	fun repeatToggleBlocksFurtherWrites() = runTest {
		val uuid = uuids()
		var record = fresh(recurringState())
		record = add(record, "toggle", obj("id" to 10, "v" to 1), uuid).first
		assertTrue(record.queue.single().repeat)
		assertFailsWith<ApiError> { add(record, "delete", obj("id" to 10, "v" to 2), uuid) }.also { assertEquals("Sync first", it.message) }
		assertFailsWith<ApiError> { add(record, "save", obj("id" to 10, "v" to 2, "title" to "x"), uuid) }.also { assertEquals("Sync first", it.message) }
		// Other tasks stay writable.
		record = add(record, "save", obj("title" to "Other"), uuid).first
		assertEquals(2, record.queue.size)
	}

	@Test
	fun offlineSectionMovesAdvanceNestedVersionsBeforeLaterEdits() = runTest {
		val uuid = uuids()
		var record = fresh()
		fun save(data: JsonObject): JsonObject {
			val (next, local) = add(record, "save", data, uuid)
			record = next
			return local
		}
		val parent = save(obj("p" to 1, "title" to "Parent", "section" to "First"))
		val child = save(obj("p" to 1, "title" to "Child", "parent" to parent.long("id")))
		val leaf = save(obj("p" to 1, "title" to "Leaf", "parent" to child.long("id")))
		save(obj("id" to parent.long("id"), "v" to parent.long("v"), "section" to "first"))
		save(obj("id" to parent.long("id"), "v" to 2, "section" to "Next"))
		val view = preview(record)!!
		assertEquals(listOf("Next" to 2L, "Next" to 2L), view.tasks.take(2).map { it.section to it.v })
		save(obj("id" to leaf.long("id"), "v" to 2, "title" to "Edited"))
		val sent = mutableListOf<JsonObject>()
		flush(record, { _, d ->
			sent += d
			obj("id" to (d.long("id") ?: sent.size.toLong()), "v" to ((d.long("v") ?: 0) + 1))
		}, now = 0, direct = false, persist = {})
		assertEquals(2L, sent.last().long("v"))
	}

	private fun sharedFamily() = fresh(
		state(
			tasks = listOf(
				Task(id = 10, v = 1, p = 1, title = "Trip"),
				Task(id = 11, v = 1, p = 1, title = "Hotel", parent = 10, assigned = 2),
			),
		).copy(
			projects = listOf(
				Project(id = 1, name = "Home", owner = 1, members = listOf(Member(2, "You"))),
				Project(id = 2, name = "Private", owner = 1),
			),
		),
	)

	private val moveTrip = obj("id" to 10, "v" to 1, "p" to 2, "title" to "Trip", "parent" to 0, "section" to "")

	private fun booked(child: Task) =
		obj("id" to child.id, "v" to child.v, "p" to child.p, "title" to "Booked", "parent" to child.parent, "assigned" to child.assigned)

	@Test
	fun offlineMoveToAnotherProjectTakesTheSubtasksAlong() = runTest {
		val uuid = uuids()
		var record = add(sharedFamily(), "save", moveTrip, uuid).first
		val child = preview(record)!!.tasks[1]
		assertEquals(Triple(2L, 2L, 0L), Triple(child.p, child.v, child.assigned))
		record = add(record, "save", booked(child), uuid).first
		val edited = preview(record)!!.tasks[1]
		assertEquals("Booked" to 3L, edited.title to edited.v)
	}

	@Test
	fun refusedMoveDropsLaterWritesToItsSubtasks() = runTest {
		val uuid = uuids()
		var record = add(sharedFamily(), "save", moveTrip, uuid).first
		record = add(record, "save", booked(preview(record)!!.tasks[1]), uuid).first
		record = add(record, "save", obj("title" to "Unrelated", "p" to 0), uuid).first
		val (refused) = flush(record, denied(400), now = 0, direct = false, persist = {})
		assertEquals("rejected", refused.conflict)
		assertEquals(listOf("Unrelated"), resolve(refused).queue.map { it.data.text("title") })
	}

	/** Fake server: assigns IDs 10 and 11 and ignores repeated `op`s. */
	private class Server {
		val tasks = mutableMapOf<Long, Pair<Long?, String?>>() // id -> parent, title
		val results = mutableMapOf<String, JsonObject>()
		val sends = mutableMapOf<String, Int>()
		var nextId = 10L
		var loseAck: String? = null

		val send: suspend (String, JsonObject) -> JsonObject = { _, d ->
			val op = d.text("op")!!
			sends[op] = (sends[op] ?: 0) + 1
			val result = results.getOrPut(op) {
				val id = d.long("id") ?: nextId++
				tasks[id] = d.long("parent") to d.text("title")
				obj("id" to id, "v" to ((d.long("v") ?: 0) + 1))
			}
			if (loseAck == op) { loseAck = null; throw Exception("network") }
			result
		}
	}

	@Test
	fun createChildEditReplaysOnce() = runTest {
		val uuid = uuids()
		var record = fresh(state(tasks = emptyList()))
		fun save(data: JsonObject): JsonObject {
			val (next, local) = add(record, "save", data, uuid)
			record = next
			return local
		}
		val parent = save(obj("title" to "Parent"))
		val child = save(obj("title" to "Child", "parent" to parent.long("id")))
		save(obj("id" to child.long("id"), "v" to child.long("v"), "title" to "Child edited", "parent" to parent.long("id")))
		val server = Server()
		val (done, offline) = flush(record, server.send, now = 0, direct = false, persist = {})
		assertEquals(false, offline)
		assertEquals(0, done.queue.size)
		assertEquals(2, server.tasks.size)
		assertEquals(10L, server.tasks[11L]!!.first)
		assertEquals("Child edited", server.tasks[11L]!!.second)
		assertEquals(3, server.sends.size)
		assertTrue(server.sends.values.all { it == 1 })
	}

	@Test
	fun lostAckOnACreateStillYieldsTwoTasksAndTheRewrittenChild() = runTest {
		val uuid = uuids()
		var record = fresh(state(tasks = emptyList()))
		val parent = add(record, "save", obj("title" to "Parent"), uuid).also { record = it.first }.second
		add(record, "save", obj("title" to "Child", "parent" to parent.long("id")), uuid).also { record = it.first }
		val server = Server()
		server.loseAck = record.queue[0].data.text("op")
		val (stuck, offline) = flush(record, server.send, now = 0, direct = false, persist = {})
		assertTrue(offline)
		assertEquals(2, stuck.queue.size)
		val (done) = flush(stuck, server.send, now = 0, direct = false, persist = {})
		assertEquals(0, done.queue.size)
		assertEquals(2, server.tasks.size)
		assertEquals(10L, server.tasks[11L]!!.first)
	}

	@Test
	fun entriesOlderThan89DaysBecomeAConflictAndAreNeverSent() = runTest {
		val (record) = add(fresh(), "toggle", obj("id" to 10, "v" to 1), uuids(), now = 1000)
		var called = false
		val spy: suspend (String, JsonObject) -> JsonObject = { _, _ -> called = true; JsonObject(emptyMap()) }
		val (expired, offline) = flush(record, spy, now = 1000 + 89 * day, direct = false, persist = {})
		assertEquals(false, offline)
		assertEquals("Retry expired. Check the server copy before recreating this task.", expired.conflict)
		assertEquals(1, expired.queue.size)
		assertEquals(false, called)
		val (young) = flush(record, spy, now = 1000 + 89 * day - 1, direct = false, persist = {})
		assertTrue(called)
		assertEquals(0, young.queue.size)
	}

	@Test
	fun serverErrorsAreTemporaryAndOtherClientErrorsAreConflictsWithFallbackMessage() = runTest {
		val (record) = add(fresh(), "toggle", obj("id" to 10, "v" to 1), uuids())
		for (status in listOf(408, 425, 429, 500)) {
			val (kept, offline) = flush(record, denied(status), now = 0, direct = false, persist = {})
			assertTrue(offline, "$status")
			assertNull(kept.conflict)
		}
		val (conflict) = flush(record, { _, _ -> throw ApiError(404, "") }, now = 0, direct = false, persist = {})
		assertEquals("Sync conflict", conflict.conflict)
	}

	@Test
	fun enqueueRejectsEditsWhileAConflictIsOpenAndSubtaskDeletes() = runTest {
		val uuid = uuids()
		val e = assertFailsWith<ApiError> { add(fresh().copy(conflict = "boom"), "toggle", obj("id" to 10, "v" to 1), uuid) }
		assertEquals("boom", e.message)
		val base = state(tasks = listOf(Task(id = 10, v = 1), Task(id = 11, v = 1, parent = 10)))
		val d = assertFailsWith<ApiError> { add(fresh(base), "delete", obj("id" to 10, "v" to 1), uuid) }
		assertEquals(400, d.status)
		assertEquals("Move or delete subtasks first", d.message)
		val stale = assertFailsWith<ApiError> { add(fresh(), "toggle", obj("id" to 10, "v" to 5), uuid) }
		assertEquals(409, stale.status)
		assertEquals("Task changed. Reopen it to see the latest version.", stale.message)
	}

	@Test
	fun independentQueueDropsDependentTargetsAndChildrenOfDiscardedLocalParents() {
		fun entry(target: Long, parent: Long? = null) =
			Entry("save", target, false, 0, if (parent == null) obj("id" to target) else obj("id" to target, "parent" to parent))
		val queue = listOf(entry(-1), entry(5), entry(-2, parent = -1), entry(-2), entry(-3, parent = 7), entry(-1))
		assertEquals(listOf(5L, -3L), independentQueue(queue).map { it.target })
		assertEquals(emptyList(), independentQueue(emptyList()))
	}

	@Test
	fun completingRemembersWhenUntilItIsReopened() {
		val toggle = Entry("toggle", 10, false, 1234, JsonObject(emptyMap()))
		val done = apply(state(tasks = listOf(Task(id = 10, v = 1))), toggle, null)
		assertEquals(1 to 1234L, done.tasks[0].let { it.done to it.doneAt })
		assertEquals(0 to 0L, apply(done, toggle, null).tasks[0].let { it.done to it.doneAt })
	}

	// Trip: Hotel: Pay, and Train, which is done.
	private fun family(repeat: String = "") = state(tasks = listOf(
		Task(id = 1, v = 1, repeat = repeat, due = "2031-01-01"), Task(id = 2, v = 1, parent = 1), Task(id = 3, v = 1, parent = 2), Task(id = 4, v = 1, parent = 1, done = 1),
	))

	private fun brief(record: Record) = preview(record)!!.tasks.map { Triple(it.id, it.done, it.v) }
	private fun JsonObject.below() = (getValue("below") as JsonArray).map { it.jsonPrimitive.longOrNull!! }

	@Test
	fun completingTakesTheOpenSubtasksAlongAndUndoOnlyThose() {
		val uuid = uuids()
		val (done, reply) = add(fresh(family()), "toggle", obj("id" to 1, "v" to 1), uuid)
		assertEquals(listOf(2L, 3L), reply.below())
		assertEquals(listOf(Triple(1L, 1, 2L), Triple(2L, 1, 2L), Triple(3L, 1, 2L), Triple(4L, 1, 1L)), brief(done))
		val (undone) = add(done, "toggle", obj("id" to 1, "v" to 2, "below" to reply.below()), uuid)
		assertEquals(listOf(Triple(1L, 0, 3L), Triple(2L, 0, 3L), Triple(3L, 0, 3L), Triple(4L, 1, 1L)), brief(undone))
		// On its own a task is reopened alone.
		val (alone) = add(done, "toggle", obj("id" to 1, "v" to 2), uuid)
		assertEquals(listOf(0, 1, 1, 1), brief(alone).map { it.second })
	}

	@Test
	fun deletingTakesAllSubtasksAlongIfAllAreNamed() {
		val uuid = uuids()
		val e = assertFailsWith<ApiError> { add(fresh(family()), "delete", obj("id" to 1, "v" to 1, "below" to listOf(2L, 3L)), uuid) }
		assertEquals("Move or delete subtasks first", e.message)
		val (record) = add(fresh(family()), "delete", obj("id" to 2, "v" to 1, "below" to listOf(3L)), uuid)
		assertEquals(listOf(1L, 4L), preview(record)!!.tasks.map { it.id })
	}

	@Test
	fun subtasksMadeOfflineAreNamedByTheirNewId() = runTest {
		val uuid = uuids()
		val (created) = add(fresh(family()), "save", obj("title" to "New", "parent" to 1), uuid)
		val (done, reply) = add(created, "toggle", obj("id" to 1, "v" to 1), uuid)
		val (undone) = add(done, "toggle", obj("id" to 1, "v" to 2, "below" to reply.below()), uuid)
		val sent = mutableListOf<JsonObject>()
		flush(undone, { _, data ->
			sent += data
			obj("id" to (data.long("id") ?: 50L), "v" to (data.long("v") ?: 0) + 1)
		}, now = 0, direct = false, persist = {})
		assertNull(sent[1]["below"])
		assertEquals(setOf(2L, 3L, 50L), sent[2].below().toSet())
	}

	@Test
	fun anUnsyncedRepeatingCompletionAlsoHoldsBackItsSubtasks() = runTest {
		val uuid = uuids()
		val (record) = add(fresh(family("daily")), "toggle", obj("id" to 1, "v" to 1), uuid)
		for (id in 2..4) assertEquals("Sync first", assertFailsWith<ApiError> { add(record, "toggle", obj("id" to id, "v" to 1), uuid) }.message)
		// The server says which ones the next date reopens.
		val (synced) = flush(record, { _, _ -> obj("id" to 1, "v" to 2, "next" to "2031-01-02", "below" to listOf(4L),
			"moved" to listOf(obj("id" to 4, "due" to "2031-01-03", "alarm" to 7))) }, now = 0, direct = true, persist = {})
		assertEquals(listOf(Triple(1L, 0, 2L), Triple(2L, 0, 1L), Triple(3L, 0, 1L), Triple(4L, 0, 2L)), brief(synced))
		assertEquals("2031-01-03" to 7L, synced.base!!.tasks[3].let { it.due to it.alarm })
	}

	@Test
	fun aTaskStaysWhileARepeatingOneBelowItWaitsToBeSynced() {
		val uuid = uuids()
		val tasks = family().tasks.map { if (it.id == 2L) it.copy(repeat = "daily", due = "2031-01-01") else it }
		val (record) = add(fresh(state(tasks = tasks)), "toggle", obj("id" to 2, "v" to 1), uuid)
		val e = assertFailsWith<ApiError> { add(record, "delete", obj("id" to 1, "v" to 1, "below" to listOf(2L, 3L, 4L)), uuid) }
		assertEquals("Sync first", e.message)
	}

	@Test
	fun aDiscardedCompletionTakesLaterEditsOfItsSubtasksWithIt() {
		val uuid = uuids()
		val (first) = add(fresh(family()), "toggle", obj("id" to 1, "v" to 1), uuid)
		val (second) = add(first, "toggle", obj("id" to 2, "v" to 2, "below" to listOf(3L)), uuid)
		val (third) = add(second, "toggle", obj("id" to 3, "v" to 3), uuid)
		val (fourth) = add(third, "toggle", obj("id" to 4, "v" to 1), uuid)
		assertEquals(listOf(4L), independentQueue(fourth.queue).map { it.target })
	}

	@Test
	fun finishedDatesDoNotCountAsSubtasks() {
		assertEquals("", progress(emptyList()))
		val tasks = listOf(Task(1), Task(2, done = 1), Task(3, v = 1, done = 1, past = 1))
		assertEquals("1/2", progress(tasks))
		// Reopened by hand it counts again.
		val (record) = add(fresh(state(tasks = tasks)), "toggle", obj("id" to 3, "v" to 1), uuids())
		assertEquals("1/3", progress(preview(record)!!.tasks))
	}
}
