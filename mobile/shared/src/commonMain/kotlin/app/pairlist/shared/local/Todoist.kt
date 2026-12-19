package app.pairlist.shared.local

import app.pairlist.shared.ApiError
import app.pairlist.shared.json
import app.pairlist.shared.localAlarmMillis
import app.pairlist.shared.parseTask
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.io.encoding.Base64
import kotlin.time.Clock
import kotlin.time.Instant

// Port of server/todoist.js. The JS is the source of truth.
internal const val todoistFileLimit = 100
internal const val todoistUnpackedLimit = 8 * 1024 * 1024
private const val uploadLimit = 5 * 1024 * 1024
private const val rowLimit = 15000
// csv-parse checks the current field length before appending each byte.
private const val recordLimit = 32001
internal const val todoistFileError = "Check file names and sizes"

internal data class UnzippedCsv(val name: String, val data: ByteArray, val size: Int)
internal expect fun unzip(bytes: ByteArray, remaining: Int): List<UnzippedCsv>
internal expect fun digest(value: String): String
internal expect fun randomBatch(): String

private fun requireValid(value: Boolean, message: String = "Invalid Todoist export") =
	checkRequest(value, message)

internal fun isTodoistCsv(name: String): Boolean =
	name.endsWith(".csv", ignoreCase = true) && !name.startsWith("__MACOSX/")

private val base64 = Base64.withPadding(Base64.PaddingOption.ABSENT_OPTIONAL)
private val base64Chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

private fun readFiles(files: JsonArray): Map<String, ByteArray> {
	requireValid(files.size in 1..todoistFileLimit)
	var size = 0
	var uploaded = 0
	val entries = linkedMapOf<String, ByteArray>()
	fun accept(name: String, bytes: ByteArray, charged: Int) {
		size += charged
		requireValid(
			size <= todoistUnpackedLimit && entries.size < todoistFileLimit && name !in entries && name.length <= 512,
			todoistFileError,
		)
		entries[name] = bytes
	}
	for (file in files) {
		val source = file as? JsonObject ?: throw ApiError(400, "Invalid Todoist export")
		val name = source["name"].string() ?: throw ApiError(400, "Invalid Todoist export")
		val encoded = source["data"].string() ?: throw ApiError(400, "Invalid Todoist export")
		// Buffer.from accepts either alphabet and skips whitespace and invalid characters.
		val normalized = encoded.substringBefore('=').replace('-', '+').replace('_', '/').filter { it in base64Chars }
		val length = normalized.length - if (normalized.length % 4 == 1) 1 else 0
		requireValid(uploaded + length.toLong() * 3 / 4 <= uploadLimit, todoistFileError)
		// Buffer.from also ignores unused bits in the last character.
		val tail = length % 4
		val bytes = if (tail == 0) base64.decode(normalized.take(length)) else {
			val bits = base64Chars.indexOf(normalized[length - 1])
			val last = base64Chars[bits and if (tail == 2) 48 else 60]
			base64.decode(normalized.take(length - 1) + last)
		}
		uploaded += bytes.size
		if (name.endsWith(".zip", ignoreCase = true)) {
			val zip = unzip(bytes, todoistUnpackedLimit - size)
			requireValid(zip.isNotEmpty())
			for ((entry, data, charged) in zip) accept(entry, data, charged)
		} else {
			requireValid(isTodoistCsv(name))
			accept(name, bytes, bytes.size)
		}
	}
	return entries
}

private val isoDay = Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}")
private fun isDay(value: String) = isoDay.matches(value) && runCatching { LocalDate.parse(value) }.isSuccess

private data class Timing(
	val due: String = "",
	val raw: String? = null,
	val next: String? = null,
	val time: String? = null,
	val repeat: String? = null,
	val interval: Int? = null,
	val fromDone: Boolean? = null,
	val until: String? = null,
)

private const val space = """[\u0009-\u000D\u0020\u00A0\u1680\u2000-\u200A\u2028\u2029\u202F\u205F\u3000\uFEFF]"""
private val ordinal = Regex("""(\d(?:\.|st|nd|rd|th))$space+(?:tag|day)$""", RegexOption.IGNORE_CASE)
private val year = Regex("""(?<!\d)\d{4}(?!\d)""")

