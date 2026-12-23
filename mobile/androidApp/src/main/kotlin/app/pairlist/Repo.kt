package app.pairlist

import android.content.Context
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.edit
import app.pairlist.shared.*
import app.pairlist.shared.Record
import app.pairlist.shared.local.AndroidDb
import app.pairlist.shared.local.LocalEnv
import app.pairlist.shared.local.VoiceAccess
import app.pairlist.shared.local.localCall
import app.pairlist.shared.local.localDatabase
import app.pairlist.shared.local.localUser
import app.pairlist.shared.local.openAndroidDb
import app.pairlist.shared.local.prepareLocalVoice
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.*
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.util.UUID

data class Status(
	val pending: Int = 0,
	val offline: Boolean = false,
	val conflict: String? = null,
	val signedIn: Boolean = false,
	// When the snapshot last came from the server, in epoch milliseconds. 0 when unknown.
	val fetched: Long = 0,
)

internal typealias Request = suspend (String, CookieJar, String, JsonObject) -> JsonElement
private val empty = JsonObject(emptyMap())
private val client by lazy {
	HttpClient(OkHttp) {
		followRedirects = false
		expectSuccess = false
		install(HttpTimeout) {
			connectTimeoutMillis = 12_000
			requestTimeoutMillis = 20_000
			socketTimeoutMillis = 20_000
		}
	}
}

private fun unauthorized(): Nothing = throw ApiError(401, "Sign in again")
// Like offline.js, only 401 ends the session. flush already maps a queued write's 409 "Sign in again" to 401.
private fun ApiError.expired() = status == 401
// Remote transfers run outside the mutex so a stalled connection cannot block toggles or refreshes.

object Repo {
	private val mutex = Mutex()
	private val importLock = Mutex()
	// Settings are written outside the main mutex; this lock only keeps prefs.value in DataStore order.
	private val settingsLock = Mutex()
	private lateinit var store: Store
	private lateinit var request: Request
	private var initialized = false
	private var localEnvironment: (() -> LocalEnv)? = null
	// Opened on the first local request. Access stays under mutex, including transfers.
	private var localDb: AndroidDb? = null
	private val current = MutableStateFlow<State?>(null)
	private val sync = MutableStateFlow(Status())
	private val prefs = MutableStateFlow(Settings())
	val state = current.asStateFlow()
	val status = sync.asStateFlow()
	val settings = prefs.asStateFlow()
	@Volatile var onChanged: (State?) -> Unit = {}
	internal var onWrite: () -> Unit = {}

	private val origin get() = prefs.value.server
	private var record: Record? = null
	@Volatile private var token: String? = null
	@Volatile private var generation = 0L

	suspend fun init(context: Context) = withContext(Dispatchers.IO) {
		mutex.withLock {
			if (initialized) return@withLock
			val app = context.applicationContext
			migrateFromWebView(app)
			app.preferences.edit { if (it[introDoneKey] == null) it[introDoneKey] = introDefault(it[serverKey].orEmpty()) }
			val env = {
				LocalEnv(deviceDb(app), System::currentTimeMillis,
					VoiceAccess({ readVoiceKey(app) }, { writeVoiceKey(app, it) }, client))
			}
			restore(Store(app.filesDir, app.preferences), env) { server, jar, action, body ->
				if (server == localOrigin) localCall(env(), action, body)
				else Api(server, jar, client).call(action, body)
			}
			if (prefs.value.local && token != null) refreshLocked()
			initialized = true
		}
	}

	private fun deviceDb(context: Context) = localDb ?: openAndroidDb(context).also { localDb = it }

	suspend fun localExportHint(context: Context): Boolean = locked {
		if (!prefs.value.local) return@locked false
		checkpointLocal(deviceDb(context))
		needsExportHint(context.getDatabasePath(localDatabase))
	}

	suspend fun exportData(context: Context, output: () -> OutputStream) = locked {
		if (!prefs.value.local) throw ApiError(400, "Request failed")
		val db = deviceDb(context)
		output().use { exportLocal(db, context.getDatabasePath(localDatabase), it) }
	}

