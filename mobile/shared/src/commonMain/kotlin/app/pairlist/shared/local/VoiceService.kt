package app.pairlist.shared.local

import app.pairlist.shared.ApiError
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.timeout
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.forms.MultiPartFormDataContent
import io.ktor.client.request.forms.formData
import io.ktor.client.request.preparePost
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.URLBuilder
import io.ktor.http.Url
import io.ktor.http.content.OutgoingContent
import io.ktor.http.content.TextContent
import io.ktor.http.encodedPath
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import kotlin.io.encoding.Base64

// Port of server/voice.js. The JS is the source of truth.
@Serializable
internal data class VoiceProject(val name: String, val sections: List<String>, val people: List<String>)

@Serializable
internal data class VoiceContext(
	val now: String,
	val lang: String,
	val projects: List<VoiceProject>,
	val current: VoiceProject? = null,
	val labels: List<String>,
	val spoken: Boolean,
)

private val types = mapOf(
	"webm" to "audio/webm", "ogg" to "audio/ogg", "m4a" to "audio/mp4", "mp4" to "audio/mp4",
	"mp3" to "audio/mpeg", "wav" to "audio/wav", "aac" to "audio/aac", "flac" to "audio/flac",
)
private const val largest = 5 * 1024 * 1024
private val languages = mapOf(
	"en" to "English", "de" to "German", "fr" to "French", "es" to "Spanish", "it" to "Italian", "nl" to "Dutch",
)
private fun languageOf(lang: String?) = lang?.takeIf { it in languages } ?: "en"
private val inbox = mapOf(
	"en" to "Inbox", "de" to "Eingang", "fr" to "Boîte de réception", "es" to "Bandeja de entrada",
	"it" to "Posta in arrivo", "nl" to "Inbox",
)
private const val most = 50
private val weekdays = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")

private val presets = JsonArray(listOf(
	preset("best", "mistralai/voxtral-mini-transcribe-3-0", "anthropic/claude-haiku-5.5"),
	preset("cheap", "nvidia/nemotron-3.5-transcribe", "xiaomi/mimo-v2.6-flash"),
	preset("direct", "", "xiaomi/mimo-v2.6-flash"),
))
private fun preset(id: String, transcribe: String, model: String) = buildJsonObject {
	put("id", id)
	put("transcribe", transcribe)
	put("model", model)
}
private const val defaultUrl = "https://openrouter.ai/api/v1"

private const val whitespace = "\\t-\\r \\u00a0\\u1680\\u2000-\\u200a\\u2028\\u2029\\u202f\\u205f\\u3000\\ufeff"
private val spaces = Regex("[$whitespace]+")
private val titleMarker = Regex("(^|[$whitespace])[#/+@]+(?=[^$whitespace])")
private fun clean(value: JsonElement?, max: Int) = value.string().orEmpty().replace(spaces, " ").trim(' ').take(max)

private fun same(list: List<String>, name: String): String? {
	val wanted = name.replace(spaces, " ").trim(' ').take(100).lowercase()
	return wanted.takeIf { it.isNotEmpty() }?.let { list.find { it.lowercase() == wanted } }
}

// Date.parse carries dates such as February 30 into the next month.
private fun voiceDate(day: String): LocalDate? = runCatching {
	val number = day.substring(8).toInt()
	require(number in 1..31)
	LocalDate.parse(day.take(8) + "01").plus(number - 1, DateTimeUnit.DAY)
}.getOrNull()

