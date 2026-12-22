package app.pairlist

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import app.pairlist.shared.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.*

class RepoTest {
	@get:Rule val folder = TemporaryFolder()
	private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
	private val origin = "https://example.test"
	private val empty = JsonObject(emptyMap())
	private val edit = buildJsonObject { put("title", "Test") }
	private var user = 1L
	private var fail: Int? = null
	private var theme: String? = null
	private var before: suspend (String) -> Unit = {}
	private val ops = mutableListOf<String>()
	private val accounts = mutableListOf<Long>()
	private lateinit var store: Store

	private suspend fun request(server: String, cookies: CookieJar, action: String, data: JsonObject): JsonElement {
		assertEquals(origin, server)
		before(action)
		if (action == "save") {
			ops += data.getValue("op").jsonPrimitive.content
			accounts += data.getValue("accountId").jsonPrimitive.long
		}
		fail?.let { throw ApiError(it, "Sign in again") }
		return when (action) {
			"login", "reset" -> { cookies.write("abc"); empty }
			"state" -> json.encodeToJsonElement(State(Me(user, "test", theme)))
			"theme" -> { theme = data.getValue("theme").jsonPrimitive.content; empty }
			"save" -> buildJsonObject { put("id", ops.size); put("v", 1) }
			"wait" -> buildJsonObject { put("cursor", "updated") }
			"logout", "upload" -> empty
			"widget" -> JsonArray(emptyList())
			else -> error("Unexpected $action")
		}
	}

	@Before fun setup() = runBlocking {
		store = Store(folder.root, PreferenceDataStoreFactory.create(scope = scope) { folder.root.resolve("test.preferences_pb") })
		Repo.start(store, ::request)
		Repo.changeServer(origin)
		Repo.signIn("login", empty)
	}

	@After fun cleanup() = runBlocking {
		Repo.onChanged = {}
		Repo.onWrite = {}
		scope.coroutineContext.job.cancelAndJoin()
	}

	// Blocks the fake server on [action] until the returned resume is completed.
	private fun hold(action: String): Pair<CompletableDeferred<Unit>, CompletableDeferred<Unit>> {
		val reached = CompletableDeferred<Unit>()
		val resume = CompletableDeferred<Unit>()
		before = { if (it == action) { reached.complete(Unit); resume.await() } }
		return reached to resume
	}

	private suspend fun forgetAccount() {
		store.preferences.edit { it.remove(accountKey(origin)) }
		Repo.start(store, ::request)
	}

	private suspend fun enqueueOffline() {
		fail = 503
		Repo.write("save", edit)
		fail = null
		ops.clear()
	}

	@Test fun concurrentRefreshSendsEachOpOnce() = runBlocking {
		enqueueOffline()
		Repo.write("save", edit)
		List(3) { async { Repo.refresh() } }.awaitAll()
		assertEquals(2, ops.size)
		assertEquals(2, ops.distinct().size)
		assertEquals(0, Repo.status.value.pending)
	}

	@Test fun writeAllQueuesEverythingBeforeSending() = runBlocking {
		val pending = mutableListOf<Int>()
		before = { if (it == "save") pending += Repo.status.value.pending }
		val replies = Repo.writeAll { _, add ->
			val parent = add("save", edit)
			add("save", buildJsonObject { put("title", "Child"); put("parent", parent.getValue("id")) })
		}
		assertEquals(listOf(2, 1), pending)
		assertEquals(listOf("1", "2"), replies.map { it.getValue("id").toString() })
		assertEquals(1, Repo.state.value?.tasks?.find { it.title == "Child" }?.parent)
	}

	@Test fun taskIsAddedWithItsSubtasks() = runBlocking {
		val lines = listOf("First", "Second").map { buildJsonObject { put("title", it) } }
		val (reply, whole) = addWithSubtasks(edit, lines)
		assertTrue(whole)
		assertEquals("1", reply.getValue("id").toString())
		assertEquals(listOf("First", "Second"), Repo.state.value?.tasks?.filter { it.parent == 1L }?.map { it.title })
	}