	suspend fun importData(context: Context, recover: Boolean = false, input: () -> InputStream) {
		val file = context.getDatabasePath(localDatabase)
		val dir = checkNotNull(file.parentFile)
		importData(dir, input, recover) { staging ->
			replaceLocal(staging, dir, ::openAndroidDb) {
				localDb?.let { db ->
					if (!recover) checkpointLocal(db)
					db.close()
					localDb = null
				}
				// The imported address may belong to another service.
				writeVoiceKey(context, null)
				for (suffix in listOf("-wal", "-shm", "-journal")) {
					Files.deleteIfExists(File(file.path + suffix).toPath())
				}
				store.forget(localOrigin, localUser)
			}
		}
	}

	internal suspend fun importData(
		dir: File, input: () -> InputStream, recover: Boolean = false, replace: suspend (File) -> Unit,
	) {
		val expected = generation
		if (!prefs.value.local && !(recover && origin.isEmpty())) throw ApiError(400, "Request failed")
		withContext(Dispatchers.IO) {
			importLock.withLock {
				val staging = stageLocalImport(dir, input)
				try {
					locked(expected, wasLocal = true) {
						withContext(NonCancellable) {
							replace(staging)
							// Queued callers may still refer to task IDs from the previous database.
							generation++
							record = null
							if (prefs.value.local && token != null) refreshLocked()
						}
					}
				} finally {
					staging.deleteRecursively()
				}
			}
		}
	}

	internal suspend fun start(storage: Store, send: Request) = mutex.withLock { restore(storage, null, send) }

	private suspend fun restore(storage: Store, env: (() -> LocalEnv)?, send: Request) {
		val saved = storage.read()
		val server = saved[serverKey].orEmpty()
		val cookie = saved[cookieKey(server)]
		val snapshot = if (cookie == null) null else saved[accountKey(server)]?.let { storage.load(server, it) }
		store = storage
		request = send
		localEnvironment = env
		prefs.value = saved.settings()
		token = cookie
		generation++
		publish(snapshot, false)
	}

	private fun publish(next: Record?, offline: Boolean) {
		record = next
		current.value = next?.let(::preview)
		sync.value = Status(next?.queue?.size ?: 0, offline, next?.conflict, token != null, next?.fetched ?: 0)
		onChanged(current.value)
	}

	private suspend fun edit(change: (MutablePreferences) -> Unit) = settingsLock.withLock {
		store.preferences.edit { change(it) }.also { prefs.value = it.settings() }
	}

	// Settings never wait behind a sync and are not tied to a session, so Live "Stop" always sticks.
	private suspend fun setting(change: (MutablePreferences) -> Unit) {
		withContext(Dispatchers.IO + NonCancellable) { edit(change) }
	}

	suspend fun setLanguage(value: String) = setting { it[languageKey] = value }
	suspend fun setAppearance(value: String) = setting { it[appearanceKey] = value }
	suspend fun setSnooze(minutes: Int) = setting { it[snoozeKey] = minutes }
	suspend fun setIntroDone(value: Boolean) = setting { it[introDoneKey] = value }
	suspend fun setUpdates(on: Boolean) = setting { it[updatesKey] = on }
	suspend fun setNotesSeen(id: Int) = setting { it[notesSeenKey] = maxOf(id, it[notesSeenKey] ?: 0) }
	// A check that found nothing readable keeps the last result.
	suspend fun setPublished(text: String?, next: Long) = setting {
		if (text != null) it[publishedKey] = text
		it[nextCheckKey] = next
	}
	suspend fun setTheme(value: String) = setting { it[themeKey] = value; it[themeUnsentKey] = "$origin ${state.value?.me?.id}" }
	// Turning Live off always sticks; turning it on is dropped when the session ended since the caller started.
	suspend fun setLive(value: Boolean) {
		val expected = generation
		withContext(Dispatchers.IO + NonCancellable) {
			settingsLock.withLock {
				if (value && (expected != generation || token == null || prefs.value.local)) return@withLock
				store.preferences.edit { it[liveKey] = value }.also { prefs.value = it.settings() }
			}
		}
	}
	suspend fun setShowsDone(view: View, on: Boolean) = setting {
		val key = "$origin ${doneKey(view) ?: return@setting}"
		it[withDoneKey] = it[withDoneKey].orEmpty().let { all -> if (on) all + key else all - key }
	}
	suspend fun setFolded(project: Long, on: Boolean) = setting {
		val key = "$origin $project"
		it[foldedKey] = it[foldedKey].orEmpty().let { all -> if (on) all + key else all - key }
	}
	suspend fun setTaskFolded(task: Long, on: Boolean) = setting {
		val key = "$origin $task"
		it[foldedTasksKey] = it[foldedTasksKey].orEmpty().let { all -> if (on) all + key else all - key }
	}
	suspend fun setSeenIds(value: Set<String>) = setting { it[seenKey] = value }

