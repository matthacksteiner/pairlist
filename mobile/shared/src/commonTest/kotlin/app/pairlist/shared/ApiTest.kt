package app.pairlist.shared

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.client.plugins.HttpTimeoutCapability
import io.ktor.client.plugins.HttpTimeoutConfig
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class Jar(var token: String? = null) {
	val cookies = CookieJar(read = { token }, write = { token = it })
}

private fun engine(
	status: HttpStatusCode = HttpStatusCode.OK,
	body: String = "{}",
	extra: List<Pair<String, String>> = emptyList(),
	seen: MutableList<HttpRequestData> = mutableListOf(),
) = MockEngine { request ->
	seen += request
	val h = mutableMapOf<String, List<String>>(HttpHeaders.ContentType to listOf("application/json"))
	extra.forEach { (k, v) -> h[k] = (h[k] ?: emptyList()) + v }
	respond(body, status, headersOf(*h.toList().toTypedArray()))
}

class ApiTest {
	@Test
	fun requestTimeoutsReachEngine() = runTest {
		val infinite = HttpTimeoutConfig.INFINITE_TIMEOUT_MS
		val timeouts = mapOf(
			"state" to 20_000L, "wait" to 40_000L, "upload" to infinite, "download" to infinite,
			"todoistPreview" to infinite, "todoistImport" to infinite, "todoistUndo" to infinite,
			"voice" to 70_000L,
		)
		for ((action, millis) in timeouts) {
			val seen = mutableListOf<HttpRequestData>()
			api("https://a.b", Jar().cookies, engine(seen = seen)).call(action)
			val config = requireNotNull(seen.single().getCapabilityOrNull(HttpTimeoutCapability))
			assertEquals(millis, config.requestTimeoutMillis, action)
			assertEquals(12_000L, config.connectTimeoutMillis, action)
			val socket = if (millis == infinite) 60_000L else millis
			assertEquals(socket, config.socketTimeoutMillis, action)
		}
	}

	@Test
	fun voiceIsSentAsAnAttachment() = runTest {
		for ((action, header) in mapOf("voice" to "1", "state" to null)) {
			val seen = mutableListOf<HttpRequestData>()
			api("https://a.b", Jar().cookies, engine(seen = seen)).call(action)
			assertEquals(header, seen.single().headers["X-Attachment"], action)
		}
	}

	@Test
	fun voiceErrorsCarryTheServerMessage() = runTest {
		for (status in listOf(409, 424, 429)) {
			val failure = assertFailsWith<ApiError> {
				api("https://a.b", Jar().cookies, engine(HttpStatusCode.fromValue(status), """{"error":"Voice input is not set up"}""")).call("voice")
			}
			assertEquals(status to "Voice input is not set up", failure.status to failure.message)
		}
	}

	@Test
	fun transportFailuresReadAsServerUnreachable() = runTest {
		val down = MockEngine { throw io.ktor.utils.io.errors.IOException("reset") }
		val failure = assertFailsWith<Exception> { api("https://a.b", Jar().cookies, down).call("state") }
		assertEquals("Server unreachable", failure.message)
		assertTrue(isTemporary(failure))
	}

	@Test
	fun rejectsOnlyAboveEightMiB() = runTest {
		val body = "{}" + " ".repeat(8 * 1024 * 1024 - 2)
		assertEquals(JsonObject(emptyMap()), api("https://a.b", Jar().cookies, engine(body = body)).call("download"))
		val failure = assertFailsWith<Exception> {
			api("https://a.b", Jar().cookies, engine(body = body + " ")).call("download")
		}
		assertEquals("Server unreachable", failure.message)
		assertTrue(isTemporary(failure))
	}

	@Test
	fun nonPrimitiveErrorsKeepStatus() = runTest {
		for (value in listOf("{}", "[]", "null")) {
			val failure = assertFailsWith<ApiError> {
				api("https://a.b", Jar().cookies, engine(HttpStatusCode.Conflict, """{"error":$value}""")).call("save")
			}
			assertEquals(409, failure.status)
			assertEquals("Request failed", failure.message)
			assertFalse(isTemporary(failure))
		}
	}

	@Test
	fun onlyPairExpirationClearsCookie() = runTest {
		val jar = Jar("abc")
		for (name in listOf("other", "pair")) {
			val header = "Set-Cookie" to "$name=dead; Secure; HttpOnly; max-age=0; Path=/"
			api("https://a.b", jar.cookies, engine(extra = listOf(header))).call("logout")
			assertEquals(if (name == "pair") null else "abc", jar.token)
		}
	}

