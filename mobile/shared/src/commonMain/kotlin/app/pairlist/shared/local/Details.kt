package app.pairlist.shared.local

import app.pairlist.shared.ApiError
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.io.encoding.Base64

// Port of server/service.js. The JS is the source of truth.
private const val fileLimit = 5 * 1024 * 1024
private val unsafeName = Regex("[\\\\/\\u0000-\\u001f\\u202a-\\u202e\\u2066-\\u2069]")

internal fun handleDetails(env: LocalEnv, action: String, b: JsonObject): JsonObject {
	val db = env.db
	val t = db.one("SELECT * FROM tasks t WHERE t.id=? AND $visible", b["id"].sqliteId(), localUser)
		?: throw ApiError(403, "Task unavailable")
	val id = t.getValue("id") as Long
	when (action) {
		"details" -> return buildJsonObject {
			val comments = db.all(
				"SELECT c.*,users.name author FROM comments c JOIN users ON c.u=users.id WHERE task=? ORDER BY c.id",
				id,
			)
			val files = db.all(
				"SELECT a.id,a.u,a.name,a.created,length(a.data) size,users.name author FROM attachments a JOIN users ON a.u=users.id WHERE task=? ORDER BY a.id",
				id,
			)
			put("comments", JsonArray(comments.map { it.toJsonObject() }))
			put("files", JsonArray(files.map { it.toJsonObject() }))
		}
		"comment" -> db.run(
			"INSERT INTO comments(task,u,body,created) VALUES(?,?,?,?)",
			id, localUser, str(b["body"], 4000), env.now(),
		)
		"upload" -> {
			val data = decodeUpload(str(b["data"], 7000000))
			checkRequest(data.size in 1..fileLimit)
			// Also drop bidi controls that could disguise the file extension.
			val name = str(b["name"], 200).replace(unsafeName, "_")
			db.run(
				"INSERT INTO attachments(task,u,name,data,created) VALUES(?,?,?,?,?)",
				id, localUser, name, data, env.now(),
			)
		}
		"download" -> {
			val item = b["item"].sqliteId()
			val file = db.one("SELECT name,length(data) size FROM attachments WHERE id=? AND task=?", item, id)
				?: throw ApiError(404, "File unavailable")
			return buildJsonObject {
				put("name", file.getValue("name") as String)
				put("data", Base64.encode(readFile(db, item, id, (file.getValue("size") as Long).toInt())))
			}
		}
		"removeFile", "removeComment" -> {
			val table = if (action == "removeFile") "attachments" else "comments"
			checkRequest(
				db.run("DELETE FROM $table WHERE task=? AND id=? AND u=?", id, b["item"].sqliteId(), localUser).changes > 0,
				"Owner only", 403,
			)
		}
		else -> error("Unknown detail action: $action")
	}
	record(env, t, action)
	return JsonObject(emptyMap())
}

private fun JsonElement?.sqliteId(): Any? =
	if (this == JsonNull) null else integer() ?: number() ?: string() ?: throw ApiError(500, "Request failed")

private fun readFile(db: Db, item: Any?, task: Long, size: Int): ByteArray {
	// A full attachment can exceed Android's CursorWindow. Read one small row at a time.
	val data = ByteArray(size)
	val chunkSize = 1024 * 1024
	for (offset in data.indices step chunkSize) {
		val row = checkNotNull(db.one(
			"SELECT substr(data,?,?) data FROM attachments WHERE id=? AND task=?",
			offset + 1, chunkSize, item, task,
		))
		(row.getValue("data") as ByteArray).copyInto(data, offset)
	}
	return data
}

private fun decodeUpload(value: String): ByteArray {
	try {
		return Base64.decode(value)
	} catch (_: IllegalArgumentException) {
		// Node also accepts both alphabets, ignores stray bytes, and stops at the first "=".
		val data = ByteArray(value.length * 3 / 4)
		var length = 0
		var bits = 0
		var available = 0
		for (char in value) {
			val byte = (char.code and 0xff).toChar()
			val digit = when (byte) {
				'=' -> break
				in 'A'..'Z' -> byte - 'A'
				in 'a'..'z' -> byte - 'a' + 26
				in '0'..'9' -> byte - '0' + 52
				'+', '-' -> 62
				'/', '_' -> 63
				else -> continue
			}
			bits = (bits shl 6) or digit
			available += 6
			if (available >= 8) {
				available -= 8
				data[length++] = (bits ushr available).toByte()
			}
		}
		return data.copyOf(length)
	}
}
