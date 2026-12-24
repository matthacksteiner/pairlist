package app.pairlist.shared

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject

val json = Json {
	ignoreUnknownKeys = true
	coerceInputValues = true
	encodeDefaults = true
}

@Serializable
// [theme] is empty until the account picks one, and null from a server that does not store it yet.
data class Me(val id: Long, val name: String, val theme: String? = null)

@Serializable
// kind is "assigned" or "done": someone assigned me the task, or completed one that I created or was assigned.
data class Notice(val id: Long, val task: Long, val actor: String = "", val title: String = "", val kind: String = "assigned")

@Serializable
data class Project(
	val id: Long,
	val name: String,
	val owner: Long = 0,
	val partner: Long? = null,
	val todoistKey: String? = null,
	val importNotes: String? = null,
	val creator: String = "",
	val guest: String? = null,
	val favorite: Int = 0,
	/** The project above this one, 0 at the top level. Personal, like the order. */
	val parent: Long = 0,
	/** Everyone besides the owner who shares the project, in the order they joined. */
	val members: List<Member> = emptyList(),
)

@Serializable
data class Member(val id: Long, val name: String)

/** The owner first, then the members. A snapshot saved before projects had members knows the one partner only. */
fun Project.people(): List<Member> =
	listOf(Member(owner, creator)) + members.ifEmpty { listOfNotNull(partner?.let { Member(it, guest.orEmpty()) }) }

val Project.shared: Boolean get() = people().size > 1

/**
 * The people from the user's projects to offer for the name being typed in a comma-separated list:
 * not the user, not a name already in the list. Names starting with what is typed come first.
 */
fun memberSuggestions(projects: List<Project>, me: Long, typed: String): List<String> {
	val parts = typed.split(",")
	val query = parts.last().trim().lowercase()
	val listed = parts.dropLast(1).map { it.trim().lowercase() }.toSet()
	return projects.flatMap { it.people() }.filter { it.id != me && it.name.isNotBlank() }
		.associateBy { it.name.lowercase() }.filterKeys { it !in listed && it != query && query in it }
		.entries.sortedWith(compareBy({ !it.key.startsWith(query) }, { it.key })).map { it.value.name }
}

/** The list with the name being typed replaced by [name]. */
fun pickMember(typed: String, name: String): String =
	(typed.split(",").dropLast(1).map { it.trim() }.filter { it.isNotEmpty() } + name).joinToString(", ")

@Serializable
data class Section(val p: Long, val name: String)

// Defaults mirror a new task in public/offline.js and the server's column defaults.
@Serializable
data class Task(
	val id: Long,
	val title: String = "",
	val notes: String = "",
	val p: Long = 0,
	val u: Long = 0,
	val due: String = "",
	val alarm: Long = 0,
	val priority: Int = 4,
	val assigned: Long = 0,
	val done: Int = 0,
	val v: Long = 0,
	val repeat: String = "",
	val zone: String = "UTC",
	val anchor: Int = 1,
	val interval: Int = 1,
	val fromDone: Int = 0,
	val until: String = "",
	val parent: Long = 0,
	val section: String = "",
	val labels: String = "",
	val place: String = "",
	val card: String = "",
	val pos: Int? = null,
	val commentCount: Int = 0,
	val fileCount: Int = 0,
	// When it was completed, 0 while it is open or if unknown.
	val doneAt: Long = 0,
	// 1 for the copy that a repeating task leaves behind for each finished date.
	val past: Int = 0,
)

@Serializable
data class History(
	val id: Long,
	val u: Long = 0,
	val p: Long = 0,
	val actor: String = "",
	val action: String = "",
	val task: Long = 0,
	val title: String = "",
	val created: Long = 0,
)

@Serializable
data class State(
	val me: Me,
	val pushEnabled: Boolean = false,
	val notices: List<Notice> = emptyList(),
	val projects: List<Project> = emptyList(),
	val sections: List<Section> = emptyList(),
	val tasks: List<Task> = emptyList(),
	val history: List<History> = emptyList(),
	/** The server can turn speech into tasks. */
	val voice: Boolean = false,
	/** The server keeps the card of a link. */
	val cards: Boolean = false,
	/** What the server offers, compared with what an update needs. A server that does not say counts as 1. */
	val protocol: Int = 1,
)

@Serializable
data class Comment(
	val id: Long,
	val task: Long = 0,
	val u: Long = 0,
	val body: String = "",
	val created: Long = 0,
	val author: String = "",
)

@Serializable
data class FileInfo(
	val id: Long,
	val u: Long = 0,
	val name: String = "",
	val created: Long = 0,
	val size: Long = 0,
	val author: String = "",
)

@Serializable
data class Details(
	val comments: List<Comment> = emptyList(),
	val files: List<FileInfo> = emptyList(),
)

fun Task.toJson(): JsonObject = json.encodeToJsonElement(this).jsonObject

fun JsonObject.toTask(): Task = json.decodeFromJsonElement(this)