	@Test
	fun sendsHeadersAndCookie() = runTest {
		val seen = mutableListOf<HttpRequestData>()
		val jar = Jar("abc123")
		val result = api("https://a.b", jar.cookies, engine(body = """{"ok":1}""", seen = seen))
			.call("tasks", JsonObject(mapOf("id" to JsonPrimitive(5))))
		assertEquals(1, result.jsonObject["ok"]!!.jsonPrimitive.content.toInt())
		val r = seen.single()
		assertEquals("https://a.b/api", r.url.toString())
		assertEquals("POST", r.method.value)
		assertEquals("1", r.headers["X-Pairlist"])
		assertEquals("pair=abc123", r.headers[HttpHeaders.Cookie])
		assertNull(r.headers["X-Attachment"])
		val sent = Json.parseToJsonElement(r.body.toByteArray().decodeToString()).jsonObject
		assertEquals("tasks", sent["action"]!!.jsonPrimitive.content)
		assertEquals("5", sent["id"]!!.jsonPrimitive.content)
	}

	@Test
	fun sendsNoCookieWithoutValidToken() = runTest {
		for (t in listOf(null, "", "xyz; evil=1")) {
			val seen = mutableListOf<HttpRequestData>()
			api("https://a.b", Jar(t).cookies, engine(seen = seen)).call("me")
			assertNull(seen.single().headers[HttpHeaders.Cookie])
		}
	}

	@Test
	fun storesSetCookie() = runTest {
		val jar = Jar()
		val e = engine(extra = listOf(
			"Set-Cookie" to "other=1; Path=/",
			"Set-Cookie" to "pair=0a1b2c; HttpOnly; SameSite=Strict; Path=/; Max-Age=7776000; Secure",
		))
		api("https://a.b", jar.cookies, e).call("login")
		assertEquals("0a1b2c", jar.token)
	}

	@Test
	fun ignoresMalformedSetCookie() = runTest {
		val jar = Jar("aa")
		api("https://a.b", jar.cookies, engine(extra = listOf("Set-Cookie" to "pair=NOT-HEX; Path=/"))).call("login")
		assertEquals("aa", jar.token)
	}

	@Test
	fun clearsCookieOnLogout() = runTest {
		val jar = Jar("abc")
		api("https://a.b", jar.cookies, engine(extra = listOf("Set-Cookie" to "pair=; Max-Age=0; Path=/; HttpOnly; SameSite=Strict"))).call("logout")
		assertNull(jar.token)
	}

	@Test
	fun attachmentHeaderOnlyForUploads() = runTest {
		for (a in listOf("upload", "todoistPreview", "todoistImport", "tasks", "download")) {
			val seen = mutableListOf<HttpRequestData>()
			api("https://a.b", Jar().cookies, engine(seen = seen)).call(a)
			val expected = if (a in listOf("upload", "todoistPreview", "todoistImport")) "1" else null
			assertEquals(expected, seen.single().headers["X-Attachment"], a)
		}
	}

	@Test
	fun mapsErrorBody() = runTest {
		val e = assertFailsWith<ApiError> {
			api("https://a.b", Jar().cookies, engine(HttpStatusCode.BadRequest, """{"error":"Username taken"}""")).call("register")
		}
		assertEquals(400, e.status)
		assertEquals("Username taken", e.message)
		val u = assertFailsWith<ApiError> {
			api("https://a.b", Jar().cookies, engine(HttpStatusCode.Unauthorized, """{"error":"Sign in again"}""")).call("tasks")
		}
		assertEquals(401, u.status)
	}

	@Test
	fun redirectsAreNotFollowed() = runTest {
		val seen = mutableListOf<HttpRequestData>()
		val e = assertFailsWith<Exception> {
			api("https://a.b", Jar().cookies, engine(HttpStatusCode.Found, "", listOf("Location" to "https://evil.example/"), seen)).call("tasks")
		}
		assertEquals(1, seen.size)
		assertTrue(isTemporary(e))
	}

	@Test
	fun nonJsonBodyIsTemporary() = runTest {
		val e = assertFailsWith<Exception> {
			api("https://a.b", Jar().cookies, engine(body = "<html>proxy</html>")).call("tasks")
		}
		assertTrue(isTemporary(e))
	}

	@Test
	fun temporaryClassification() {
		for (s in listOf(500, 502, 503, 408, 425, 429)) assertTrue(isTemporary(ApiError(s, "x")), "$s")
		for (s in listOf(400, 401, 403, 404, 409)) assertFalse(isTemporary(ApiError(s, "x")), "$s")
		assertTrue(isTemporary(RuntimeException("Server unreachable")))
		assertFalse(isTemporary(kotlinx.coroutines.CancellationException("cancelled")))
	}
}