private fun timing(raw: String, now: LocalDateTime): Timing {
	if (raw.isEmpty()) return Timing()
	if (isDay(raw)) return Timing(due = raw)
	if (raw.length > 120) return Timing(raw = raw)
	// In Todoist "every 3rd day" is the third of the month.
	val parsed = parseTask(raw.replace(ordinal, "$1"), emptyList(), now, emptyList(), 0)
	if (parsed.title.isNotEmpty() || parsed.invalid || parsed.due.isEmpty()) return Timing(raw = raw)
	val time = if (parsed.repeat == "hourly") "" else parsed.alarm.drop(11)
	if (parsed.repeat.isNotEmpty()) return Timing(
		raw = raw, next = parsed.due, time = time, repeat = parsed.repeat,
		interval = parsed.interval, fromDone = parsed.fromDone, until = parsed.until,
	)
	// A date without a year might be overdue or next year's.
	if (!year.containsMatchIn(raw)) return Timing(raw = raw, time = time)
	return Timing(due = parsed.due, time = time)
}

private val projectId = Regex(""" \[([\w-]+)]$""")
private val inbox = Regex("inbox|eingang", RegexOption.IGNORE_CASE)
private val trimSpace = Regex(space)
private val label = Regex("""(?:^|(?<=$space))@[\p{L}\p{N}_-]+(?=$space|$)""")

private data class ExportTask(
	val title: String, val priority: Int, val labels: String, val notes: MutableList<String>,
	val section: String, val parent: Int?, val person: Int, val timing: Timing,
)

private data class ExportProject(
	val name: String, val key: String, val tasks: List<ExportTask>, val sections: List<String>,
	val people: List<String>, val comments: List<String>,
)

private fun String.trimExport() = trim { trimSpace.matches(it.toString()) }

private val decimal = Regex("""[+-]?(?:[0-9]+\.?[0-9]*|\.[0-9]+)(?:[eE][+-]?[0-9]+)?""")
private fun numberField(value: String, default: Int): Int? {
	if (value.isEmpty()) return default
	val text = value.trimExport()
	if (text.isEmpty()) return 0
	val radix = when (text.take(2).lowercase()) {
		"0x" -> 16
		"0o" -> 8
		"0b" -> 2
		else -> 10
	}
	if (radix != 10) return text.drop(2).takeUnless { it.startsWith('+') || it.startsWith('-') }?.toIntOrNull(radix)
	val number = text.takeIf(decimal::matches)?.toDoubleOrNull() ?: return null
	return number.toInt().takeIf { it.toDouble() == number }
}

fun parseExport(files: JsonArray): JsonArray =
	JsonArray(parseProjects(files, Clock.System.now().toEpochMilliseconds()).map { it.toJson(preview = false) })

private fun parseProjects(files: JsonArray, now: Long): List<ExportProject> {
	try {
		val projects = mutableListOf<ExportProject>()
		val localNow = Instant.fromEpochMilliseconds(now).toLocalDateTime(TimeZone.currentSystemDefault())
		var count = 0
		for ((filename, bytes) in readFiles(files)) {
			val rows = csvRows(bytes.decodeToString(throwOnInvalidSequence = true).removePrefix("\uFEFF"))
			count += rows.size
			requireValid(count <= rowLimit, "Too many rows")
			val source = filename.substringAfterLast('/').dropLast(4)
			val id = projectId.find(source)
			val name = source.replace(projectId, "").trimExport()
			val key = digest(if (id != null) "id:" + id.groupValues[1] else buildJsonArray {
				add(name)
				add(JsonArray(rows.map { row -> JsonObject(row.mapValues { JsonPrimitive(it.value) }) }))
			}.toString())
			requireValid(name.isNotEmpty() && projects.none { it.key == key }, "Duplicate or missing project")

			val personIndex = linkedMapOf<String, Int>()
			val comments = mutableListOf<String>()
			val tasks = mutableListOf<ExportTask>()
			val sections = mutableListOf<String>()
			val stack = mutableListOf<Int>()
			var section = ""
			var last: ExportTask? = null
			for (row in rows) {
				val type = row.getValue("TYPE").trimExport()
				val content = row.getValue("CONTENT").trimExport()
				when (type) {
					"meta" -> continue
					"" -> requireValid(content.isEmpty())
					"section" -> {
						requireValid(content.isNotEmpty() && content.length <= 80, "Invalid section")
						section = content
						sections.add(section)
						stack.clear()
						last = null
					}
					"note", "reminder", "project_note" -> {
						val line = if (type == "reminder") listOf(
							"Todoist", row["REMINDER_TYPE"], row["REMINDER_OFFSET"], row["REMINDER_DATE"], content,
						).filterNotNull().filter { it.isNotEmpty() }.joinToString(" ")
						else listOfNotNull(row["AUTHOR"]?.substringBefore(" ("), content)
							.filter { it.isNotEmpty() }.joinToString(" · ")
						if (type == "project_note") comments.add(line)
						else (last ?: throw ApiError(400, "Invalid Todoist export")).notes.add(line)
					}
					"task" -> {
						val depth = (numberField(row.getValue("INDENT"), 1) ?: 0) - 1
						requireValid(depth in 0..stack.size && depth < 32, "Invalid subtask")
						val labels = label.findAll(content).joinToString(" ") { it.value }
						val title = label.replace(content, "").trimExport().ifEmpty { content }
						val priority = numberField(row.getValue("PRIORITY"), 4)
						requireValid(
							title.isNotEmpty() && title.length <= 300 && labels.length <= 500 && priority != null && priority in 1..4,
							"Invalid task or field too long",
						)
						val responsible = row["RESPONSIBLE"].orEmpty().trimExport()
						if (responsible.isNotEmpty() && responsible !in personIndex) {
							requireValid(responsible.length <= 300 && personIndex.size < 500)
							personIndex[responsible] = personIndex.size
						}
						val notes = listOfNotNull(
							row["DESCRIPTION"]?.takeIf { it.isNotEmpty() },
							row["DEADLINE"]?.takeIf { it.isNotEmpty() }?.let { "Deadline · $it" },
							row["DURATION"]?.takeIf { it.isNotEmpty() }?.let { "Todoist · $it ${row["DURATION_UNIT"].orEmpty()}" },
						).toMutableList()
						last = ExportTask(
							title, checkNotNull(priority), labels, notes, section, stack.getOrNull(depth - 1),
							personIndex[responsible] ?: -1, timing(row["DATE"].orEmpty().trimExport(), localNow),
						)
						stack.subList(depth, stack.size).clear()
						stack.add(tasks.size)
						tasks.add(last)
					}
					else -> requireValid(false, "Unsupported row type")
				}
			}
			if (tasks.isEmpty() && sections.isEmpty() && comments.isEmpty() && inbox.matches(name)) continue
			projects.add(ExportProject(name, key, tasks, sections, personIndex.keys.toList(), comments))
		}
		requireValid(projects.isNotEmpty(), "No projects")
		return projects
	} catch (error: ApiError) {
		throw error
	} catch (_: Exception) {
		throw ApiError(400, "Invalid Todoist export")
	}
}