	private fun checkGeneration(expected: Long, wasLocal: Boolean) {
		if (expected == generation) return
		if (wasLocal || prefs.value.local) throw ApiError(409, "Request failed")
		unauthorized()
	}

	private suspend fun <T> locked(
		expected: Long = generation, wasLocal: Boolean = prefs.value.local, block: suspend () -> T,
	): T {
		return withContext(Dispatchers.IO) {
			mutex.withLock {
				checkGeneration(expected, wasLocal)
				try {
					block()
				} catch (e: ApiError) {
					if (e.expired() && token != null && !prefs.value.local) detach()
					throw e
				}
			}
		}
	}

	private suspend fun detach() = withContext(NonCancellable) {
		edit {
			it.remove(cookieKey(origin))
			it.remove(accountKey(origin))
			it[liveKey] = false
		}
		token = null
		generation++
		publish(null, false)
	}

	// Like the WebView app, every server keeps its own cookie and queue; switching back resumes that session.
	suspend fun changeServer(origin: String) = locked {
		val server = if (origin.isBlank()) "" else normalizeServer(origin) ?: throw ApiError(400, "Invalid server")
		if (server != this.origin) switchOrigin(server)
	}

	suspend fun startLocal() = locked {
		if (prefs.value.local && token != null) {
			refreshLocked()
		} else {
			val previous = origin
			val fresh = json.decodeFromJsonElement<State>(request(localOrigin, CookieJar({ "local" }, {}), "state", empty))
			withContext(NonCancellable) {
				switchOrigin(localOrigin)
				try {
					refreshLocked(fresh)
				} catch (e: Exception) {
					switchOrigin(previous)
					throw e
				}
			}
		}
		Unit
	}

	private suspend fun switchOrigin(server: String) = withContext(NonCancellable) {
		val saved = edit {
			it[serverKey] = server
			it[liveKey] = false
			if (server == localOrigin) it[cookieKey(server)] = "local"
		}
		token = saved[cookieKey(server)]
		generation++
		publish(token?.let { saved[accountKey(server)]?.let { id -> store.load(server, id) } }, false)
	}

	suspend fun signIn(action: String, data: JsonObject) = locked {
		if (prefs.value.local || action !in setOf("login", "register", "reset")) throw ApiError(400, "Request failed")
		if (origin.isEmpty()) throw ApiError(400, "Invalid server")
		detach()
		var cookie: String? = null
		request(origin, CookieJar({ null }, { cookie = it }), action, data)
		val issued = cookie ?: unauthorized()
		withContext(NonCancellable) {
			edit { it[cookieKey(origin)] = issued }
			token = issued
			generation++
			publish(null, false)
		}
		refreshLocked()
		Unit
	}

