package app.pairlist.shared.local

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

// Port of server/service.js. The JS is the source of truth.
internal fun widget(db: Db): JsonArray = rowsJson(db.all(
	"SELECT id,title,due FROM tasks t WHERE done=0 AND assigned IN (0,?) AND $visible " +
		"ORDER BY due='',due,priority,id DESC LIMIT 20",
	localUser, localUser,
))

internal fun activity(db: Db): List<Row> = db.all(
	"SELECT * FROM history t WHERE $visible ORDER BY id DESC LIMIT 150",
	localUser,
)

// One page of the history, newest first, with the filters of the report.
internal fun report(db: Db, b: JsonObject): JsonArray {
	val where = mutableListOf(visible)
	val values = mutableListOf<Any?>(localUser)
	fun filter(sql: String, key: String) {
		val value = b[key] ?: return
		val integer = value.integer()
		checkRequest(integer != null && integer >= 0)
		where.add(sql)
		values.add(integer)
	}
	filter("p=?", "p")
	filter("u=?", "who")
	filter("created>=?", "since")
	filter("id<?", "before")
	if ("actions" in b) {
		val actions = (b["actions"] as? JsonArray).orEmpty().map { it.string() }
		checkRequest(actions.size in 1..20 && actions.none { it == null })
		where.add("action IN (" + actions.joinToString(",") { "?" } + ")")
		values.addAll(actions)
	}
	return rowsJson(db.all(
		"SELECT * FROM history t WHERE " + where.joinToString(" AND ") + " ORDER BY id DESC LIMIT 50",
		*values.toTypedArray(),
	))
}

// Port of server/index.js. The JS is the source of truth.
internal fun read(b: JsonObject): JsonObject {
	val id = b["id"].integer()
	checkRequest(id != null && id > 0)
	// Local tasks have no assignment notices to clear.
	return JsonObject(emptyMap())
}

private val validTheme = Regex("[a-z]+")

internal fun theme(db: Db, b: JsonObject): JsonObject {
	val theme = str(b["theme"], 20)
	checkRequest(validTheme.matches(theme))
	db.run("UPDATE users SET theme=? WHERE id=?", theme, localUser)
	return JsonObject(emptyMap())
}

internal fun alarms(env: LocalEnv): JsonArray = rowsJson(env.db.all(
	"SELECT id,title,alarm FROM tasks t WHERE done=0 AND alarm>? AND assigned IN (0,?) AND $visible",
	env.now(), localUser, localUser,
))

internal fun projectActivity(db: Db, b: JsonObject): JsonArray {
	val id = project(db, b["id"].integer()).getValue("id")
	return rowsJson(db.all("SELECT * FROM history WHERE p=? ORDER BY id DESC LIMIT 150", id))
}