// Read strict CSV with the export's first record delimiter, quoted fields and doubled quotes.
private fun csvRows(csv: String): List<Map<String, String>> {
	var delimiter = ""
	var index = 0
	var header: List<String>? = null
	val rows = mutableListOf<Map<String, String>>()
	while (index < csv.length && rows.size <= rowLimit) {
		val fields = mutableListOf<String>()
		val recordStart = index
		var recordLength = 0
		do {
			val field = StringBuilder()
			val quoted = csv.getOrNull(index) == '"'
			if (quoted) index++
			var closed = !quoted
			while (index < csv.length) {
				val char = csv[index]
				if (quoted) {
					if (char == '"') {
						index++
						if (csv.getOrNull(index) != '"') {
							closed = true
							break
						}
					}
				} else {
					if (char == ',' || isRecordEnd(csv, index, delimiter)) break
					requireValid(char != '"')
				}
				field.append(char)
				requireValid(recordLength + field.length <= recordLimit)
				index++
			}
			requireValid(closed)
			val value = field.toString()
			requireValid(recordLength + value.encodeToByteArray().size <= recordLimit)
			recordLength += value.length
			fields.add(value)
			requireValid(fields.size <= (header?.size ?: 64))
			if (csv.getOrNull(index) != ',') break
			index++
		} while (true)
		val recordEnd = index
		if (index < csv.length) {
			requireValid(isRecordEnd(csv, index, delimiter))
			if (delimiter.isEmpty()) delimiter = when {
				csv.startsWith("\r\n", index) -> "\r\n"
				csv[index] == '\r' -> "\r"
				else -> "\n"
			}
			index += delimiter.length
		}
		if (recordStart == recordEnd) continue
		if (header == null) {
			requireValid(listOf("TYPE", "CONTENT", "PRIORITY", "INDENT").all { it in fields })
			requireValid(fields.all { headerField.matches(it) } && fields.distinct().size == fields.size)
			header = fields
		} else {
			requireValid(fields.size == header.size)
			val row = header.zip(fields).toMap()
			// JSON.stringify orders headers that are JavaScript array indices before the other keys.
			rows.add(row.entries.sortedBy { (key) ->
				key.toLongOrNull()?.takeIf { it in 0L..4294967294L && it.toString() == key } ?: Long.MAX_VALUE
			}.associate { it.toPair() })
		}
	}
	requireValid(header != null)
	return rows
}

private val headerField = Regex("[A-Z_0-9]+")