	// Like app.js: log out on the server first, so offline the user stays signed in and sees the error.
	// An explicit sign-out then deletes the account's snapshot (offline.js forgetOffline); 401 keeps it.
	suspend fun signOut() = locked {
		if (prefs.value.local) throw ApiError(400, "Request failed")
		if (sync.value.pending > 0) throw ApiError(409, "Sync first")
		if (token != null) {
			try {
				send("logout")
			} catch (e: ApiError) {
				if (!e.expired()) throw e
			}
		}
		val id = record?.base?.me?.id
		withContext(NonCancellable) {
			detach()
			if (id != null) store.forget(origin, id)
		}
	}

	private suspend fun send(action: String, data: JsonObject = empty): JsonElement {
		val cookie = token ?: unauthorized()
		if (action == "wait" && prefs.value.local) throw ApiError(400, "Request failed")
		return request(origin, CookieJar({ cookie }, {}), action, data)
	}

	suspend fun online(action: String, data: JsonObject = empty): JsonElement {
		if (action in setOf("login", "register", "reset", "logout", "save", "toggle", "delete")) throw ApiError(400, "Request failed")
		// A recording takes a while to understand, so it never holds the write mutex either.
		if (action in transferActions || action == "voice") return unlocked(action, data)
		return locked { send(action, data) }
	}

	// Release the mutex for remote long polls and transfers. Discard replies for an old session.
	// Encoding and parsing up to 8 MiB runs on IO for both backends.
	private suspend fun unlocked(action: String, data: JsonObject): JsonElement {
		val expected = generation
		val wasLocal = prefs.value.local
		return withContext(Dispatchers.IO) {
			val perform: suspend () -> JsonElement = mutex.withLock {
				checkGeneration(expected, wasLocal)
				val cookie = token ?: unauthorized()
				val env = localEnvironment
				if (prefs.value.local) {
					if (action != "voice" || env == null) return@withContext send(action, data)
					prepareLocalVoice(env(), data)
				} else {
					val server = origin
					suspend { request(server, CookieJar({ cookie }, {}), action, data) }
				}
			}
			val result = try {
				perform()
			} catch (e: ApiError) {
				if (e.expired()) mutex.withLock { if (generation == expected && !wasLocal) detach() }
				throw e
			}
			checkGeneration(expected, wasLocal)
			result
		}
	}

	suspend fun waitForChange(cursor: String): String =
		unlocked("wait", buildJsonObject { put("cursor", cursor) }).jsonObject.getValue("cursor").jsonPrimitive.content

	private fun persist(next: Record) {
		store.save(origin, next)
		publish(next, false)
	}

	private suspend fun fetch(): State = json.decodeFromJsonElement(send("state"))

	suspend fun refresh(): State? = locked { if (token == null) null else refreshLocked() }

	private suspend fun refreshLocked(fetched: State? = null): State? {
		var fresh = try {
			fetched ?: fetch()
		} catch (e: Exception) {
			return disconnected(e)
		}
		val id = fresh.me.id
		var active = record
		if (active?.base?.me?.id != id) {
			val switched = active != null
			active = store.load(origin, id) ?: Record(fresh).also { store.save(origin, it) }
			edit { it[accountKey(origin)] = id }
			// Only a real account switch invalidates waiting callers, not the first load after migration.
			if (switched) generation++
			publish(active, false)
		}
		if (active.queue.isNotEmpty() && active.conflict == null) {
			val (updated, offline) = flushPending(active, System.currentTimeMillis(), false)
			if (offline) {
				publish(updated, true)
				return current.value
			}
			active = updated
			fresh = try {
				fetch()
			} catch (e: Exception) {
				return disconnected(e)
			}
			if (fresh.me.id != id) unauthorized()
		}
		// The device database is always current, so only a server stamps when it answered.
		val updated = active.copy(base = fresh, fetched = if (prefs.value.local) active.fetched else System.currentTimeMillis())
		if (updated != active) persist(updated) else publish(updated, false)
		try {
			syncTheme(fresh.me)
		} catch (e: CancellationException) {
			throw e
		} catch (e: Exception) {
			// The theme never makes a refresh fail. It is sent again with the next one.
			if (e is ApiError && e.expired()) throw e
		}
		return current.value
	}

