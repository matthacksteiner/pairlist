package app.pairlist.shared.local

import app.pairlist.shared.ApiError
import app.pairlist.shared.Card
import app.pairlist.shared.encoded
import app.pairlist.shared.json
import app.pairlist.shared.trimJs
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

// Port of server/app.js. The JS is the source of truth.
private val operationId = Regex("[a-zA-Z0-9_-]{8,100}")
private const val staleTask = "Task changed. Reopen it to see the latest version."
private const val hasSubtasks = "Move or delete subtasks first"

// The JSON tree parser also accepts bare literals that JSON.parse rejects.
// Validate the token spelling before parsing, including values overwritten by duplicate keys.
private val placeToken = Regex(
	"""[ \t\r\n]+|[{}\[\]:,]|"([^"\\\u0000-\u001f]|\\(["\\/bfnrt]|u[0-9a-fA-F]{4}))*"|(?:null|true|false|-?(?:0|[1-9][0-9]*)(?:\.[0-9]+)?(?:[eE][+-]?[0-9]+)?)(?=[ \t\r\n,}\]]|$)""",
)

private val webAddress = Regex("""https?://[^\s/]\S*""", RegexOption.IGNORE_CASE)

private fun checkCard(value: JsonElement?): String {
	if (!value.truthy()) return ""
	val card = try {
		json.decodeFromString<Card>(str(value, 5000))
	} catch (_: SerializationException) {
		throw ApiError(400, "Invalid request")
	}
	checkRequest(webAddress.matches(card.url) && card.url.length <= 2000 && card.by.length <= 120 && card.text.length <= 1000)
	date(card.date)
	return card.encoded()
}

private fun checkPlace(value: JsonElement?): String {
	if (!value.truthy()) return ""
	val place = try {
		val text = str(value, 500)
		var offset = 0
		while (offset < text.length) {
			val token = placeToken.matchAt(text, offset) ?: throw ApiError(400, "Invalid place")
			offset += token.value.length
		}
		json.parseToJsonElement(text) as? JsonObject
	} catch (_: SerializationException) {
		throw ApiError(400, "Invalid place")
	} catch (_: ApiError) {
		throw ApiError(400, "Invalid place")
	}
	val lat = place?.get("lat").number()
	val lon = place?.get("lon").number()
	val radius = place?.get("radius").integer()
	val leave = (place?.get("leave") as? JsonPrimitive)?.takeUnless { it.isString }?.booleanOrNull
	if (lat == null || lat !in -90.0..90.0 || lon == null || lon !in -180.0..180.0 || radius == null || radius !in 100L..10000L || leave == null) {
		throw ApiError(400, "Invalid place")
	}
	return buildJsonObject {
		put("name", str(place["name"], 120))
		put("lat", coordinate(lat))
		put("lon", coordinate(lon))
		put("radius", radius)
		put("leave", leave)
	}.toString()
}

// A place is stored as a JSON string. Match the JS spelling of its coordinates,
// including whole numbers and small fractions that are still written as decimals.
private fun coordinate(value: Double): JsonPrimitive {
	if (value == value.toLong().toDouble()) return JsonPrimitive(value.toLong())
	val (mantissa, exponent) = value.toString().lowercase().split('e').let { it[0] to it.getOrNull(1)?.toInt() }
	val text = when {
		exponent == null -> mantissa
		exponent < -6 -> "${mantissa.removeSuffix(".0")}e$exponent"
		else -> {
			val sign = if (value < 0) "-" else ""
			val digits = mantissa.removePrefix("-").removeSuffix(".0").replace(".", "")
			"${sign}0.${"0".repeat(-exponent - 1)}$digits"
		}
	}
	return json.parseToJsonElement(text) as JsonPrimitive
}

internal fun str(value: JsonElement?, max: Int): String {
	val text = value.string() ?: throw ApiError(400, "Invalid request")
	val trimmed = text.trimJs()
	checkRequest(trimmed.isNotEmpty() && text.length <= max)
	return trimmed
}

