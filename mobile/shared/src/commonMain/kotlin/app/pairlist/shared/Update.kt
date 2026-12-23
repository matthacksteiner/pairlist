package app.pairlist.shared

import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable

/** One line of the release notes. Ids count up, so what a version lacks is every entry above its own newest one. */
@Serializable
data class Note(val id: Int, val en: String, val de: String) {
	fun text(language: String) = if (language == "de") de else en
}

/** The update.json of a release, written by mobile/update-json.sh. */
@Serializable
data class Update(
	val build: Long,
	val name: String = "",
	val apk: String,
	val size: Long,
	val sha256: String,
	/** SHA-256 of the certificate the APK is signed with. */
	val certificate: String,
	val minSdk: Int,
	/** The lowest protocol of a server the release works with. */
	val protocol: Int = 1,
	val notes: List<Note> = emptyList(),
)

/** The app as it is on this device. */
data class Installed(val build: Long, val certificate: String, val sdk: Int, val notes: List<Note>)

const val checkAgain = 24 * 60 * 60_000L
const val checkRetry = 60 * 60_000L

fun parseNotes(text: String): List<Note> = decode<List<Note>>(text).orEmpty()

fun parseUpdate(text: String): Update? = decode<Update>(text)

private inline fun <reified T> decode(text: String): T? = try {
	json.decodeFromString<T>(text)
} catch (_: SerializationException) {
	null
} catch (_: IllegalArgumentException) {
	null
}

private fun List<Note>.newest() = maxOfOrNull { it.id } ?: 0

/** The release is newer and Android would install it over this app. */
fun Update.fits(installed: Installed) =
	build > installed.build && certificate.equals(installed.certificate, ignoreCase = true) && minSdk <= installed.sdk

fun Update.missing(installed: Installed) = installed.notes.newest().let { newest -> notes.filter { it.id > newest } }

/** Worth a line above the list: there is news, and none of it was dismissed before. [seen] is the newest dismissed note. */
fun Update.hints(installed: Installed, seen: Int) = fits(installed) && missing(installed).any { it.id > seen }

fun Update.needsServer(state: State, local: Boolean) = !local && protocol > state.protocol

/** A [next] far ahead comes from a clock that was wrong then. */
fun checkDue(now: Long, next: Long) = now >= next || next - now > checkAgain