	@Test fun failedSubtaskKeepsTheTaskAndSaysSo() = runBlocking {
		before = { if (it == "save" && ops.size == 1) fail = 400 }
		val (reply, whole) = addWithSubtasks(edit, listOf(buildJsonObject { put("title", "Child") }))
		assertFalse(whole)
		assertEquals("1", reply.getValue("id").toString())
	}

	@Test fun failedTaskAddsNothing() = runBlocking {
		fail = 400
		assertFailsWith<ApiError> { addWithSubtasks(edit, listOf(buildJsonObject { put("title", "Child") })) }
		assertTrue(Repo.state.value?.tasks.orEmpty().isEmpty())
	}

	@Test fun unauthorizedClearsButKeepsQueue() = runBlocking {
		enqueueOffline()
		var cleared = false
		Repo.onChanged = { cleared = it == null }
		fail = 401
		runCatching { Repo.refresh() }
		assertTrue(cleared)
		assertFalse(Repo.status.value.signedIn)
		assertEquals(1, store.load(origin, 1)?.queue?.size)
		Repo.start(store, ::request)
		assertNull(Repo.state.value)
	}

	@Test fun snapshotSurvivesRestart() = runBlocking {
		enqueueOffline()
		Repo.start(store, ::request)
		assertEquals("Test", Repo.state.value?.tasks?.single()?.title)
		assertEquals(1, Repo.status.value.pending)
	}

	@Test fun resetDetachesBeforeSendingAndNeverQueuesCredentials() = runBlocking {
		enqueueOffline()
		before = { assertNull(Repo.state.value) }
		fail = 503
		assertFailsWith<ApiError> { Repo.signIn("reset", buildJsonObject { put("password", "dummy") }) }
		assertFalse(Repo.status.value.signedIn)
		assertEquals(listOf("save"), store.load(origin, 1)?.queue?.map { it.action })
	}

	@Test fun accountMismatchKeepsEditsIsolated() = runBlocking {
		fail = 409
		assertFailsWith<ApiError> { Repo.write("save", edit) }
		assertFalse(Repo.status.value.signedIn)
		assertEquals(1, store.load(origin, 1)?.queue?.size)
		user = 2
		fail = null
		ops.clear()
		accounts.clear()
		Repo.signIn("login", empty)
		assertTrue(ops.isEmpty())
		assertEquals(0, Repo.status.value.pending)
		Repo.signOut()
		user = 1
		Repo.signIn("login", empty)
		assertEquals(listOf(1L), accounts)
		assertEquals(0, Repo.status.value.pending)
	}

	@Test fun staleCallerIsRejectedWithoutSigningOut() = runBlocking {
		val (reached, resume) = hold("login")
		val login = async(start = CoroutineStart.UNDISPATCHED) { Repo.signIn("login", empty) }
		reached.await()
		val stale = async(start = CoroutineStart.UNDISPATCHED) { runCatching { Repo.write("save", edit) } }
		resume.complete(Unit)
		login.await()
		assertEquals(401, (stale.await().exceptionOrNull() as ApiError).status)
		assertTrue(Repo.status.value.signedIn)
		assertTrue(ops.isEmpty())
	}

	@Test fun resetSucceedsWithoutQueueingCredentials() = runBlocking {
		enqueueOffline()
		user = 2
		val code = "c0de-" + java.util.UUID.randomUUID()
		Repo.signIn("reset", buildJsonObject { put("code", code) })
		assertEquals(2L, Repo.state.value?.me?.id)
		assertEquals(0, Repo.status.value.pending)
		assertTrue(ops.isEmpty())
		assertEquals(1, store.load(origin, 1)?.queue?.size)
		assertFalse(folder.root.walk().filter { it.isFile }.any { code in it.readText() })
	}

	@Test fun signOutDeletesSnapshot() = runBlocking {
		val name = store.snapshot(origin, 1).name.removeSuffix("-1.json")
		val corrupt = folder.root.resolve("$name-1.corrupt-123.json").apply { writeText("{}") }
		val other = folder.root.resolve("$name-12.corrupt-123.json").apply { writeText("{}") }
		Repo.signOut()
		assertFalse(store.snapshot(origin, 1).exists())
		assertFalse(corrupt.exists())
		assertTrue(other.exists())
		Repo.start(store, ::request)
		assertNull(Repo.state.value)
		assertFalse(Repo.status.value.signedIn)
	}