internal fun JsonElement?.truthy(): Boolean = when (this) {
	null, JsonNull -> false
	is JsonPrimitive -> if (isString) content.isNotEmpty() else number()?.let { it != 0.0 && !it.isNaN() } ?: (content == "true")
	else -> true
}

internal fun state(db: Db, voice: Boolean): JsonObject = buildJsonObject {
	put("me", checkNotNull(db.one("SELECT id,name,theme FROM users WHERE id=?", localUser)).toJsonObject())
	put("pushEnabled", false)
	put("notices", JsonArray(emptyList()))
	put("projects", JsonArray(projects(db).map { row ->
		JsonObject(row.toJsonObject() + ("members" to JsonArray(emptyList())))
	}))
	put("sections", rowsJson(db.all("SELECT * FROM sections WHERE p IN (SELECT id FROM projects)")))
	put("tasks", rowsJson(tasks(db)))
	put("history", rowsJson(activity(db)))
	put("voice", voice)
	put("cards", true)
}

// The receipt is saved in the caller's transaction, together with the task and history.
internal fun mutateTask(env: LocalEnv, action: String, b: JsonObject): JsonElement {
	val db = env.db
	val now = env.now()
	val op = b["op"].string()
	if ("op" in b) {
		if (op == null || !operationId.matches(op)) throw ApiError(400, "Invalid request")
		val previous = db.one("SELECT result FROM operations WHERE u=? AND op=?", localUser, op)
		if (previous != null) return json.parseToJsonElement(previous.getValue("result") as String)
	}
	val result = mutate(env, action, b, now)
	if (op != null) db.run("INSERT INTO operations VALUES(?,?,?,?)", localUser, op, result.toString(), now)
	return result
}

// Every task below this one, on all levels.
private const val tree = "WITH RECURSIVE tree(id) AS (SELECT id FROM tasks WHERE parent=? UNION SELECT tasks.id FROM tasks JOIN tree ON tasks.parent=tree.id)"

private fun descendants(db: Db, id: Long): List<Row> =
	db.all("$tree SELECT tasks.* FROM tasks JOIN tree ON tasks.id=tree.id", id)

private fun mutate(env: LocalEnv, action: String, b: JsonObject, now: Long): JsonObject {
	val db = env.db
	val below = b["below"] as? JsonArray
	checkRequest("below" !in b || below != null)
	val named = below?.mapNotNull { it.integer() }?.toSet()
	val t = if (b["id"].truthy()) {
		val id = b["id"].string() ?: b["id"].number() ?: throw ApiError(500, "Request failed")
		val task = db.one("SELECT * FROM tasks WHERE id=?", id) ?: throw ApiError(403, "Task unavailable")
		val p = task.getValue("p") as Long
		if (p != 0L) project(db, p)
		else checkRequest(task["u"] == localUser, "Task unavailable", 403)
		checkRequest(task["v"] == b["v"].integer(), staleTask, 409)
		task
	} else null
	if (action == "delete" && t != null) {
		val id = t.getValue("id") as Long
		val descendants = descendants(db, id)
		checkRequest(named != null || descendants.isEmpty(), hasSubtasks)
		checkRequest(descendants.all { named?.contains(it["id"]) == true }, staleTask, 409)
		for (x in listOf(t) + descendants) {
			record(env, x, "delete")
			db.run("DELETE FROM tasks WHERE id=?", x["id"])
		}
		return taskReply(id, (t.getValue("v") as Long) + 1)
	}
	if (action == "toggle" && t != null) {
		val id = t.getValue("id") as Long
		val done = t["done"] != 0L
		val next = if (!done && t["repeat"] != "") nextOccurrence(t, now) else null
		// After its last day a repeating task is completed like any other.
		if (next != null) {
			val due = next.getValue("due") as String
			val until = t.getValue("until") as String
			if (until.isEmpty() || due <= until) {
				return repeatTask(env, t, due, next.getValue("alarm") as Long, named, now)
			}
		}
		// Completing takes the open subtasks along, reopening only named ones.
		val along = descendants(db, id).filter { x -> x["done"] == t["done"] && (named?.contains(x["id"]) ?: !done) }
		for (x in listOf(t) + along) {
			db.run("UPDATE tasks SET done=1-done,doneAt=?,past=0,v=v+1 WHERE id=?", if (done) 0L else now, x["id"])
			record(env, x, if (done) "reopen" else "complete")
		}
		return buildJsonObject {
			put("id", id)
			put("v", (t.getValue("v") as Long) + 1)
			put("below", JsonArray(along.map { JsonPrimitive(it.getValue("id") as Long) }))
		}
	}
	checkRequest(action == "save")
	return save(env, b, t)
}

