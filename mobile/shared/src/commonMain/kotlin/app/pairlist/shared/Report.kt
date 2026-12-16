package app.pairlist.shared

import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.minus
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** What the report shows, see public/extras.js. p: null = all, 0 = inbox. who: null = everyone. kind: "" = all. days: 0 = any date. */
data class Report(val p: Long? = null, val who: Long? = null, val kind: String = "done", val days: Int = 0)

/** Events the server sends at once. */
const val reportPage = 50

// The events behind each choice.
val reportKinds = mapOf(
	"done" to listOf("complete", "repeat"),
	"create" to listOf("create"),
	"edit" to listOf("edit"),
	"reopen" to listOf("reopen"),
	"delete" to listOf("delete"),
	"talk" to listOf("comment", "upload", "removeFile", "removeComment"),
)

private fun Report.since(today: LocalDate, zone: TimeZone): Long? =
	if (days == 0) null else today.minus(DatePeriod(days = days - 1)).atStartOfDayIn(zone).toEpochMilliseconds()

fun Report.query(today: LocalDate, zone: TimeZone, before: Long? = null): JsonObject = buildJsonObject {
	p?.let { put("p", it) }
	who?.let { put("who", it) }
	reportKinds[kind]?.let { put("actions", JsonArray(it.map(::JsonPrimitive))) }
	since(today, zone)?.let { put("since", it) }
	before?.let { put("before", it) }
}

/** The same filters for the events already on the device. */
fun Report.matches(h: History, today: LocalDate, zone: TimeZone): Boolean =
	(p == null || h.p == p) &&
		(who == null || h.u == who) &&
		(reportKinds[kind]?.contains(h.action) ?: true) &&
		(since(today, zone)?.let { h.created >= it } ?: true)

/** Whether a full page reaches the events already loaded. Otherwise there are more in between. */
fun overlaps(page: List<History>, known: List<History>): Boolean = known.any { it.id >= page.last().id }

/** The newest page replaces what it covers. Older events already loaded stay below it, unless some in between are missing. */
fun newest(page: List<History>, known: List<History>): List<History> =
	if (page.size < reportPage || !overlaps(page, known)) page else page + known.filter { it.id < page.last().id }

/** The projects and people to choose from may be gone by now. */
fun Report.valid(state: State): Report {
	val people = state.projects.filter { it.partner != null }.flatMap { listOf(it.owner, it.partner) }
	return copy(p = p.takeIf { it == 0L || state.projects.any { x -> x.id == it } }, who = who.takeIf { it in people })
}