	@Test fun offlineSignOutKeepsSession() = runBlocking {
		fail = 503
		assertFailsWith<ApiError> { Repo.signOut() }
		assertTrue(Repo.status.value.signedIn)
		assertNotNull(Repo.state.value)
		assertTrue(store.snapshot(origin, 1).exists())
	}

	@Test fun signOutDuringRefreshLeavesNothing() = runBlocking {
		val (reached, resume) = hold("state")
		val refresh = async(start = CoroutineStart.UNDISPATCHED) { Repo.refresh() }
		reached.await()
		val out = async(start = CoroutineStart.UNDISPATCHED) { Repo.signOut() }
		resume.complete(Unit)
		refresh.await()
		out.await()
		assertNull(Repo.state.value)
		assertFalse(Repo.status.value.signedIn)
		assertFalse(store.snapshot(origin, 1).exists())
	}

	@Test fun corruptSnapshotIsSetAside() = runBlocking {
		store.snapshot(origin, 1).writeText("{broken")
		Repo.start(store, ::request)
		assertTrue(Repo.status.value.signedIn)
		assertNull(Repo.state.value)
		assertEquals(1L, Repo.refresh()?.me?.id)
		assertEquals(1, folder.root.listFiles()!!.count { ".corrupt-" in it.name })
	}

	@Test fun themeFollowsTheAccount() = runBlocking {
		// Another device picked one.
		theme = "coral"
		Repo.refresh()
		assertEquals("coral", Repo.settings.value.theme)
		// Picked here: sent, also when the first try fails, and never replaced by the old one.
		Repo.setTheme("lime")
		before = { if (it == "theme") throw IOException() }
		Repo.refresh()
		assertEquals("coral", theme)
		assertEquals("lime", Repo.settings.value.theme)
		before = {}
		Repo.refresh()
		assertEquals("lime", theme)
		theme = "neon"
		Repo.refresh()
		assertEquals("neon", Repo.settings.value.theme)
	}

	@Test fun unsentThemeStaysWithItsAccount() = runBlocking {
		before = { if (it == "theme") throw IOException() }
		Repo.setTheme("lime")
		Repo.refresh()
		before = {}
		user = 2
		theme = "coral"
		Repo.signIn("login", empty)
		assertEquals("coral", theme)
		assertEquals("coral", Repo.settings.value.theme)
	}

	@Test fun olderServerKeepsTheLocalTheme() = runBlocking {
		Repo.setTheme("brass")
		before = { if (it == "theme") error("The server does not know this action") }
		Repo.refresh()
		assertEquals("brass", Repo.settings.value.theme)
		// After its update the account takes over what is set here.
		before = {}
		theme = ""
		Repo.refresh()
		assertEquals("brass", theme)
	}

	@Test fun settingsDoNotWaitForSync() = runBlocking {
		val (reached, resume) = hold("state")
		val refresh = async(start = CoroutineStart.UNDISPATCHED) { Repo.refresh() }
		reached.await()
		withTimeout(3000) { Repo.setLive(true) }
		assertTrue(Repo.settings.value.live)
		resume.complete(Unit)
		refresh.await()
		assertTrue(Repo.settings.value.live)
	}

	@Test fun transfersDoNotBlockWrites() = runBlocking {
		val (reached, resume) = hold("upload")
		val upload = async(start = CoroutineStart.UNDISPATCHED) { Repo.online("upload", edit) }
		reached.await()
		withTimeout(3000) { Repo.write("save", edit) }
		assertEquals(1, ops.size)
		resume.complete(Unit)
		assertEquals(empty, upload.await())
	}

	@Test fun transfersRunOffCallerThread() = runBlocking {
		val caller = Thread.currentThread()
		val threads = mutableListOf<Thread>()
		before = { if (it == "upload") threads += Thread.currentThread() }
		Repo.online("upload", edit)
		assertNotEquals(caller, threads.single())
	}

	@Test fun changeServerKeepsEachServerSession() = runBlocking {
		Repo.changeServer("https://other.test")
		assertFalse(Repo.status.value.signedIn)
		assertNull(Repo.state.value)
		Repo.changeServer(origin)
		assertTrue(Repo.status.value.signedIn)
		assertEquals(1L, Repo.state.value?.me?.id)
	}