private fun isRecordEnd(csv: String, index: Int, delimiter: String) =
	if (delimiter.isEmpty()) csv[index] == '\r' || csv[index] == '\n' else csv.startsWith(delimiter, index)

private fun strings(values: List<String>) = JsonArray(values.map(::JsonPrimitive))

private fun ExportProject.toJson(preview: Boolean, duplicate: Boolean = false): JsonObject = buildJsonObject {
	put("name", name)
	put("key", key)
	if (preview) {
		put("duplicate", duplicate)
		put("comments", comments.size)
		put("sections", sections.size)
	} else {
		put("comments", strings(comments))
		put("sections", strings(sections))
	}
	put("people", strings(people))
	put("tasks", JsonArray(tasks.map { task ->
		buildJsonObject {
			put("title", task.title)
			put("person", task.person)
			task.parent?.let { put("parent", it) }
			put("due", task.timing.due)
			task.timing.raw?.let { put("raw", it) }
			task.timing.next?.let { put("next", it) }
			task.timing.time?.let { put("time", it) }
			task.timing.repeat?.let { put("repeat", it) }
			if (!preview) {
				put("priority", task.priority)
				put("labels", task.labels)
				put("notes", strings(task.notes))
				put("section", task.section)
				task.timing.interval?.let { put("interval", it) }
				task.timing.fromDone?.let { put("fromDone", it) }
				task.timing.until?.let { put("until", it) }
			}
		}
	}))
}

// Older Android SQLite versions lack json_each. A batch has at most 100 project IDs.
private fun snapshot(db: Db, ids: List<Long>): String {
	val params = ids.toTypedArray()
	val projects = ids.joinToString(",") { "?" }
	val scope = "p IN ($projects)"
	val link = "task IN (SELECT id FROM tasks WHERE $scope)"
	return digest(buildJsonArray {
		add(JsonArray(db.all("SELECT * FROM projects WHERE id IN ($projects) ORDER BY id", *params).map(Row::toJsonObject)))
		// A ringing reminder updates sent without editing the task.
		add(JsonArray(db.all("SELECT * FROM tasks WHERE $scope ORDER BY id", *params).map { (it - "sent").toJsonObject() }))
		add(JsonArray(db.all("SELECT * FROM sections WHERE $scope ORDER BY rowid", *params).map(Row::toJsonObject)))
		add(JsonArray(db.all("SELECT p,u FROM members WHERE $scope ORDER BY p,u", *params).map(Row::toJsonObject)))
		for (table in listOf("comments", "attachments")) {
			add(JsonArray(db.all("SELECT rowid AS rowid FROM $table WHERE $link ORDER BY rowid", *params).map(Row::toJsonObject)))
		}
		add(JsonArray(db.all("SELECT * FROM positions WHERE $link ORDER BY rowid", *params).map(Row::toJsonObject)))
	}.toString())
}

