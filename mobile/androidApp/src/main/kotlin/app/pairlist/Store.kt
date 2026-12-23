package app.pairlist

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import app.pairlist.shared.Record
import app.pairlist.shared.json
import app.pairlist.shared.View
import app.pairlist.shared.localOrigin
import app.pairlist.shared.projectOf
import kotlinx.coroutines.flow.first
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.MessageDigest

internal val Context.preferences by preferencesDataStore("pairlist", corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() })

data class Settings(
	val server: String = "",
	val language: String = "",
	val appearance: String = "system",
	val theme: String = "lemon",
	val live: Boolean = false,
	val seenIds: Set<String> = emptySet(),
	// Views that also list their completed tasks, as "server id" of the project. 0 is the inbox, "today" is Today.
	val withDone: Set<String> = emptySet(),
	// Projects whose subprojects are hidden, as "server id".
	val folded: Set<String> = emptySet(),
	// Tasks whose subtasks are hidden, as "server id".
	val foldedTasks: Set<String> = emptySet(),
	// Minutes until a snoozed reminder comes back.
	val snooze: Int = 30,
	// False until the introduction after the first start was finished or skipped.
	val introDone: Boolean = false,
	// Look for new versions of the app.
	val updates: Boolean = true,
	// The last update.json that was read, empty before the first one.
	val published: String = "",
	// The newest release note that was dismissed.
	val notesSeen: Int = 0,
	// When to look for a new version again, in epoch milliseconds.
	val nextCheck: Long = 0,
) {
	val local: Boolean get() = server == localOrigin

	private fun here(keys: Set<String>): Set<Long> = keys.filter { it.startsWith("$server ") }.mapNotNull { it.substringAfterLast(' ').toLongOrNull() }.toSet()
	fun foldedProjects() = here(folded)
	fun foldedTasks() = here(foldedTasks)
	fun showsDone(view: View) = doneKey(view)?.let { "$server $it" in withDone } == true
}

// Null for a view that cannot list completed tasks.
internal fun doneKey(view: View) = if (view is View.Today) "today" else projectOf(view)?.toString()

internal val serverKey = stringPreferencesKey("server")
internal val languageKey = stringPreferencesKey("language")
internal val appearanceKey = stringPreferencesKey("appearance")
internal val themeKey = stringPreferencesKey("theme")
// The account whose choice the server does not have yet.
internal val themeUnsentKey = stringPreferencesKey("themeUnsentFor")
internal val liveKey = booleanPreferencesKey("live")
internal val seenKey = stringSetPreferencesKey("seenIds")
internal val withDoneKey = stringSetPreferencesKey("withDone")
internal val foldedKey = stringSetPreferencesKey("foldedProjects")
internal val foldedTasksKey = stringSetPreferencesKey("foldedTasks")
internal val snoozeKey = intPreferencesKey("snooze")
internal val migratedKey = booleanPreferencesKey("migrated")
internal val introDoneKey = booleanPreferencesKey("introDone")
internal val updatesKey = booleanPreferencesKey("updates")
internal val publishedKey = stringPreferencesKey("published")
internal val notesSeenKey = intPreferencesKey("notesSeen")
internal val nextCheckKey = longPreferencesKey("nextCheck")

// Written once, when the key is missing: an install that already has a server or the
// local mode came from a version without the introduction and skips it.
internal fun introDefault(server: String) = server.isNotEmpty()
internal fun cookieKey(origin: String) = stringPreferencesKey("cookie:$origin")
internal fun accountKey(origin: String) = longPreferencesKey("account:$origin")

internal fun Preferences.settings() = Settings(
	this[serverKey].orEmpty(), this[languageKey].orEmpty(), this[appearanceKey] ?: "system", this[themeKey] ?: "lemon",
	this[liveKey] ?: false, this[seenKey].orEmpty(), this[withDoneKey].orEmpty(), this[foldedKey].orEmpty(), this[foldedTasksKey].orEmpty(),
	this[snoozeKey] ?: 30, this[introDoneKey] ?: false,
	this[updatesKey] ?: true, this[publishedKey].orEmpty(), this[notesSeenKey] ?: 0, this[nextCheckKey] ?: 0,
)

internal class Store(private val dir: File, val preferences: DataStore<Preferences>) {
	suspend fun read() = preferences.data.first()

	fun snapshot(origin: String, id: Long): File {
		val hash = MessageDigest.getInstance("SHA-256").digest(origin.encodeToByteArray()).toHexString()
		return File(dir, "state-$hash-$id.json")
	}

	// An unreadable snapshot (model change, damaged copy) must not brick the app. It is set aside, not
	// deleted, so its queue can still be recovered by hand, and the account starts from a fresh state.
	fun load(origin: String, id: Long): Record? {
		val file = snapshot(origin, id)
		if (!file.exists()) return null
		return try {
			json.decodeFromString<Record>(file.readText()).also { check(it.base?.me?.id == id) }
		} catch (_: IllegalArgumentException) {
			setAside(file)
		} catch (_: IllegalStateException) {
			setAside(file)
		}
	}

	private fun setAside(file: File): Record? {
		val corrupt = File(file.parentFile, file.name.removeSuffix(".json") + ".corrupt-${System.currentTimeMillis()}.json")
		Files.move(file.toPath(), corrupt.toPath(), ATOMIC_MOVE)
		return null
	}

	// Explicit sign-out only: the queue is empty by then, so the account leaves no data behind,
	// including copies set aside as corrupt.
	fun forget(origin: String, id: Long) {
		val file = snapshot(origin, id)
		val corrupt = file.name.removeSuffix(".json") + ".corrupt-"
		dir.listFiles { _, name -> name.startsWith(corrupt) }?.forEach { it.delete() }
		File(file.path + ".tmp").delete()
		file.delete()
	}

	// Repo holds the mutex across the entire read/modify/write, including the atomic rename.
	fun save(origin: String, record: Record) {
		val file = snapshot(origin, requireNotNull(record.base).me.id)
		val tmp = File(file.path + ".tmp")
		tmp.outputStream().use {
			it.write(json.encodeToString(record).encodeToByteArray())
			it.fd.sync()
		}
		Files.move(tmp.toPath(), file.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
	}
}
