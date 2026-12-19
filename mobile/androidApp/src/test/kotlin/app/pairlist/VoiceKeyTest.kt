package app.pairlist

import app.pairlist.shared.ApiError
import app.pairlist.shared.local.LocalEnv
import app.pairlist.shared.local.VoiceAccess
import app.pairlist.shared.local.localCall
import app.pairlist.shared.local.migrateLocal
import app.pairlist.shared.voiceBody
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDateTime
import kotlinx.serialization.json.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VoiceKeyTest {
	@get:Rule val folder = TemporaryFolder()

	private val key = "test-speech-key"
	private val empty = buildJsonObject {}
	private val recording = voiceBody("fake recording".encodeToByteArray(), LocalDateTime(2026, 12, 18, 14, 5), "de", 0)

	// The settings dialog always sends key and clearKey, including when keeping a key.
	private fun settings(
		key: String = this.key,
		url: String = "https://speech.example/v1/",
		transcribe: String = "whisper",
		clear: Boolean = false,
	) = buildJsonObject {
		put("save", true)
		put("url", url)
		put("key", key)
		put("transcribe", transcribe)
		put("model", "tasks")
		put("clearKey", clear)
	}

	private class KeySlot(var value: String? = null)

	private fun withVoice(
		engine: MockEngine = MockEngine { error("Unexpected speech request") },
		test: suspend (LocalEnv, KeySlot) -> Unit,
	) = runBlocking {
		jdbcDb(folder.newFile()).use { db ->
			migrateLocal(db)
			HttpClient(engine) { followRedirects = false }.use { http ->
				val key = KeySlot()
				test(LocalEnv(db, { 0 }, VoiceAccess({ key.value }, { key.value = it }, http)), key)
			}
		}
	}

	@Test fun `the key never reaches the settings table`() = withVoice { env, slot ->
		assertEquals(JsonPrimitive(false), localCall(env, "state", empty).jsonObject["voice"])
		localCall(env, "voiceSettings", settings())
		assertEquals(key, slot.value)
		assertEquals(setOf("voiceUrl", "voiceTranscribe", "voiceModel"),
			env.db.all("SELECT key FROM settings").map { it["key"] }.toSet())
		assertFalse(env.db.all("SELECT key,value FROM settings").any { row -> row.values.any { key in it.toString() } })
		assertEquals(JsonPrimitive(true), localCall(env, "state", empty).jsonObject["voice"])
	}

	@Test fun `settings replies hide the key`() = withVoice { env, slot ->
		val fresh = localCall(env, "voiceSettings", empty).jsonObject
		assertEquals(JsonPrimitive("https://openrouter.ai/api/v1"), fresh["url"])
		assertEquals(JsonPrimitive(false), fresh["keySet"])
		assertEquals(3, fresh.getValue("presets").jsonArray.size)
		val saved = localCall(env, "voiceSettings", settings()).jsonObject
		assertEquals(setOf("url", "transcribe", "model", "keySet", "presets"), saved.keys)
		assertEquals(JsonPrimitive(true), saved["keySet"])
		assertFalse(key in saved.toString())
		assertEquals(saved, localCall(env, "voiceSettings", empty))
		localCall(env, "voiceSettings", settings(key = "", url = "https://SPEECH.example:443/other"))
		assertEquals(key, slot.value)
		localCall(env, "voiceSettings", settings(key = "", url = "https://other.example/"))
		assertNull(slot.value)
		assertEquals(JsonPrimitive(false), localCall(env, "state", empty).jsonObject["voice"])
		assertEquals(409, assertFailsWith<ApiError> { localCall(env, "voice", recording) }.status)
		localCall(env, "voiceSettings", settings())
		localCall(env, "voiceSettings", settings(key = "", clear = true))
		assertNull(slot.value)
	}

	@Test fun `the Android recording is transcribed and then split into tasks`() {
		val calls = mutableListOf<Pair<HttpRequestData, String>>()
		val engine = MockEngine { request ->
			calls += request to request.body.toByteArray().decodeToString()
			val response = if (calls.size == 1) """{"text":"Milch kaufen und morgen Mama anrufen"}""" else """
				{"choices":[{"message":{"content":"{\"tasks\":[{\"title\":\"Milch kaufen\",\"project\":\"Eingang\"},{\"title\":\"Mama anrufen\",\"when\":\"morgen\",\"section\":\"Familie\",\"person\":\"someone\",\"labels\":[\"privat\"]}]}"}}]}
			""".trimIndent()
			respond(response)
		}
		withVoice(engine) { env, _ ->
			val p = env.db.run("INSERT INTO projects(name,owner) VALUES(?,1)", "Zuhause").lastInsertRowid
			env.db.run("INSERT INTO sections(p,name) VALUES(?,?)", p, "Familie")
			env.db.run("INSERT INTO tasks(title,labels,u,p) VALUES(?,?,1,0)", "Other task", "@privat")
			localCall(env, "voiceSettings", settings())
			val body = JsonObject(recording + ("p" to JsonPrimitive(p)))
			assertEquals(Json.parseToJsonElement("""
				{"transcript":"Milch kaufen und morgen Mama anrufen","tasks":["Milch kaufen #Eingang","Mama anrufen morgen /Familie @privat"]}
			"""), localCall(env, "voice", body))
			assertEquals(listOf("/v1/audio/transcriptions", "/v1/chat/completions"), calls.map { it.first.url.encodedPath })
			for ((request, content) in calls) {
				assertEquals(HttpMethod.Post, request.method)
				assertEquals("speech.example", request.url.host)
				assertEquals("Bearer $key", request.headers[HttpHeaders.Authorization])
				assertFalse(key in content)
			}
			assertTrue("filename=\"recording.m4a\"" in calls[0].second)
			assertTrue("audio/mp4" in calls[0].second)
			assertTrue("fake recording" in calls[0].second)
			assertTrue("whisper" in calls[0].second)
			assertTrue("Spoken note:\\nMilch kaufen und morgen Mama anrufen" in calls[1].second)
			assertTrue("Zuhause" in calls[1].second)
		}
	}

	@Test fun `direct audio uses one request and service errors hide the key`() {
		var calls = 0
		val engine = MockEngine { request ->
			assertEquals("/v1/chat/completions", request.url.encodedPath)
			val sent = Json.parseToJsonElement(request.body.toByteArray().decodeToString()).jsonObject
			val parts = sent.getValue("messages").jsonArray[1].jsonObject.getValue("content").jsonArray
			assertEquals(buildJsonObject {
				put("data", recording.getValue("audio"))
				put("format", "m4a")
			}, parts[1].jsonObject["input_audio"])
			when (++calls) {
				1 -> respond("""{"choices":[{"message":{"content":[{"text":"{\"transcript\":\"Brot\","},{"text":"\"tasks\":[{\"title\":\"Brot\"}]}"}]}}]}""")
				2 -> respond("""{"error":"Bad key $key"}""", HttpStatusCode.Unauthorized)
				else -> respond("", HttpStatusCode.TemporaryRedirect, headersOf(HttpHeaders.Location, "https://other.example/"))
			}
		}
		withVoice(engine) { env, _ ->
			localCall(env, "voiceSettings", settings(transcribe = ""))
			assertEquals(Json.parseToJsonElement("""{"transcript":"Brot","tasks":["Brot"]}"""), localCall(env, "voice", recording))
			assertEquals("The speech service answered 401", assertFailsWith<ApiError> { localCall(env, "voice", recording) }.message)
			assertEquals("The speech service answered 307", assertFailsWith<ApiError> { localCall(env, "voice", recording) }.message)
			assertEquals(3, calls)
		}
	}
}