	// Persist the theme with the active data. Light or dark stays in device settings.
	private suspend fun syncTheme(me: Me) {
		val theme = me.theme ?: return
		val mine = "$origin ${me.id}"
		val saved = store.read()
		val chosen = saved[themeKey]
		if (chosen != null && (saved[themeUnsentKey] == mine || theme.isEmpty())) {
			send("theme", buildJsonObject { put("theme", chosen) })
			edit { if (it[themeKey] == chosen) it.remove(themeUnsentKey) }
		} else if (theme.isNotEmpty() && theme != chosen) edit {
			// A choice made in the meantime wins.
			if (it[themeUnsentKey] == mine) return@edit
			it[themeKey] = theme
			it.remove(themeUnsentKey)
		}
	}

	private fun disconnected(e: Exception): State? {
		if (prefs.value.local || !isTemporary(e)) throw e
		publish(record, true)
		return current.value
	}

	// Without a loaded snapshot there is nothing to queue into; that is not an expired session.
	private fun loaded() = record ?: throw ApiError(409, "Sync first")

	suspend fun write(action: String, data: JsonObject): JsonObject = writeAll { _, add -> add(action, data) }.single()

	private suspend fun flushPending(
		queued: Record, now: Long, direct: Boolean, onReply: (JsonObject) -> Unit = {},
	): Pair<Record, Boolean> {
		var failure: Exception? = null
		val result = flush(queued, { action, data ->
			try {
				send(action, data).jsonObject.also(onReply)
			} catch (e: Exception) {
				failure = e
				throw e
			}
		}, now, direct, ::persist)
		// Keep the receipt and preview for a retry, but report a local storage failure to the caller.
		if (result.second && prefs.value.local) throw failure ?: ApiError(500, "Request failed")
		return result
	}

	// Writes that belong together. [build] sees the state they apply to, and no sync runs before all of them are queued,
	// so a later one can build on the id or version an earlier one returned. Gives the replies in order.
	suspend fun writeAll(build: (State, add: (String, JsonObject) -> JsonObject) -> Unit): List<JsonObject> = locked {
		if (prefs.value.local && loaded().queue.isNotEmpty()) refreshLocked()
		val previous = loaded()
		val now = System.currentTimeMillis()
		var queued = previous
		val local = mutableListOf<JsonObject>()
		build(preview(previous) ?: throw ApiError(409, "Sync first")) { action, data ->
			if (action !in setOf("save", "toggle", "delete")) throw ApiError(400, "Request failed")
			val (next, reply) = enqueue(queued, action, data, now) { UUID.randomUUID().toString() }
			queued = next
			reply.also { local += it }
		}
		if (local.isEmpty()) return@locked local
		store.save(origin, queued)
		publish(queued, sync.value.offline)
		try {
			if (previous.queue.isNotEmpty()) return@locked local
			val replies = mutableListOf<JsonObject>()
			val (updated, offline) = flushPending(queued, now, true) { replies += it }
			if (offline) publish(updated, true)
			// A reply flush could not use counts as not sent.
			val sent = queued.queue.size - updated.queue.size
			replies.take(sent) + local.drop(sent)
		} finally {
			// Background sync only when something is left to send, not after every direct write.
			if (!prefs.value.local && record?.queue?.isNotEmpty() == true) onWrite()
		}
	}

	suspend fun resolveConflict() = locked {
		persist(resolve(loaded()))
		refreshLocked()
		Unit
	}
}

fun sameSession(server: String, me: Long, current: Settings, state: State?, signedIn: Boolean) =
	signedIn && server == current.server && me == state?.me?.id

// The toggle shared by the app and the widget. null when the tap belongs to an account that is no longer active.
suspend fun toggleTask(task: Task, server: String, me: Long): JsonObject? {
	if (!sameSession(server, me, Repo.settings.value, Repo.state.value, Repo.status.value.signedIn)) return null
	return Repo.write("toggle", buildJsonObject { put("id", task.id); put("v", task.v) })
}
