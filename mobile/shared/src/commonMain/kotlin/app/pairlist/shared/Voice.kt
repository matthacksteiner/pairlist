package app.pairlist.shared

import kotlin.io.encoding.Base64
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.number
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/** The body of action "voice". [now] is the device's local time, [project] the open project or 0. */
fun voiceBody(audio: ByteArray, now: LocalDateTime, lang: String, project: Long): JsonObject = buildJsonObject {
	put("audio", Base64.encode(audio))
	put("format", "m4a")
	fun pad(n: Int) = n.toString().padStart(2, '0')
	put("now", "${now.year.toString().padStart(4, '0')}-${pad(now.month.number)}-${pad(now.day)}T${pad(now.hour)}:${pad(now.minute)}")
	put("lang", lang)
	put("p", project)
}

/** What was heard and the quick-input lines made of it. Anything that is not text is left out. */
fun voiceReply(reply: JsonElement): Pair<String, List<String>> {
	val body = reply as? JsonObject ?: return "" to emptyList()
	val lines = (body["tasks"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }
	return ((body["transcript"] as? JsonPrimitive)?.contentOrNull ?: "") to lines
}