internal fun voicePrompt(c: VoiceContext): String {
	val (day, time) = c.now.split("T")
	val weekday = voiceDate(day)?.let { weekdays[it.dayOfWeek.ordinal] } ?: "undefined"
	val transcriptField = if (c.spoken) "\"transcript\": \"\", " else ""
	val transcriptRule = if (c.spoken) "\n\t\t- \"transcript\": what was said, word for word, in the language spoken." else ""
	val language = languages[c.lang] ?: "undefined"
	val openProject = JsonPrimitive(c.current?.name ?: "Inbox")
	val projects = Json.encodeToString(c.projects)
	val labels = Json.encodeToString(c.labels)
	return """
		You turn a spoken note into tasks for a task list. Answer with one JSON object and nothing else:
		{$transcriptField"tasks": [{"title": "", "when": "", "project": "", "section": "", "person": "", "priority": 4, "labels": []}]}

		Rules:
		- One task for each thing to do, in the order spoken. If there is nothing to do, "tasks" is [].$transcriptRule
		- "title": short, in the language spoken, without the date, time, repetition, project or person.
		- "when": only the date, time and repetition that was said, in the language spoken, written like one of these: "tomorrow 9am", "morgen um 9 Uhr", "Friday", "next Monday at 14:30", "24.12.", "in 3 days", "in zwei Wochen", "every Monday", "jeden 15. im Monat", "every weekday at 7:30", "alle 2 Wochen". Empty if none was said.
		- When the speaker corrects themselves, keep only the correction. Leave out filler words such as "ähm" or "um".
		- Write numbers in "when" as digits: "um 9 Uhr", not "um neun".
		- "project", "section" and "person": only a name from the lists below, written exactly as listed, otherwise "". A section belongs to its project.
		- "priority": 1 for urgent, 2 for important, 3 for a little important, otherwise 4.
		- "labels": only names from the list below, otherwise [].

		Now: $weekday, $day, $time. App language: $language.
		Open project: $openProject
		Projects with their sections and people: $projects
		Labels: $labels
	""".trimIndent()
}

// Models often wrap JSON in a code fence or a sentence.
internal fun readReply(text: String): JsonObject? {
	val start = text.indexOf('{')
	val end = text.lastIndexOf('}')
	if (start < 0 || end < start) return null
	return runCatching { Json.parseToJsonElement(text.substring(start, end + 1)) as? JsonObject }
		.getOrNull()?.takeIf { it["tasks"] is JsonArray }
}

internal fun taskLines(tasks: JsonArray, c: VoiceContext): List<String> {
	val names = c.projects.map { it.name }
	return tasks.take(most).mapNotNull { item ->
		val t = item as? JsonObject ?: return@mapNotNull null
		// A word such as "#1" or "@home" in the title would be read as a marker.
		val title = clean(t["title"], 300).replace(titleMarker, "$1")
		if (title.isEmpty()) return@mapNotNull null
		val named = same(names, clean(t["project"], 100))
		val project = named?.let { c.projects[names.indexOf(it)] }
		val target = project ?: c.current
		val section = target?.let { same(it.sections, clean(t["section"], 100)) }
		val person = target?.let { same(it.people, clean(t["person"], 100)) }
		val labels = (t["labels"] as? JsonArray).orEmpty().mapNotNull {
			same(c.labels, clean(it, 50).trimStart('@'))
		}.distinct()
		buildList {
			add(title)
			clean(t["when"], 100).takeIf { it.isNotEmpty() }?.let(::add)
			t["priority"].integer()?.takeIf { it in 1..3 }?.let { add("p$it") }
			project?.let { add("#" + it.name) }
			section?.let { add("/$it") }
			person?.let { add("+$it") }
			labels.forEach { add("@$it") }
		}.joinToString(" ")
	}
}

private class Settings(val url: String, val key: String, val transcribe: String, val model: String) {
	fun ready() = url.isNotEmpty() && model.isNotEmpty() && key.isNotEmpty()
}

private fun read(env: LocalEnv): Settings {
	val s = env.db.all("SELECT key,value FROM settings WHERE key IN ('voiceUrl','voiceTranscribe','voiceModel')")
		.associate { it["key"] to (it["value"] as? String).orEmpty() }
	return Settings(
		s["voiceUrl"].orEmpty(), env.voice?.readKey().orEmpty(),
		s["voiceTranscribe"].orEmpty(), s["voiceModel"].orEmpty(),
	)
}

internal fun voiceReady(env: LocalEnv) = env.voice != null && read(env).ready()