	private suspend fun useLocalRequest(
		tasks: MutableMap<Long, Task> = mutableMapOf(),
		onLocal: suspend (String, String, JsonObject) -> Unit = { _, _, _ -> },
	) = Repo.start(store) { server, cookies, action, data ->
		if (server != localOrigin) request(server, cookies, action, data)
		else {
			assertEquals("local", cookies.read())
			onLocal(server, action, data)
			when (action) {
				"state" -> json.encodeToJsonElement(State(Me(1, ""), tasks = tasks.values.toList()))
				"save" -> {
					val id = (tasks.keys.maxOrNull() ?: 0) + 1
					tasks[id] = Task(id, data.getValue("title").jsonPrimitive.content, v = 1)
					buildJsonObject { put("id", id); put("v", 1) }
				}
				else -> error("Unexpected local action $action")
			}
		}
	}

	@Test fun `local writes go to the local request`() = runBlocking {
		val calls = mutableListOf<Pair<String, String>>()
		useLocalRequest { server, action, _ -> calls += server to action }
		Repo.startLocal()
		val reply = Repo.write("save", taskPayload(Task(0, "Local task")))
		assertEquals(listOf(localOrigin to "state", localOrigin to "save"), calls)
		assertEquals(1L, reply.getValue("id").jsonPrimitive.long)
		assertEquals("Local task", Repo.state.value?.tasks?.single()?.title)
		assertEquals(Status(signedIn = true), Repo.status.value)
	}

	@Test fun `failed local startup keeps the mode picker and can be retried`() = runBlocking {
		store.preferences.edit { it.clear() }
		var broken = true
		useLocalRequest { _, _, _ -> if (broken) throw IOException("Database unavailable") }

		assertFailsWith<IOException> { Repo.startLocal() }
		assertEquals("", Repo.settings.value.server)
		assertFalse(Repo.status.value.signedIn)

		broken = false
		Repo.startLocal()
		assertTrue(Repo.settings.value.local)
		assertEquals(1L, Repo.state.value?.me?.id)
	}

	@Test fun `a local backup can be restored from the mode picker`() = runBlocking {
		store.preferences.edit { it.clear() }
		val tasks = mutableMapOf<Long, Task>()
		useLocalRequest(tasks)
		val task = Task(42, "From backup", v = 1)

		Repo.importData(folder.root, input = { byteArrayOf(1).inputStream() }, recover = true) {
			tasks[task.id] = task
		}

		Repo.startLocal()
		assertEquals(listOf(task), Repo.state.value?.tasks)
	}

	@Test fun `a slow import source leaves the local write mutex free`() = runBlocking {
		useLocalRequest()
		Repo.startLocal()
		val reading = CompletableDeferred<Unit>()
		val resume = CountDownLatch(1)
		val importing = async {
			Repo.importData(folder.root, input = {
				reading.complete(Unit)
				check(resume.await(5, TimeUnit.SECONDS))
				byteArrayOf(1).inputStream()
			}) { }
		}
		try {
			reading.await()
			withTimeout(2_000) { Repo.write("save", taskPayload(Task(0, "During copy"))) }
		} finally {
			resume.countDown()
		}
		importing.await()
		assertEquals("During copy", Repo.state.value?.tasks?.single()?.title)
	}

	@Test fun `a refresh queued during local replacement gets a neutral error`() = runBlocking {
		useLocalRequest()
		Repo.startLocal()
		val replacing = CompletableDeferred<Unit>()
		val resume = CompletableDeferred<Unit>()
		val importing = async {
			Repo.importData(folder.root, input = { byteArrayOf(1).inputStream() }) {
				replacing.complete(Unit)
				resume.await()
			}
		}
		replacing.await()
		val refreshing = async(start = CoroutineStart.UNDISPATCHED) {
			assertFailsWith<ApiError> { Repo.refresh() }
		}
		resume.complete(Unit)
		importing.await()
		val failure = refreshing.await()
		assertEquals(409, failure.status)
		assertEquals("Request failed", failure.message)
		assertTrue(Repo.status.value.signedIn)
	}

