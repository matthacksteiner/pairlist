package app.pairlist.shared

import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable

// What a shared link leads to. [by] is the author or the site, [date] is YYYY-MM-DD or empty. Stored as JSON in Task.card.
@Serializable
data class Card(val url: String, val by: String, val text: String, val date: String)

fun Card.encoded(): String = json.encodeToString(this)

// Null without a card, also for one this version cannot read.
fun cardOf(task: Task): Card? = if (task.card.isEmpty()) null else try {
	json.decodeFromString<Card>(task.card)
} catch (_: SerializationException) {
	null
}

/** The site of a web address, "example.com". */
fun hostOf(url: String): String = url.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#')
	.substringAfterLast('@').lowercase().removePrefix("www.")