private fun repeatTask(env: LocalEnv, t: Row, due: String, alarm: Long, named: Set<Long>?, now: Long): JsonObject {
	val db = env.db
	val id = t.getValue("id") as Long
	db.run(
		"INSERT INTO tasks(title,notes,p,u,due,alarm,priority,assigned,section,labels,place,card,parent,done,sent,doneAt,past) SELECT title,notes,p,u,due,alarm,priority,assigned,section,labels,place,card,parent,1,1,?,1 FROM tasks WHERE id=?",
		now, id,
	)
	db.run("UPDATE tasks SET due=?,alarm=?,sent=0,v=v+1 WHERE id=?", due, alarm, id)
	record(env, t, "repeat")
	// The subtasks reopen and move to the next date. Repeating subtasks keep their own rhythm.
	val again = descendants(db, id).filter { x ->
		x["past"] == 0L && x["repeat"] == "" && (named == null || named.contains(x["id"]))
	}
	val moved = mutableListOf<JsonObject>()
	for (x in again) {
		val open = x["done"] == 0L
		// Those still open count as done for the date that is over.
		if (open) record(env, x, "complete")
		val childDue = x.getValue("due") as String
		val childAlarm = x.getValue("alarm") as Long
		if (open && childDue.isEmpty() && childAlarm == 0L) continue
		val change = shifted(childDue, childAlarm, x.getValue("zone") as String, t.getValue("due") as String, due)
		moved.add((change + ("id" to x["id"])).toJsonObject())
		db.run(
			"UPDATE tasks SET done=0,doneAt=0,due=?,alarm=?,sent=CASE WHEN alarm=? THEN sent ELSE 0 END,v=v+1 WHERE id=?",
			change["due"], change["alarm"], change["alarm"], x["id"],
		)
	}
	return buildJsonObject {
		put("next", due)
		put("nextAlarm", alarm)
		put("id", id)
		put("v", (t.getValue("v") as Long) + 1)
		put("below", JsonArray(moved.map { it.getValue("id") }))
		put("moved", JsonArray(moved))
	}
}

