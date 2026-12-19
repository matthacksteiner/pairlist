package app.pairlist.shared.local

import app.pairlist.shared.ApiError
import app.pairlist.shared.json
import app.pairlist.shared.readResource
import java.io.File
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import kotlin.io.encoding.Base64
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.fail
import kotlin.time.Instant

@RunWith(Parameterized::class)
class CasesTest(private val name: String, private val file: String, private val entry: JsonObject) {

	companion object {
		@JvmStatic
		@Parameterized.Parameters(name = "{0}")
		fun cases(): List<Array<Any>> {
			val directory = checkNotNull(CasesTest::class.java.getResource("/cases"))
			val files = checkNotNull(File(directory.toURI()).list()).sorted().filter { it.endsWith(".json") }
			return files.flatMap { file ->
				val entries = json.parseToJsonElement(readResource("cases/$file")).jsonArray
				val functions = file.startsWith("fn-")
				check(functions || entries.size <= 25) { "Split $file into files with at most 25 cases" }
				entries.map { it.jsonObject }.filter { entry ->
					functions || entry["targets"]?.jsonArray?.contains(JsonPrimitive("app")) != false
				}.map { entry -> arrayOf(entry.getValue("name").jsonPrimitive.content, file, entry) }
			}
		}
	}

	@Test fun runCase() = runTest {
		if (file.startsWith("fn-")) {
			runFunctionCase()
			return@runTest
		}
		val env = LocalEnv(jdbcDb(), System::currentTimeMillis)
		val zone = TimeZone.of(entry["zone"]?.jsonPrimitive?.content ?: "Europe/Vienna")
		val today = Instant.fromEpochMilliseconds(env.now()).toLocalDateTime(zone).date
		val context = CaseContext(today)
		entry["project"]?.jsonPrimitive?.content?.let { name ->
			val id = env.db.run("INSERT INTO projects(name,owner) VALUES(?,?)", name, localUser).lastInsertRowid
			context.replies["project"] = JsonObject(mapOf("id" to JsonPrimitive(id)))
		}
		for ((index, value) in entry.getValue("steps").jsonArray.withIndex()) {
			val step = value.jsonObject
			val action = step.getValue("action").jsonPrimitive.content
			val path = "$name, step ${index + 1} ($action)"
			val data = step["data"]?.let { context.resolve(it, path).jsonObject }.orEmpty()
			val body = JsonObject(data + ("action" to JsonPrimitive(action)))
			val (status, actual) = try {
				200 to localCall(env, action, body)
			} catch (error: ApiError) {
				error.status to JsonObject(mapOf("error" to JsonPrimitive(error.message)))
			}
			assertEquals(step["status"]?.jsonPrimitive?.int ?: 200, status, "$path: $actual")
			step["reply"]?.let { assertMatches(actual, context.resolve(it, path, expected = true), "$path reply") }
			step["as"]?.let { context.replies[it.jsonPrimitive.content] = actual }
		}
		entry["state"]?.let {
			val path = "$name, state"
			val actual = localCall(env, "state", JsonObject(mapOf("action" to JsonPrimitive("state"))))
			assertMatches(actual, context.resolve(it, path, expected = true), path)
		}
	}

	private fun runFunctionCase() {
		val error = entry["error"]?.jsonObject
		if (error == null) {
			val result = callFunction()
			assertMatches(result, entry.getValue("result"), "$name, function result")
		} else {
			val failure = assertFailsWith<ApiError> { callFunction() }
			assertEquals(error.getValue("status").jsonPrimitive.int, failure.status)
			assertEquals(error.getValue("message").jsonPrimitive.content, failure.message)
		}
	}

