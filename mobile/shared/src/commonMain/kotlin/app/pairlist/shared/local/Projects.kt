package app.pairlist.shared.local

import app.pairlist.shared.ApiError
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

// Port of server/index.js. The JS is the source of truth.
private val Row.id: Long get() = getValue("id") as Long
private val Row.parent: Long get() = getValue("parent") as Long

// Sidebar order, with every project right before its subprojects.
internal fun projects(db: Db): List<Row> {
	val rows = db.all(
		"""SELECT p.*,a.name creator,
		 EXISTS(SELECT 1 FROM projectFavorites f WHERE f.p=p.id AND f.u=?) favorite,
		 COALESCE(h.parent,0) parent,NULL partner,NULL guest
		 FROM projects p JOIN users a ON owner=a.id
		 LEFT JOIN projectPositions o ON o.p=p.id AND o.u=?
		 LEFT JOIN projectParents h ON h.p=p.id AND h.u=?
		 WHERE p.owner=? ORDER BY o.pos IS NULL,o.pos,p.id""".trimIndent(),
		localUser, localUser, localUser, localUser,
	)
	val children = rows.groupBy { it.parent }
	fun below(parent: Long): List<Row> = children[parent].orEmpty().flatMap { listOf(it) + below(it.id) }
	return below(0)
}

internal fun project(db: Db, id: Long?): Row =
	projects(db).firstOrNull { it.id == id } ?: throw ApiError(403, "Project unavailable")

// Put a project under parent, before above, after below, or at the end.
private fun arrange(db: Db, id: Long, parentValue: JsonElement?, above: JsonElement? = null, below: JsonElement? = null) {
	val list = projects(db)
	val byId = list.associateBy { it.id }
	val next = above?.takeUnless { it is JsonNull } ?: below
	val number = parentValue.number()
	checkRequest(number != null && number >= 0 && number % 1.0 == 0.0)
	val parent = if (number == 0.0) 0L else
		byId[parentValue.integer()]?.id ?: throw ApiError(403, "Project unavailable")
	val sibling = next?.let { byId[it.integer()] ?: throw ApiError(403, "Project unavailable") }
	if (sibling != null) checkRequest(sibling.parent == parent && sibling.id != id)

	var depth = 0
	var up = byId[parent]
	while (up != null) {
		checkRequest(up.id != id, "A project cannot be moved into itself")
		up = byId[up.parent]
		depth++
	}
	val children = list.groupBy { it.parent }
	fun height(id: Long): Int = children[id]?.maxOf { 1 + height(it.id) } ?: 0
	checkRequest(depth + height(id) < 4, "Projects can only be nested four levels")

	if (parent != 0L) db.run("INSERT OR REPLACE INTO projectParents VALUES(?,?,?)", localUser, id, parent)
	else db.run("DELETE FROM projectParents WHERE u=? AND p=?", localUser, id)
	val ids = list.map { it.id }.filterNot { it == id }.toMutableList()
	val at = if (sibling == null) ids.size else ids.indexOf(sibling.id) + if (above.truthy()) 0 else 1
	ids.add(at, id)
	fun save(ids: List<Long>) = ids.forEachIndexed { pos, project ->
		db.run("INSERT OR REPLACE INTO projectPositions VALUES(?,?,?)", localUser, project, pos)
	}
	save(ids)
	// Once more with the subprojects right behind their project.
	save(projects(db).map { it.id })
}

internal fun mutateProject(db: Db, action: String, b: JsonObject): JsonObject {
	when (action) {
		"section" -> {
			val p = project(db, b["p"].integer()).id
			val name = str(b["name"], 80)
			if (b["remove"].truthy()) {
				checkRequest(
					db.one("SELECT id FROM tasks WHERE p=? AND section=? COLLATE NOCASE", p, name) == null,
					"Section contains tasks",
				)
				db.run("DELETE FROM sections WHERE p=? AND name=?", p, name)
			} else db.run("INSERT OR IGNORE INTO sections VALUES(?,?)", p, name)
		}
		"project" -> {
			val members = b["members"]
			val noMembers = members == null || members == JsonNull || (members is JsonArray && members.isEmpty())
			val noPartner = listOf(b["guest"], b["partner"]).all { it == null || it == JsonNull || it.string() == "" }
			checkRequest(noMembers && noPartner, "Request failed")
			if (!b["id"].truthy()) {
				val id = db.run("INSERT INTO projects(name,owner) VALUES(?,?)", str(b["name"], 100), localUser).lastInsertRowid
				val next = b["above"]?.takeUnless { it is JsonNull } ?: b["below"]
				// Without a place it comes last, also after projects added later.
				if (next != null || b["parent"].truthy()) {
					val parent = b["parent"]?.takeUnless { it is JsonNull } ?: JsonPrimitive(project(db, next.integer()).parent)
					arrange(db, id, parent, b["above"], b["below"])
				}
			} else {
				val p = project(db, b["id"].integer())
				db.run("UPDATE projects SET name=? WHERE id=?", str(b["name"], 100), p.id)
				if ("parent" in b && b["parent"].integer() != p.parent) arrange(db, p.id, b["parent"])
			}
		}
		"moveProject" -> {
			val p = project(db, b["id"].integer())
			arrange(db, p.id, b["parent"], b["above"], b["below"])
		}
		"favoriteProject" -> {
			val p = project(db, b["id"].integer())
			if (b["enabled"].truthy()) db.run("INSERT OR IGNORE INTO projectFavorites VALUES(?,?)", localUser, p.id)
			else db.run("DELETE FROM projectFavorites WHERE u=? AND p=?", localUser, p.id)
		}
		"deleteProject" -> {
			val p = project(db, b["id"].integer())
			checkRequest(
				db.one("SELECT id FROM tasks WHERE p=?", p.id) == null,
				"Move or delete all tasks first, including completed tasks",
			)
			db.run("DELETE FROM sections WHERE p=?", p.id)
			db.run("DELETE FROM projects WHERE id=?", p.id)
		}
		else -> error("Unknown project action: $action")
	}
	return JsonObject(emptyMap())
}

// Port of server/service.js. The JS is the source of truth.
internal fun order(db: Db, b: JsonObject): JsonObject {
	val ids = b["ids"] as? JsonArray
	if (ids == null || ids.size !in 1..3000) throw ApiError(400, "Invalid request")
	// A JSON number may be spelled as an integer, decimal, or exponent.
	val primitives = ids.filterIsInstance<JsonPrimitive>()
	checkRequest(primitives.map { it.integer() ?: it.number() ?: it }.toSet().size == primitives.size)
	fun get(id: JsonElement): Row {
		val value = id.string() ?: id.number() ?: if (id is JsonNull) null else throw ApiError(500, "Request failed")
		return db.one("SELECT * FROM tasks t WHERE t.id=? AND $visible", value, localUser)
			?: throw ApiError(403, "Task unavailable")
	}
	val first = get(ids.first())
	val tasks = ids.map { id ->
		val t = get(id)
		checkRequest(t["parent"] == first["parent"] && t["p"] == first["p"] && t["section"] == first["section"])
		t
	}
	tasks.forEachIndexed { pos, t -> db.run("INSERT OR REPLACE INTO positions VALUES(?,?,?)", localUser, t.id, pos) }
	return JsonObject(emptyMap())
}
