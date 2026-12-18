package app.pairlist.shared

import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.HttpTimeoutConfig
import io.ktor.client.plugins.timeout
import io.ktor.client.request.header
import io.ktor.client.request.preparePost
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.utils.io.readRemaining
import kotlinx.coroutines.CancellationException
import kotlinx.io.readByteArray
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** Only the hex token of the `pair` cookie is ever read, sent or stored. */
data class CookieJar(val read: suspend () -> String?, val write: suspend (String?) -> Unit)

class ApiError(val status: Int, override val message: String) : Exception(message)

/** Network failures, server errors and rate limits: keep queued edits and retry later. */
fun isTemporary(e: Throwable): Boolean {
	if (e is CancellationException) return false
	if (e !is ApiError) return true
	return e.status >= 500 || e.status in setOf(408, 425, 429)
}

private val token = Regex("[a-f0-9]+")
private val attachmentActions = setOf("upload", "todoistPreview", "todoistImport", "voice")
/** Long-running calls: no request timeout, and callers never hold a lock across them. */
val transferActions = setOf("upload", "download", "todoistPreview", "todoistImport", "todoistUndo")
private const val maxBody = 8L * 1024 * 1024

class Api(private val origin: String, private val cookies: CookieJar, private val client: HttpClient) {
	suspend fun call(action: String, body: JsonObject = JsonObject(emptyMap())): JsonElement {
		val cookie = cookies.read()?.takeIf { token.matches(it) }
		// execute(block) leaves the body streaming so readCapped can stop at the size limit.
		return try {
			client.preparePost("$origin/api") {
				header("X-Pairlist", "1")
				if (action in attachmentActions) header("X-Attachment", "1")
				if (cookie != null) header(HttpHeaders.Cookie, "pair=$cookie")
				contentType(ContentType.Application.Json)
				setBody(JsonObject(body + ("action" to JsonPrimitive(action))).toString())
				timeout {
					when (action) {
						// Like the web fetch: transfers and large Todoist exports may take longer than 20 s.
						in transferActions -> {
							requestTimeoutMillis = HttpTimeoutConfig.INFINITE_TIMEOUT_MS
							// No request timeout, but a stalled connection still ends after a minute of silence.
							socketTimeoutMillis = 60_000
						}
						// The server holds wait for up to 25 s; OkHttp's own 10 s read timeout would cut it short.
						"wait" -> {
							requestTimeoutMillis = 40_000
							socketTimeoutMillis = 40_000
						}
						// The server gives the speech service up to 55 seconds.
						"voice" -> {
							requestTimeoutMillis = 70_000
							socketTimeoutMillis = 70_000
						}
						else -> {
							requestTimeoutMillis = 20_000
							socketTimeoutMillis = 20_000
						}
					}
				}
			}.execute(::readResponse)
		} catch (e: CancellationException) {
			throw e
		} catch (e: ApiError) {
			throw e
		} catch (e: Exception) {
			// Transport and timeout failures all read as an unreachable server, like the web.
			if (e.message == "Server unreachable") throw e
			throw Exception("Server unreachable", e)
		}
	}

	private suspend fun readResponse(response: HttpResponse): JsonElement {
		storeCookie(response)
		val status = response.status.value
		// 3xx is never followed; a proxy or captive portal counts as offline, like non-JSON bodies on the web.
		if (status in 300..399) throw Exception("Server unreachable")
		val text = readCapped(response)
		val parsed = try {
			json.parseToJsonElement(text).also { if (it !is JsonObject && it !is JsonArray) error("not JSON") }
		} catch (e: Exception) {
			throw Exception("Server unreachable")
		}
		if (status >= 400) {
			val message = ((parsed as? JsonObject)?.get("error") as? JsonPrimitive)?.contentOrNull ?: "Request failed"
			throw ApiError(status, message)
		}
		return parsed
	}

	private suspend fun storeCookie(response: HttpResponse) {
		for (line in response.headers.getAll(HttpHeaders.SetCookie).orEmpty()) {
			val parts = line.split(";").map { it.trim() }
			val (name, value) = parts[0].split("=", limit = 2).let { it[0] to it.getOrElse(1) { "" } }
			if (name != "pair") continue
			val expired = parts.drop(1).any { it.equals("Max-Age=0", ignoreCase = true) }
			if (expired || value.isEmpty()) cookies.write(null)
			else if (token.matches(value)) cookies.write(value)
		}
	}

	private suspend fun readCapped(response: HttpResponse): String {
		val bytes = response.bodyAsChannel().readRemaining(maxBody + 1).readByteArray()
		if (bytes.size > maxBody) throw Exception("Server unreachable")
		return bytes.decodeToString()
	}
}

fun api(origin: String, cookies: CookieJar, engine: HttpClientEngine): Api {
	val client = HttpClient(engine) {
		followRedirects = false
		expectSuccess = false
		install(HttpTimeout) {
			connectTimeoutMillis = 12_000
			requestTimeoutMillis = 20_000
			socketTimeoutMillis = 20_000
		}
	}
	return Api(origin, cookies, client)
}
