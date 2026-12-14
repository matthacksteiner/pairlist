package app.pairlist

import app.pairlist.shared.*
import kotlinx.datetime.LocalDate

// Lists a widget can show, in sidebar order.
private val fixed = listOf("inbox" to View.Inbox, "today" to View.Today, "upcoming" to View.Upcoming, "favorites" to View.Favorites)

fun widgetKey(view: View): String =
	if (view is View.ProjectView) "project:${view.id}" else fixed.first { it.second == view }.first

fun widgetView(key: String?, state: State?): View {
	fixed.find { it.first == key }?.let { return it.second }
	val id = key?.removePrefix("project:")?.takeIf { it != key }?.toLongOrNull() ?: return View.Today
	return if (state?.projects?.any { it.id == id } == true) View.ProjectView(id) else View.Today
}

// Project ids are per server and account, so a stored project remembers whose it is.
// Fixed views belong to no account and can be chosen signed out.
fun storedKey(server: String, me: Long, view: View) =
	if (view is View.ProjectView) "$server $me ${widgetKey(view)}" else widgetKey(view)

fun storedView(stored: String?, server: String, state: State?): View {
	val parts = stored?.split(" ") ?: return View.Today
	if (parts.size == 1) return widgetView(parts[0].takeUnless { it.startsWith("project:") }, state)
	if (parts.size != 3 || parts[0] != server || parts[1] != state?.me?.id?.toString()) return View.Today
	return widgetView(parts[2], state)
}

fun widgetTasks(state: State, view: View, today: LocalDate): List<Task> =
	sorted(visible(state, view, today, today, Filter(), ""), view is View.Inbox || view is View.ProjectView)

fun widgetChoices(state: State?): List<View> =
	fixed.map { it.second } + state?.projects.orEmpty().map { View.ProjectView(it.id) }
