package app.pairlist

import app.pairlist.shared.Task
import app.pairlist.shared.View
import kotlinx.datetime.LocalDate

// Where a widget tap lands in the app. PairActivity is exported, so anything else is ignored.
sealed interface Launch {
	data class OpenTask(val id: Long) : Launch
	data class NewTask(val key: String) : Launch
	data class OpenView(val key: String) : Launch
	// The app shortcut: a new task in the inbox, recording right away.
	data object Speak : Launch
}

private const val scheme = "pairlist://"
private val fixedKeys = setOf("inbox", "today", "upcoming")

private fun positive(value: String) = value.takeIf { it.all(Char::isDigit) }?.toLongOrNull()?.takeIf { it > 0 }

private fun validKey(key: String) = key in fixedKeys || key.startsWith("project:") && positive(key.removePrefix("project:")) != null

fun parseLaunch(uri: String?): Launch? {
	val parts = uri?.takeIf { it.startsWith(scheme) }?.removePrefix(scheme)?.split("/") ?: return null
	if (parts.size != 2) return null
	val (kind, value) = parts
	return when (kind) {
		"task" -> positive(value)?.let { Launch.OpenTask(it) }
		"new" -> value.takeIf(::validKey)?.let { Launch.NewTask(it) }
		"view" -> value.takeIf(::validKey)?.let { Launch.OpenView(it) }
		"speak" -> if (value == "inbox") Launch.Speak else null
		else -> null
	}
}

fun launchUri(launch: Launch) = scheme + when (launch) {
	is Launch.OpenTask -> "task/${launch.id}"
	is Launch.NewTask -> "new/${launch.key}"
	is Launch.OpenView -> "view/${launch.key}"
	Launch.Speak -> "speak/inbox"
}

fun newTaskFor(view: View, today: LocalDate) = Task(
	id = 0,
	p = (view as? View.ProjectView)?.id ?: 0,
	due = if (view is View.Today || view is View.Upcoming) today.toString() else "",
)