private fun save(env: LocalEnv, b: JsonObject, t: Row?): JsonObject {
	val db = env.db
	val p = b["p"].integer() ?: throw ApiError(403, "Project unavailable")
	if (p != 0L) project(db, p)
	val assigned = b["assigned"].integer()
	checkRequest(assigned == 0L || assigned == localUser)
	val notes = b["notes"].string()
	val priority = b["priority"].integer()
	checkRequest(notes != null && notes.length <= 4000 && priority in 1L..4L)
	val due = date(b["due"].string())
	val alarm = b["alarm"].integer()
	checkRequest(alarm != null && alarm in 0L..<253402300800000L)

	val old = t?.toJsonObject().orEmpty()
	fun field(key: String, default: JsonPrimitive): JsonElement =
		b[key]?.takeUnless { it is JsonNull } ?: old[key]?.takeUnless { it is JsonNull } ?: default

	val repeat = field("repeat", JsonPrimitive("")).string()
	if (repeat == null || repeat.length > 200 || !validRule.matches(repeat)) throw ApiError(400, "Invalid request")
	val until = if (repeat.isNotEmpty()) date(field("until", JsonPrimitive("")).string()) else ""
	val zone = field("zone", JsonPrimitive("UTC")).string()
	if (zone == null || zone.length > 80) throw ApiError(400, "Invalid request")
	if (repeat.isNotEmpty()) {
		checkRequest(due.isNotEmpty(), "Choose a due date for repetition")
		checkRequest(offsetZone.matches(zone) || zone.equals("UTC", true) || TimeZone.availableZoneIds.any { it.equals(zone, true) }, "Invalid time zone")
	}
	val anchor = if (t?.get("repeat") == repeat && t["due"] == due) t["anchor"] else maxOf(
		due.takeLast(2).toLongOrNull() ?: 0L,
		if (t == null) b["anchor"].integer()?.takeIf { it <= 31L } ?: 0L else 0L,
	)
	val interval = intervalNumber(field("interval", JsonPrimitive(1)))
	val fromDone = if (field("fromDone", JsonPrimitive(0)).truthy()) 1L else 0L
	checkRequest(interval != null && interval in 1.0..365.0 && interval == interval.toLong().toDouble())
	val parent = field("parent", JsonPrimitive(0)).integer()?.takeIf { it >= 0L } ?: throw ApiError(400, "Invalid request")
	var section = field("section", JsonPrimitive("")).string()?.trimJs() ?: throw ApiError(400, "Invalid request")
	val labels = field("labels", JsonPrimitive("")).string()?.trimJs() ?: throw ApiError(400, "Invalid request")
	checkRequest(section.length <= 80 && labels.length <= 500)
	val place = checkPlace(field("place", JsonPrimitive("")))
	val card = checkCard(field("card", JsonPrimitive("")))
	var ancestor = parent
	while (ancestor != 0L) {
		val row = db.one("SELECT * FROM tasks WHERE id=?", ancestor)
		if (row == null || row["p"] != p || (p == 0L && row["u"] != localUser) || ancestor == t?.get("id")) {
			throw ApiError(400, "Invalid parent task")
		}
		if (ancestor == parent) section = row.getValue("section") as String
		ancestor = row.getValue("parent") as Long
	}
	if (p == 0L) section = ""
	if (section.isNotEmpty()) {
		db.run("INSERT OR IGNORE INTO sections VALUES(?,?)", p, section)
		section = checkNotNull(db.one("SELECT name FROM sections WHERE p=? AND name=?", p, section)).getValue("name") as String
	}

	val args = arrayOf(
		str(b["title"], 300), notes, p, localUser, due, alarm, priority, assigned, repeat, zone,
		anchor, checkNotNull(interval).toLong(), fromDone, until, parent, section, labels, place, card,
	)
	val taskId = if (t != null) {
		val id = t.getValue("id") as Long
		db.run(
			"UPDATE tasks SET title=?,notes=?,p=?,u=?,due=?,alarm=?,priority=?,assigned=?,repeat=?,zone=?,anchor=?,interval=?,fromDone=?,until=?,parent=?,section=?,labels=?,place=?,card=?,sent=CASE WHEN alarm=? THEN sent ELSE 0 END,v=v+1 WHERE id=?",
			*args, alarm, id,
		)
		id
	} else db.run(
		"INSERT INTO tasks(title,notes,p,u,due,alarm,priority,assigned,repeat,zone,anchor,interval,fromDone,until,parent,section,labels,place,card) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
		*args,
	).lastInsertRowid
	if (t?.get("assigned") != assigned) db.run("DELETE FROM notices WHERE task=?", taskId)
	if (t != null && t["p"] != p) {
		// Subtasks go along. Local mode knows one user, the only one who can stay assigned.
		db.run(
			"$tree UPDATE tasks SET p=?,u=?,section=?,assigned=CASE WHEN assigned=? THEN assigned ELSE 0 END,v=v+1 WHERE id IN (SELECT id FROM tree)",
			taskId, p, localUser, section, localUser,
		)
		db.run("DELETE FROM positions WHERE task=?", taskId)
	} else if (t != null && section != t["section"]) {
		db.run("$tree UPDATE tasks SET section=?,v=v+1 WHERE id IN (SELECT id FROM tree)", taskId, section)
	}
	val updated = checkNotNull(db.one("SELECT * FROM tasks WHERE id=?", taskId))
	record(env, updated, if (t == null) "create" else "edit")
	return taskReply(taskId, updated.getValue("v") as Long)
}