private fun store(db: Db, key: String, value: String) {
	if (value.isNotEmpty()) db.run("INSERT OR REPLACE INTO settings VALUES(?,?)", key, value)
	else db.run("DELETE FROM settings WHERE key=?", key)
}

private fun shown(s: Settings) = buildJsonObject {
	val saved = s.url.isNotEmpty() || s.model.isNotEmpty()
	val first = presets[0].jsonObject
	put("url", if (saved) s.url else defaultUrl)
	put("transcribe", if (saved) JsonPrimitive(s.transcribe) else first.getValue("transcribe"))
	put("model", if (saved) JsonPrimitive(s.model) else first.getValue("model"))
	put("keySet", s.key.isNotEmpty())
	put("presets", presets)
}

private val httpAddress = Regex("^https?://[^/\\\\?#]+", RegexOption.IGNORE_CASE)

private fun parseAddress(address: String): Url? {
	if (!httpAddress.containsMatchIn(address)) return null
	return runCatching { Url(address) }.getOrNull()?.takeIf {
		it.host.isNotEmpty() && it.user == null && it.password == null && it.port in 1..65535
	}
}

private fun origin(url: Url) = Triple(url.protocol.name, url.host.lowercase(), url.port)

internal fun voiceSettings(env: LocalEnv, b: JsonObject): JsonObject {
	val access = env.voice ?: throw ApiError(400, "Request failed")
	val before = read(env)
	if (!b["save"].truthy()) return shown(before)
	fun field(name: String): String = b[name].string()?.takeIf { it.length <= 200 }
		?: throw ApiError(400, "Invalid request")
	val url = field("url").trim()
	val transcribe = field("transcribe").trim()
	val model = field("model").trim()
	val key = b["key"].string()
	checkRequest("key" !in b || (key != null && key.length <= 500))
	val next = parseAddress(url)
	checkRequest(url.isEmpty() || next != null, "Enter an http or https address")

	val moved = parseAddress(before.url)?.let(::origin) != next?.let(::origin)
	val clear = b["clearKey"].truthy()
	// Clear the old key before moving the address. Write a replacement only after
	// SQLite commits, so an interruption cannot send either key to the wrong service.
	if (moved || clear) access.writeKey(null)
	env.db.transaction {
		store(env.db, "voiceUrl", url)
		store(env.db, "voiceTranscribe", transcribe)
		store(env.db, "voiceModel", model)
	}
	if (!clear && !key.isNullOrBlank()) access.writeKey(key.trim())
	return shown(read(env))
}

private fun fail(message: String): Nothing = throw ApiError(424, message)

// The client has redirects disabled. Only status codes, never a service's own error text, are returned.
private suspend fun call(http: HttpClient, s: Settings, path: String, body: OutgoingContent): JsonElement {
	val endpoint = URLBuilder(checkNotNull(parseAddress(s.url))).apply {
		encodedPath = encodedPath.trimEnd('/') + path
	}.buildString()
	try {
		return http.preparePost(endpoint) {
			bearerAuth(s.key)
			setBody(body)
			timeout {
				requestTimeoutMillis = 55_000
				socketTimeoutMillis = 55_000
			}
		}.execute { response ->
			if (!response.status.isSuccess()) fail("The speech service answered " + response.status.value)
			val text = response.bodyAsText()
			runCatching { Json.parseToJsonElement(text) }.getOrNull()?.takeIf { it.truthy() }
				?: fail("The speech service sent no JSON")
		}
	} catch (_: HttpRequestTimeoutException) {
		fail("The speech service took too long")
	} catch (e: CancellationException) {
		throw e
	} catch (e: ApiError) {
		throw e
	} catch (_: Exception) {
		fail("The speech service is unreachable")
	}
}

private val dateTime = Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}T(?:(?:[01][0-9]|2[0-3]):[0-5][0-9]|24:00)")
private val base64 = Base64.withPadding(Base64.PaddingOption.ABSENT_OPTIONAL)