	@Test fun `starting local keeps an existing database`() = runBlocking {
		store.preferences.edit { it.clear() }
		val task = Task(42, "Restored task", v = 1)
		useLocalRequest(mutableMapOf(task.id to task))
		assertNull(Repo.state.value)
		Repo.startLocal()
		assertTrue(Repo.settings.value.local)
		assertTrue(Repo.status.value.signedIn)
		assertEquals(listOf(task), Repo.state.value?.tasks)
		assertEquals(listOf(task), store.load(localOrigin, 1)?.base?.tasks)
	}

	@Test fun `switching to a server and back resumes local`() = runBlocking {
		enqueueOffline()
		val serverQueue = store.load(origin, 1)?.queue
		assertEquals(1, serverQueue?.size)
		useLocalRequest()
		Repo.startLocal()
		Repo.write("save", taskPayload(Task(0, "Local task")))
		Repo.changeServer("https://a.example")
		assertFalse(Repo.status.value.signedIn)
		Repo.startLocal()
		assertEquals("Local task", Repo.state.value?.tasks?.single()?.title)
		assertEquals(0, Repo.status.value.pending)
		assertEquals(serverQueue, store.load(origin, 1)?.queue)
	}

	@Test fun `local mode rejects session operations without sending a request`() = runBlocking {
		useLocalRequest()
		Repo.startLocal()
		Repo.setLive(true)
		assertFalse(Repo.settings.value.live)
		assertEquals(400, assertFailsWith<ApiError> { Repo.signOut() }.status)
		assertEquals(400, assertFailsWith<ApiError> { Repo.signIn("login", empty) }.status)
		assertEquals(400, assertFailsWith<ApiError> { Repo.waitForChange("") }.status)
		assertEquals(400, assertFailsWith<ApiError> { Repo.changeServer(localOrigin) }.status)
		assertTrue(Repo.status.value.signedIn)
	}

	@Test fun `a local write failure keeps its op without going offline`() = runBlocking {
		val sent = mutableListOf<String>()
		var failLocally = true
		var scheduled = 0
		Repo.onWrite = { scheduled++ }
		useLocalRequest { _, action, body ->
			if (action == "save") {
				sent += body.getValue("op").jsonPrimitive.content
				if (failLocally) throw IOException("Database unavailable")
			}
		}
		Repo.startLocal()
		assertFailsWith<IOException> { Repo.write("save", taskPayload(Task(0, "Retry"))) }
		assertFalse(Repo.status.value.offline)
		assertEquals(1, Repo.status.value.pending)
		assertEquals(0, scheduled)
		Repo.changeServer("https://a.example")
		failLocally = false
		Repo.startLocal()
		assertEquals(2, sent.size)
		assertEquals(sent.first(), sent.last())
		assertEquals(Status(signedIn = true), Repo.status.value)
		assertEquals("Retry", Repo.state.value?.tasks?.single()?.title)
	}

	@Test fun onlineConflictDoesNotSignOut() = runBlocking {
		fail = 409
		assertFailsWith<ApiError> { Repo.online("widget") }
		assertTrue(Repo.status.value.signedIn)
	}

	@Test fun writeWithoutSnapshotKeepsSession() = runBlocking {
		forgetAccount()
		assertEquals(409, assertFailsWith<ApiError> { Repo.write("save", edit) }.status)
		assertTrue(Repo.status.value.signedIn)
	}

	@Test fun firstLoadDoesNotRejectWaitingCallers() = runBlocking {
		forgetAccount()
		val (reached, resume) = hold("state")
		val refresh = async(start = CoroutineStart.UNDISPATCHED) { Repo.refresh() }
		reached.await()
		val widget = async(start = CoroutineStart.UNDISPATCHED) { Repo.online("widget") }
		resume.complete(Unit)
		refresh.await()
		assertEquals(JsonArray(emptyList()), widget.await())
	}

	@Test fun backgroundSyncOnlyWhenQueued() = runBlocking {
		var scheduled = 0
		Repo.onWrite = { scheduled++ }
		Repo.write("save", edit)
		assertEquals(0, scheduled)
		fail = 503
		Repo.write("save", edit)
		assertEquals(1, scheduled)
	}