private fun taskReply(id: Long, v: Long): JsonObject = buildJsonObject {
	put("id", id)
	put("v", v)
}

private val isoDate = Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}")

private fun date(day: String?): String {
	if (day == "") return day
	if (day == null || !isoDate.matches(day)) throw ApiError(400, "Invalid date")
	try {
		LocalDate.parse(day)
	} catch (_: IllegalArgumentException) {
		throw ApiError(400, "Invalid date")
	}
	return day
}

// Unlike the other integers, the server applies Number() to an interval before checking it.
private fun intervalNumber(value: JsonElement): Double? {
	if (value is JsonPrimitive && !value.isString) return value.number() ?: if (value.content == "true") 1.0 else null
	val text = value.arrayString().trimJs()
	return when {
		decimal.matches(text) -> text.toDoubleOrNull()
		hexadecimal.matches(text) -> text.drop(2).toLongOrNull(16)?.toDouble()
		octal.matches(text) -> text.drop(2).toLongOrNull(8)?.toDouble()
		binary.matches(text) -> text.drop(2).toLongOrNull(2)?.toDouble()
		else -> null
	}
}

private fun JsonElement.arrayString(): String = when (this) {
	JsonNull -> ""
	is JsonArray -> joinToString(",") { it.arrayString() }
	is JsonPrimitive -> content
	is JsonObject -> "[object Object]"
}

private val decimal = Regex("[+-]?(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)(?:[eE][+-]?[0-9]+)?")
private val hexadecimal = Regex("0[xX][0-9a-fA-F]+")
private val octal = Regex("0[oO][0-7]+")
private val binary = Regex("0[bB][01]+")

// Port of public/input.js. The JS is the source of truth.
private const val monthDay = "(?:-1|[1-9]|[12][0-9]|3[01]|(?:-1|[1-4])#[1-7]|(?:-1|1?[1-9]|10|2[0-3])#w)"
private const val monthNumber = "(?:[1-9]|1[0-2])"
private fun list(item: String) = "$item(?:,$item)*"
private val validRule = Regex(
	"(?:|hourly|daily|weekdays|weekly|monthly|yearly|last|weekly:${list("[1-7]")}|monthly:${list(monthDay)}|yearly:${list("$monthNumber/$monthDay")})",
)

// Port of server/service.js. The JS is the source of truth.
internal const val visible = "((t.p=0 AND t.u=?) OR t.p IN (SELECT id FROM projects))"

private fun tasks(db: Db): List<Row> = db.all(
	"""SELECT t.*,r.pos,
	 (SELECT count(*) FROM comments WHERE task=t.id) commentCount,
	 (SELECT count(*) FROM attachments WHERE task=t.id) fileCount
	 FROM tasks t LEFT JOIN positions r ON r.task=t.id AND r.u=?
	 WHERE $visible ORDER BY t.id DESC""".trimIndent(),
	localUser, localUser,
)

internal fun voiceLabels(db: Db): List<Row> = db.all(
	"SELECT t.labels FROM tasks t WHERE $visible ORDER BY t.id DESC", localUser,
)

internal fun record(env: LocalEnv, t: Row, action: String) {
	env.db.run(
		"INSERT INTO history(u,p,actor,action,task,title,created) VALUES(?,?,?,?,?,?,?)",
		localUser, t["p"], "", action, t["id"], t["title"], env.now(),
	)
}

internal fun rowsJson(rows: List<Row>): JsonArray = JsonArray(rows.map { it.toJsonObject() })