internal fun todoist(env: LocalEnv, action: String, b: JsonObject): JsonObject {
	checkRequest(b["accountId"].integer() == localUser)
	val db = env.db
	val now = env.now()

	if (action == "todoistUndo") {
		val batch = str(b["batch"], 100)
		val receipt = db.one("SELECT * FROM todoistUndo WHERE batch=? AND u=? AND expires>?", batch, localUser, now)
			?: throw ApiError(409, "Undo expired")
		val ids = (json.parseToJsonElement(receipt.getValue("projects") as String) as JsonArray).map { checkNotNull(it.integer()) }
		checkRequest(snapshot(db, ids) == receipt["snapshot"], "Import changed", 409)
		for (id in ids) {
			checkRequest(db.one("SELECT 1 FROM projects WHERE id=? AND owner=?", id, localUser) != null, "Import changed", 409)
			db.run("DELETE FROM tasks WHERE p=?", id)
			db.run("DELETE FROM sections WHERE p=?", id)
			db.run("DELETE FROM projects WHERE id=?", id)
		}
		db.run("DELETE FROM todoistUndo WHERE batch=?", batch)
		return JsonObject(emptyMap())
	}

	val files = b["files"] as? JsonArray ?: throw ApiError(400, "Invalid Todoist export")
	val projects = parseProjects(files, now)
	fun existing(project: ExportProject) =
		db.one("SELECT id FROM projects WHERE owner=? AND todoistKey=?", localUser, project.key) != null
	if (action == "todoistPreview") return buildJsonObject {
		put("projects", JsonArray(projects.map { it.toJson(preview = true, duplicate = existing(it)) }))
	}

	val selected = b["selected"] as? JsonArray ?: throw ApiError(400, "Invalid request")
	checkRequest(selected.size in 1..projects.size)
	val batch = randomBatch()
	val zone = if (b["zone"].truthy()) b["zone"].string() ?: throw ApiError(400, "Invalid request") else "UTC"
	checkRequest(zone.length <= 80)
	val offset = offsetMillis(zone)
	val timeZone = if (offset != null) TimeZone.UTC else try {
		recurrenceZone(zone)
	} catch (_: IllegalArgumentException) {
		throw ApiError(400, "Invalid request")
	}
	val imported = linkedMapOf<Long, Int>()
	for (value in selected) {
		val choice = value as? JsonObject
		val project = projects.find { it.key == choice?.get("key").string() }
			?.takeUnless(::existing) ?: throw ApiError(409, "Already imported")
		val name = str(choice?.get("name"), 100)
		checkRequest(
			db.one("SELECT id FROM projects WHERE owner=? AND name=? COLLATE NOCASE", localUser, name) == null,
			"Project name taken",
		)
		val p = db.run(
			"INSERT INTO projects(name,owner,todoistKey,importNotes) VALUES(?,?,?,?)",
			name, localUser, project.key, project.comments.joinToString("\n\n").take(50000),
		).lastInsertRowid
		for (section in project.sections) db.run("INSERT OR IGNORE INTO sections VALUES(?,?)", p, section)
		val ids = mutableListOf<Long>()
		val dates = choice?.get("dates")
		val people = choice?.get("people")
		for ((index, task) in project.tasks.withIndex()) {
			val mapping = if (task.person < 0) null else when (people) {
				is JsonArray -> people.getOrNull(task.person)
				is JsonObject -> people[task.person.toString()]
				is JsonPrimitive -> people.string()?.getOrNull(task.person)?.let { JsonPrimitive(it.toString()) }
				else -> null
			}
			val person = if (mapping.truthy()) mapping.string() else ""
			checkRequest(person == "" || person == "me" || person == "guest" && choice?.get("guest").truthy())
			// A shared project imports privately. Keep a dropped partner's name in the notes.
			val assigned = if (person == "me") localUser else 0L
			if (task.person >= 0 && assigned == 0L) {
				task.notes.add("Todoist · " + project.people[task.person].substringBefore(" ("))
			}
			val timing = task.timing
			val chosen = when (dates) {
				is JsonObject -> dates[index.toString()]
				is JsonArray -> dates.getOrNull(index)
				else -> null
			}
			val due = timing.due.ifEmpty {
				if (timing.raw != null && chosen.truthy()) chosen.string() ?: throw ApiError(400, "Invalid request") else ""
			}
			checkRequest(due.isEmpty() || isDay(due))
			val repeat = if (due.isEmpty()) "" else timing.repeat.orEmpty()
			val time = timing.time.orEmpty()
			val timed = due.isNotEmpty() && time.isNotEmpty()
			val alarm = if (timed) localAlarmMillis("${due}T$time", timeZone) - (offset ?: 0L) else 0L
			val past = timed && alarm <= now
			if (past && repeat.isEmpty()) task.notes.add("Todoist · $time")
			timing.raw?.let { task.notes.add("Todoist · $it") }
			val notes = task.notes.joinToString("\n\n")
			checkRequest(notes.length <= 4000, "Notes exceed 4000 characters")
			val id = db.run(
				"INSERT INTO tasks(title,notes,p,u,due,alarm,sent,priority,assigned,parent,section,labels,repeat,interval,fromDone,until,anchor,zone) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
				task.title, notes, p, localUser, due, if (past && repeat.isEmpty()) 0L else alarm, past,
				task.priority, assigned, task.parent?.let(ids::get) ?: 0L, task.section, task.labels, repeat,
				timing.interval ?: 1, timing.fromDone == true, if (repeat.isNotEmpty()) timing.until.orEmpty() else "",
				due.takeLast(2).toIntOrNull() ?: 1, zone,
			).lastInsertRowid
			ids.add(id)
			db.run("INSERT INTO positions VALUES(?,?,?)", localUser, id, index)
		}
		imported[p] = ids.size
	}
	val ids = imported.keys.toList()
	db.run("DELETE FROM todoistUndo WHERE expires<=?", now)
	db.run(
		"INSERT INTO todoistUndo VALUES(?,?,?,?,?)", batch, localUser, now + 900000,
		JsonArray(ids.map(::JsonPrimitive)).toString(), snapshot(db, ids),
	)
	return buildJsonObject {
		put("imported", JsonArray(imported.map { (id, count) -> buildJsonObject { put("id", id); put("count", count) } }))
		put("batch", batch)
	}
}
