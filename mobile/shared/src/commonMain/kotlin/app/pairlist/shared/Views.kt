package app.pairlist.shared

import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

sealed interface View {
	data object Inbox : View
	data object Today : View
	data object Upcoming : View
	data object Calendar : View
	data object Filters : View
	data object Search : View
	data object Activity : View
	data object Browse : View
	data object Projects : View
	data class ProjectView(val id: Long) : View
}

/** scope: null = all, 0 = inbox. person: "", "me", "other", "none". due: "", "overdue", "none". */
data class Filter(
	val scope: Long? = null,
	val priority: Int? = null,
	val person: String = "",
	val tag: String = "",
	val due: String = "",
)

data class Node(val task: Task, val children: List<Node>)

data class Progress(val done: Int, val open: Int)

private fun projectName(state: State, p: Long) =
	state.projects.find { it.id == p }?.name ?: "Inbox"

// public/extras.js filterTask
private fun filterTask(t: Task, me: Long, today: String, f: Filter): Boolean =
	(f.priority == null || t.priority == f.priority) &&
		(f.person.isEmpty() ||
			when (f.person) {
				"me" -> t.assigned == me
				"other" -> t.assigned != 0L && t.assigned != me
				else -> t.assigned == 0L
			}) &&
		(f.tag.isEmpty() || t.labels.split(" ").contains(f.tag)) &&
		(f.scope == null || t.p == f.scope) &&
		(f.due.isEmpty() ||
			if (f.due == "overdue") t.due.isNotEmpty() && t.due < today else t.due.isEmpty())

// public/app.js matches
private fun matches(
	state: State,
	t: Task,
	view: View,
	today: String,
	date: String,
	filter: Filter,
	query: String,
): Boolean {
	if (view is View.Search) {
		return listOf(t.title, t.notes, t.section, t.labels, projectName(state, t.p), cardOf(t)?.let { it.url + " " + it.by + " " + it.text }.orEmpty())
			.joinToString(" ").lowercase().contains(query.lowercase())
	}
	if (t.done != 0) return false
	return when (view) {
		is View.Calendar -> t.due == date
		is View.Filters -> filterTask(t, state.me.id, today, filter)
		is View.Today -> t.due.isNotEmpty() && t.due <= today
		// JS compares strings, so "" >= today is false: undated tasks drop out.
		is View.Upcoming -> t.due >= today
		is View.Inbox -> t.p == 0L
		is View.ProjectView -> t.p == view.id
		else -> false
	}
}

// [withDone] adds the completed tasks of the project or the inbox, and in Today those completed today.
fun visible(
	state: State,
	view: View,
	today: LocalDate,
	date: LocalDate,
	filter: Filter,
	query: String,
	withDone: Boolean = false,
	zone: TimeZone = TimeZone.currentSystemDefault(),
): List<Task> {
	val t = today.toString()
	val d = date.toString()
	val here = projectOf(view)
	fun finished(x: Task) = x.done != 0 &&
		if (view is View.Today) Instant.fromEpochMilliseconds(x.doneAt).toLocalDateTime(zone).date == today else x.p == here
	return state.tasks.filter { matches(state, it, view, t, d, filter, query) || (withDone && finished(it)) }
}

/** Whether the view lists [task], which [state] may not have yet. */
fun shows(state: State, task: Task, view: View, today: LocalDate, date: LocalDate, filter: Filter, query: String): Boolean =
	matches(state, task, view, today.toString(), date.toString(), filter, query)

/** The project a view shows, 0 for the inbox and null for every other view. */
fun projectOf(view: View): Long? = if (view is View.Inbox) 0 else (view as? View.ProjectView)?.id

// public/app.js sort; pos only counts in sortable views (Inbox, projects).
fun sorted(tasks: List<Task>, manual: Boolean): List<Task> =
	tasks.sortedWith(
		compareBy<Task> { it.done }
			.thenByDescending { if (it.done != 0) it.doneAt else 0 }
			.thenBy { if (manual) (it.pos ?: Int.MAX_VALUE) else 0 }
			.thenBy { it.due.ifEmpty { "z" } }
			.thenBy { it.priority },
	)

/**
 * How many of these subtasks are done, as "1/3". Empty without any. The finished dates of one that repeats
 * do not count, they would only ever add up. Like progress in public/app.js.
 */
fun progress(subtasks: List<Task>): String {
	val own = subtasks.filter { it.past == 0 }
	return if (own.isEmpty()) "" else "${own.count { it.done != 0 }}/${own.size}"
}

// public/app.js renderRows: a parent outside the list puts the task on root level, and an open task never hangs below a completed one.
fun tree(tasks: List<Task>): List<Node> {
	val byId = tasks.associateBy { it.id }
	val groups = LinkedHashMap<Long, MutableList<Task>>()
	for (t in tasks) {
		val above = byId[t.parent]
		val parent = if (above != null && (t.done != 0 || above.done == 0)) t.parent else 0L
		groups.getOrPut(parent) { mutableListOf() }.add(t)
	}
	fun node(t: Task): Node = Node(t, groups[t.id].orEmpty().map(::node))
	return groups[0L].orEmpty().map(::node)
}

/** "" = without section, then one entry per section of the project in state order. */
fun grouped(
	state: State,
	projectId: Long,
	nodes: List<Node>,
): List<Pair<String, List<Node>>> =
	listOf("" to nodes.filter { it.task.section.isEmpty() }) +
		state.sections.filter { it.p == projectId }
			.map { s -> s.name to nodes.filter { it.task.section == s.name } }

fun count(state: State, view: View, today: LocalDate, date: LocalDate = today): Int =
	when (view) {
		is View.Activity, is View.Browse, is View.Projects, is View.Filters, is View.Search -> 0
		else -> visible(state, view, today, date, Filter(), "").size
	}

// public/motion.js todayProgress, fed like app.js: reopened tasks count as open.
fun todayProgress(state: State, today: LocalDate, zone: TimeZone): Progress {
	val open = visible(state, View.Today, today, today, Filter(), "")
	val openIds = open.map { it.id }.toSet()
	// The latest completion or reopening of a task today decides.
	val finished = state.history
		.filter { it.task !in openIds && it.action in listOf("complete", "repeat", "reopen") }
		.filter { Instant.fromEpochMilliseconds(it.created).toLocalDateTime(zone).date == today }
		.groupBy { it.task }
		.count { (_, events) -> events.maxBy { it.id }.action != "reopen" }
	return Progress(finished, open.size)
}