internal fun prepareVoiceRequest(env: LocalEnv, b: JsonObject): suspend () -> JsonObject {
	val http = env.voice?.http ?: throw ApiError(409, "Voice input is not set up")
	val s = read(env)
	checkRequest(s.ready(), "Voice input is not set up", 409)
	val format = b["format"].string().orEmpty()
	val contentType = types[format] ?: throw ApiError(400, "Unsupported recording")
	val encoded = b["audio"].string().orEmpty()
	checkRequest(encoded.isNotEmpty())
	checkRequest(encoded.length <= (largest + 2) / 3 * 4, "Recording too long")
	val audio = runCatching { base64.decode(encoded) }.getOrNull()
		?: throw ApiError(400, "Recording too long")
	checkRequest(audio.size in 1..largest, "Recording too long")
	val now = b["now"].string().orEmpty()
	checkRequest(dateTime.matches(now) && voiceDate(now.take(10)) != null)
	val lang = languageOf(b["lang"].string())

	val sections = env.db.all("SELECT * FROM sections WHERE p IN (SELECT id FROM projects)").groupBy { it["p"] }
	val known = projects(env.db).map { row ->
		row["id"] to VoiceProject(row["name"] as String, sections[row["id"]].orEmpty().map { it["name"] as String }, emptyList())
	} + (0L to VoiceProject(inbox.getValue(lang), emptyList(), emptyList()))
	val labels = voiceLabels(env.db).asSequence().flatMap { (it["labels"] as? String).orEmpty().split(spaces) }
		.map { it.trimStart('@') }.filter { it.isNotEmpty() }.distinct().take(200).toList()
	val c = VoiceContext(now, lang, known.map { it.second }, known.find { it.first == b["p"].integer() }?.second, labels, s.transcribe.isEmpty())
	return {
		withTimeoutOrNull(55_000) { recognize(http, s, c, format, contentType, audio, encoded) }
			?: fail("The speech service took too long")
	}
}

private suspend fun recognize(
	http: HttpClient, s: Settings, c: VoiceContext, format: String, contentType: String, audio: ByteArray, encoded: String,
): JsonObject {
	var transcript = ""
	if (s.transcribe.isNotEmpty()) {
		val form = MultiPartFormDataContent(formData {
			append("file", audio, Headers.build {
				append(HttpHeaders.ContentType, contentType)
				append(HttpHeaders.ContentDisposition, "filename=\"recording.$format\"")
			})
			append("model", s.transcribe)
		})
		val heard = call(http, s, "/audio/transcriptions", form)
		transcript = clean((heard as? JsonObject)?.get("text"), 20000)
		if (transcript.isEmpty()) return voiceResult(transcript, emptyList())
	}
	val body = buildJsonObject {
		put("model", s.model)
		put("temperature", 0)
		putJsonArray("messages") {
			addJsonObject {
				put("role", "system")
				put("content", voicePrompt(c))
			}
			addJsonObject {
				put("role", "user")
				if (transcript.isNotEmpty()) put("content", "Spoken note:\n$transcript")
				else putJsonArray("content") {
					addJsonObject {
						put("type", "text")
						put("text", "The spoken note is attached.")
					}
					addJsonObject {
						put("type", "input_audio")
						putJsonObject("input_audio") {
							put("data", encoded)
							put("format", format)
						}
					}
				}
			}
		}
	}
	val reply = call(http, s, "/chat/completions", TextContent(body.toString(), ContentType.Application.Json))
	val choices = (reply as? JsonObject)?.get("choices") as? JsonArray
	val message = (choices?.firstOrNull() as? JsonObject)?.get("message") as? JsonObject
	val content = message?.get("content")
	val text = if (content is JsonArray) content.joinToString("") { (it as? JsonObject)?.get("text").string().orEmpty() }
		else content.string().orEmpty()
	val parsed = readReply(text) ?: fail("The speech service sent no tasks")
	return voiceResult(transcript.ifEmpty { clean(parsed["transcript"], 20000) }, taskLines(parsed.getValue("tasks").jsonArray, c))
}

private fun voiceResult(transcript: String, tasks: List<String>) = buildJsonObject {
	put("transcript", transcript)
	put("tasks", JsonArray(tasks.map(::JsonPrimitive)))
}
