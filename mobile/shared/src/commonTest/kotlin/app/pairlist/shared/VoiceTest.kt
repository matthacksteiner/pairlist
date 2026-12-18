package app.pairlist.shared

import kotlinx.datetime.LocalDateTime
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals

class VoiceTest {
	@Test
	fun bodyHasTheFieldsTheServerExpects() {
		val body = voiceBody(byteArrayOf(1, 2, 3), LocalDateTime(2026, 1, 5, 9, 7), "de", 4)
		assertEquals(setOf("audio", "format", "now", "lang", "p"), body.keys)
		assertEquals("AQID", body.getValue("audio").jsonPrimitive.content)
		assertEquals("m4a", body.getValue("format").jsonPrimitive.content)
		assertEquals("2026-01-05T09:07", body.getValue("now").jsonPrimitive.content)
		assertEquals("de", body.getValue("lang").jsonPrimitive.content)
		assertEquals(4L, body.getValue("p").jsonPrimitive.content.toLong())
	}

	@Test
	fun replyGivesTranscriptAndLines() {
		val reply = Json.parseToJsonElement("""{"transcript":"call the dentist","tasks":["Call dentist tomorrow 9am","Milk #Home",5,null]}""")
		assertEquals("call the dentist" to listOf("Call dentist tomorrow 9am", "Milk #Home"), voiceReply(reply))
	}

	@Test
	fun replyWithoutTasksIsEmpty() {
		assertEquals("" to emptyList(), voiceReply(JsonObject(emptyMap())))
		assertEquals("hi" to emptyList(), voiceReply(Json.parseToJsonElement("""{"transcript":"hi"}""")))
	}
}