	@Test fun legacyTokenHonorsRevokedCookie() {
		val revoked = Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest("pair=ab12".encodeToByteArray()))
		assertEquals("ab12", legacyToken("x=1; pair=ab12; y=2", null))
		assertEquals("ab12", legacyToken("pair=ab12", "other"))
		assertNull(legacyToken("pair=ab12", revoked))
		assertNull(legacyToken("pair=NOT-HEX", null))
		assertNull(legacyToken("other=ab12", null))
		assertNull(legacyToken(null, null))
	}

	@Test fun directRejectionRollsBack() = runBlocking {
		fail = 400
		assertFailsWith<ApiError> { Repo.write("save", edit) }
		assertEquals(0, Repo.status.value.pending)
		assertTrue(Repo.state.value!!.tasks.isEmpty())
	}

	@Test fun staleWaitCannotRestoreSession() = runBlocking {
		val waiting = CompletableDeferred<Unit>()
		val resume = CompletableDeferred<Unit>()
		before = { if (it == "wait") { waiting.complete(Unit); resume.await() } }
		val poll = async { runCatching { Repo.waitForChange("") } }
		withTimeout(3000) {
			waiting.await()
			Repo.signOut()
			resume.complete(Unit)
			assertTrue(poll.await().isFailure)
		}
		assertNull(Repo.state.value)
		assertFalse(Repo.status.value.signedIn)
	}

	@Test fun failedSnapshotDoesNotPublishAndReceiptRetriesSameOp() = runBlocking {
		val block = folder.root.resolve(store.snapshot(origin, 1).name + ".tmp")
		assertTrue(block.mkdir())
		assertFailsWith<IOException> { Repo.write("save", edit) }
		assertEquals(0, Repo.status.value.pending)
		assertTrue(ops.isEmpty())
		block.delete()
		before = { if (it == "save") block.mkdir() }
		assertFailsWith<IOException> { Repo.write("save", edit) }
		assertEquals(1, Repo.status.value.pending)
		block.delete()
		before = {}
		Repo.refresh()
		assertEquals(2, ops.size)
		assertEquals(ops.first(), ops.last())
	}

	@Test fun completedTasksAreShownPerProjectAndServer() = runBlocking {
		Repo.setShowsDone(View.Inbox, true)
		Repo.setShowsDone(View.ProjectView(10), true)
		Repo.setShowsDone(View.ProjectView(10), false)
		assertTrue(Repo.settings.value.showsDone(View.Inbox))
		assertFalse(Repo.settings.value.showsDone(View.ProjectView(10)))
		assertFalse(Repo.settings.value.showsDone(View.Today))
		Repo.setShowsDone(View.Today, true)
		assertTrue(Repo.settings.value.showsDone(View.Today))
		Repo.setShowsDone(View.Today, false)
		assertFalse(Repo.settings.value.showsDone(View.Today))
		assertTrue(Repo.settings.value.showsDone(View.Inbox))
		assertFalse(Repo.settings.value.copy(server = "https://other.test").showsDone(View.Inbox))
	}

	@Test fun foldedTasksAreKeptPerServer() = runBlocking {
		Repo.setTaskFolded(4, true)
		Repo.setTaskFolded(5, true)
		Repo.setTaskFolded(5, false)
		assertEquals(setOf(4L), Repo.settings.value.foldedTasks())
		assertTrue(Repo.settings.value.foldedProjects().isEmpty())
		assertTrue(Repo.settings.value.copy(server = "https://other.test").foldedTasks().isEmpty())
	}

	@Test fun undoReopensOnlyWhatCameAlong() = runBlocking {
		Repo.writeAll { _, add ->
			val trip = add("save", taskPayload(Task(0, "Trip"))).getValue("id").jsonPrimitive.long
			val hotel = add("save", taskPayload(Task(0, "Hotel", parent = trip)))
			add("save", taskPayload(Task(0, "Train", parent = trip))).let { add("toggle", it) }
			val below = add("toggle", buildJsonObject { put("id", trip); put("v", 1) }).getValue("below").jsonArray.map { it.jsonPrimitive.long }
			assertEquals(listOf(hotel.getValue("id").jsonPrimitive.long), below)
		}
		Unit
	}
}