	private fun callFunction(): JsonElement {
		val function = entry.getValue("function").jsonPrimitive.content
		val args = entry.getValue("args").jsonArray
		return when (function) {
			"parseExport" -> parseExport(args[0].jsonArray)
			"voicePrompt" -> JsonPrimitive(voicePrompt(json.decodeFromJsonElement(args[0])))
			"readReply" -> readReply(args[0].jsonPrimitive.content) ?: JsonNull
			"taskLines" -> JsonArray(taskLines(args[0].jsonArray, json.decodeFromJsonElement(args[1])).map(::JsonPrimitive))
			"nextOccurrence" -> {
				val task = args[0].jsonObject.mapValues { (_, value) ->
					val field = value.jsonPrimitive
					if (field.isString) field.content else field.long
				}
				nextOccurrence(task, args[1].jsonPrimitive.long)?.toJsonObject() ?: JsonNull
			}
			"shifted" -> {
				val task = args[0].jsonObject
				shifted(
					task.getValue("due").jsonPrimitive.content,
					task.getValue("alarm").jsonPrimitive.long,
					task.getValue("zone").jsonPrimitive.content,
					args[1].jsonPrimitive.content,
					args[2].jsonPrimitive.content,
				).toJsonObject()
			}
			else -> fail("$name: Unknown function $function in $file")
		}
	}
}

private val anyValue = JsonPrimitive("\$any")
private val base64Token = Regex("""\${'$'}base64:(\d+)""")
private val dateToken = Regex("""\${'$'}today([+-]\d+)?""")
private val replyToken = Regex("""\${'$'}[^.]+(?:\.[^.]+)+""")

private class CaseContext(private val today: LocalDate) {
	val replies = mutableMapOf<String, JsonElement>()

	fun resolve(value: JsonElement, path: String, expected: Boolean = false): JsonElement = when (value) {
		is JsonArray -> JsonArray(value.map { resolve(it, path, expected) })
		is JsonObject -> JsonObject(value.mapValues { resolve(it.value, path, expected) })
		is JsonPrimitive -> if (value.isString) resolveToken(value, path, expected) else value
	}

	private fun resolveToken(value: JsonPrimitive, path: String, expected: Boolean): JsonElement {
		val token = value.content
		if (token == "\$me") return JsonPrimitive(1)
		if (token == "\$any") {
			if (!expected) fail("$path: \$any is only valid in an expected value")
			return anyValue
		}
		base64Token.matchEntire(token)?.let {
			val bytes = ByteArray(it.groupValues[1].toInt()) { index -> (index % 251).toByte() }
			return JsonPrimitive(Base64.encode(bytes))
		}
		dateToken.matchEntire(token)?.let {
			val days = it.groupValues[1].toIntOrNull() ?: 0
			return JsonPrimitive(today.plus(days, DateTimeUnit.DAY).toString())
		}
		if (!replyToken.matches(token)) return value
		val fields = token.drop(1).split('.')
		var field = replies[fields.first()]
		for (key in fields.drop(1)) {
			field = when (val current = field) {
				is JsonObject -> current[key]
				is JsonArray -> key.toIntOrNull()?.takeIf { it.toString() == key }?.let(current::getOrNull)
				else -> null
			} ?: fail("$path: Missing reply field $token")
		}
		return checkNotNull(field)
	}
}

private fun assertMatches(actual: JsonElement, expected: JsonElement, path: String) {
	mismatch(actual, expected, path)?.let { fail(it) }
}

private fun mismatch(actual: JsonElement?, expected: JsonElement, path: String): String? {
	if (expected === anyValue && actual != null) return null
	if (expected is JsonObject) {
		if (expected.size == 1 && "\$includes" in expected) {
			if (actual !is JsonArray) return "$path: expected an array, got ${actual ?: "<missing>"}"
			for (item in expected.getValue("\$includes").jsonArray) {
				if (actual.none { mismatch(it, item, path) == null }) return "$path: missing $item in $actual"
			}
			return null
		}
		if (actual is JsonObject) {
			return expected.firstNotNullOfOrNull { (key, value) -> mismatch(actual[key], value, "$path.$key") }
		}
	}
	if (expected is JsonArray && actual is JsonArray) {
		if (actual.size != expected.size) return "$path.length: expected ${expected.size}, got ${actual.size}"
		return expected.indices.firstNotNullOfOrNull { mismatch(actual[it], expected[it], "$path[$it]") }
	}
	if (actual is JsonPrimitive && expected is JsonPrimitive && !actual.isString && !expected.isString) {
		val number = expected.content.toDoubleOrNull()
		if (number != null && number.compareTo(actual.content.toDoubleOrNull() ?: Double.NaN) == 0) return null
	}
	return if (actual == expected) null else "$path: expected $expected, got ${actual ?: "<missing>"}"
}
