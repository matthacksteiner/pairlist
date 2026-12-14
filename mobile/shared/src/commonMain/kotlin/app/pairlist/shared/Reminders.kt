package app.pairlist.shared

data class Reminder(val id: Long, val title: String, val alarm: Long, val notice: Boolean)

// public/app.js native.sync payload
fun reminders(state: State, now: Long): List<Reminder> =
	state.tasks
		.filter { it.done == 0 && it.alarm > now && (it.assigned == 0L || it.assigned == state.me.id) }
		.map { Reminder(it.id, it.title, it.alarm, false) } +
		state.notices.map { Reminder(-it.id, it.actor + " → " + it.title, 0, true) }
