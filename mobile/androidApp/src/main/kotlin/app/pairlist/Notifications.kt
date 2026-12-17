package app.pairlist

import android.annotation.SuppressLint
import android.app.*
import android.content.*
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Bundle
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import app.pairlist.shared.Notice
import app.pairlist.shared.State
import app.pairlist.shared.Task
import java.time.*
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first

// The notifications look, read and act like those of Todoist.

private const val completeAction = "app.pairlist.COMPLETE"
private const val snoozeAction = "app.pairlist.SNOOZE"
internal const val snoozedAction = "app.pairlist.SNOOZED"

private class Span(val millis: Long, val one: String, val many: String, val en: String)
private val spans = listOf(
	Span(365 * 86_400_000L, "Jahr", "Jahren", "year"), Span(30 * 86_400_000L, "Monat", "Monaten", "month"),
	Span(7 * 86_400_000L, "Woche", "Wochen", "week"), Span(86_400_000L, "Tag", "Tagen", "day"),
	Span(3_600_000L, "Stunde", "Stunden", "hour"), Span(60_000L, "Minute", "Minuten", "minute"), Span(1000L, "Sekunde", "Sekunden", "second"),
)

// The largest unit that fits, where 58 minutes and a bit already count as an hour.
private fun spanText(millis: Long, de: Boolean): String {
	val span = spans.find { millis + it.millis * 3 / 100 >= it.millis } ?: spans.last()
	val n = (millis + span.millis * 3 / 100) / span.millis
	return "$n " + if (de) (if (n == 1L) span.one else span.many) else span.en + if (n == 1L) "" else "s"
}

// A reminder on the due day is the time the task is due.
internal fun dueAt(task: Task, zone: ZoneId): ZonedDateTime? =
	if (task.alarm == 0L) null else Instant.ofEpochMilli(task.alarm).atZone(zone).takeIf { it.toLocalDate().toString() == task.due }

internal fun dueText(task: Task, now: ZonedDateTime, locale: Locale): String {
	val de = locale.language == "de"
	val day = runCatching { LocalDate.parse(task.due) }.getOrNull() ?: return if (de) "Tippe, um diese Aufgabe zu öffnen" else "Tap to open this task"
	val left = dueAt(task, now.zone)?.let { it.toInstant().toEpochMilli() - now.toInstant().toEpochMilli() }
	if (left != null && left !in 86_400_000L until 7 * 86_400_000L) {
		if (abs(left) <= 20_000) return if (de) "Deine Aufgabe ist jetzt fällig" else "Your task is due now"
		val span = spanText(abs(left), de)
		return if (left > 0) (if (de) "Deine Aufgabe wird in $span fällig" else "Your task is due in $span")
			else if (de) "Deine Aufgabe war vor $span fällig" else "Your task was due $span ago"
	}
	val days = ChronoUnit.DAYS.between(now.toLocalDate(), day)
	if (days == 0L) return if (de) "Deine Aufgabe ist heute fällig" else "Your task is due today"
	if (days == 1L) return if (de) "Deine Aufgabe ist morgen fällig" else "Your task is due tomorrow"
	val name = when {
		days == -1L -> if (de) "gestern" else "yesterday"
		days < 0 -> if (de) "vor ${-days} Tagen" else "${-days} days ago"
		days < 7 -> day.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, locale)
		else -> if (de) "in $days Tagen" else "in $days days"
	}
	return if (de) "Fälligkeit deiner Aufgabe: $name" else if (days < 0) "Your task was due $name" else "Your task is due $name"
}

// A new date takes the time along, so the task reminds again. Without a date there is neither time nor repetition.
internal fun scheduled(task: Task, day: String, now: ZonedDateTime): Task {
	if (day == task.due) return task
	if (day.isEmpty()) return task.copy(due = "", alarm = if (dueAt(task, now.zone) == null) task.alarm else 0, repeat = "", until = "")
	val at = dueAt(task, now.zone)?.let { LocalDate.parse(day).atTime(it.toLocalTime()).atZone(now.zone) } ?: return task.copy(due = day)
	// A reminder in the past would go off at once.
	return task.copy(due = day, alarm = if (at > now) at.toInstant().toEpochMilli() else 0)
}

private fun remindable(task: Task, state: State) = task.done == 0 && task.assigned in setOf(0L, state.me.id)

// The occurrence a notification was about. Its buttons must not touch the next one.
private fun stamp(task: Task) = "${task.alarm} ${task.due}"

private fun State.reminded(id: Long, stamp: String?) = tasks.find { it.id == id && remindable(it, this) && stamp(it) == stamp }

internal fun missed(state: State, planned: Set<String>, now: Long): List<Task> =
	state.tasks.filter { it.id.toString() in planned && remindable(it, state) && it.alarm in 1..now }

@SuppressLint("MissingPermission")
private fun post(context: Context, channel: NotificationChannel, id: Long, title: String, text: String, style: Notification.BigTextStyle,
	open: PendingIntent, more: Notification.Builder.() -> Unit = {}): Boolean {
	val manager = context.getSystemService(NotificationManager::class.java)
	if (!manager.areNotificationsEnabled()) return false
	manager.createNotificationChannel(channel)
	if (manager.getNotificationChannel(channel.id).importance == NotificationManager.IMPORTANCE_NONE) return false
	val message = Notification.Builder(context, channel.id)
		.setSmallIcon(R.drawable.ic_notification)
		.setColor(context.getColor(R.color.ic_launcher_background))
		.setContentTitle(title)
		.setContentText(text)
		.setStyle(style.bigText(text))
		.setCategory(Notification.CATEGORY_REMINDER)
		.setVisibility(Notification.VISIBILITY_PRIVATE)
		.setContentIntent(open)
		.setAutoCancel(true)
		.apply(more)
		.build()
	return try {
		manager.notify("task", id.toInt(), message)
		true
	} catch (_: SecurityException) {
		false
	}
}

private fun openTask(context: Context, id: Long): PendingIntent = PendingIntent.getActivity(
	context, id.toInt(), Intent(Intent.ACTION_VIEW, Uri.parse(launchUri(Launch.OpenTask(id))), context, MainActivity::class.java)
		.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE,
)

private fun reminders(words: Context) = NotificationChannel("tasks", words.getString(R.string.reminders), NotificationManager.IMPORTANCE_HIGH)
	.apply { description = words.getString(R.string.reminders_description) }

// From the old app's alarms, before there is a snapshot.
internal fun remindByTitle(context: Context, id: Long, title: String): Boolean {
	val words = ContextCompat.getContextForLanguage(context)
	return post(context, reminders(words), id, title, words.getString(R.string.tap_to_open), Notification.BigTextStyle(), openApp(context))
}

// [place] replaces the due text of a reminder at a place.
internal fun remind(context: Context, state: State, task: Task, place: String? = null, missed: Boolean = false): Boolean {
	val words = ContextCompat.getContextForLanguage(context)
	val extras = Bundle().apply { putLong("id", task.id); putString("stamp", stamp(task)) }
	val answer = { action: String ->
		PendingIntent.getBroadcast(context, task.id.toInt(), Intent(context, ReminderAction::class.java).setAction(action).putExtras(extras),
			PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
	}
	val schedule = PendingIntent.getActivity(context, task.id.toInt(), Intent(context, ScheduleTask::class.java).putExtras(extras)
		.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
	fun button(icon: Int, name: Int, intent: PendingIntent) = Notification.Action.Builder(Icon.createWithResource(context, icon), words.getString(name), intent).build()
	return post(context, reminders(words), task.id, task.title, place ?: dueText(task, ZonedDateTime.now(), words.resources.configuration.locales[0]),
		Notification.BigTextStyle()
			.setBigContentTitle(if (missed) words.getString(R.string.missed) + "  " + task.title else task.title)
			.setSummaryText(state.projects.find { it.id == task.p }?.name ?: words.getString(R.string.inbox)),
		openTask(context, task.id)) {
		addExtras(extras)
		addAction(button(R.drawable.ic_check, R.string.complete, answer(completeAction)))
		addAction(button(R.drawable.ic_calendar, R.string.schedule, schedule))
		addAction(button(R.drawable.ic_alarm_clock, R.string.snooze, answer(snoozeAction)))
	}
}

internal fun tellAssigned(context: Context, state: State, notice: Notice): Boolean {
	val words = ContextCompat.getContextForLanguage(context)
	val p = state.tasks.find { it.id == notice.task }?.p
	val channel = NotificationChannel("shared", words.getString(R.string.sharing), NotificationManager.IMPORTANCE_DEFAULT)
		.apply { description = words.getString(R.string.sharing_description) }
	return post(context, channel, -notice.id, words.getString(R.string.assigned_in, notice.actor, state.projects.find { it.id == p }?.name.orEmpty()),
		notice.title, Notification.BigTextStyle(), openTask(context, notice.task))
}

internal fun dismiss(context: Context, id: Long) = context.getSystemService(NotificationManager::class.java).cancel("task", id.toInt())

// Done, moved or deleted elsewhere: the reminder has nothing left to say.
internal fun dismissStale(context: Context, state: State) {
	for (shown in context.getSystemService(NotificationManager::class.java).activeNotifications) {
		val extras = shown.notification.extras
		val stamp = extras.getString("stamp") ?: continue
		val id = extras.getLong("id")
		// A task made offline gets its real id with the sync, under which nothing is shown yet.
		if (shown.tag == "task" && id > 0 && state.reminded(id, stamp) == null) dismiss(context, id)
	}
}

internal val snoozedKey = stringSetPreferencesKey("snoozed")

// Only on this device, like in Todoist: the reminder of the task stays as it is.
internal data class Snoozed(val id: Long, val at: Long, val stamp: String) {
	override fun toString() = "$id $at $stamp"

	companion object {
		fun parse(text: String): Snoozed? {
			val parts = text.split(" ", limit = 3)
			return Snoozed(parts[0].toLongOrNull() ?: return null, parts.getOrNull(1)?.toLongOrNull() ?: return null, parts.getOrNull(2) ?: return null)
		}
	}
}

private suspend fun snoozed(context: Context) = context.preferences.data.first()[snoozedKey].orEmpty().mapNotNull(Snoozed::parse)

private suspend fun forgetSnoozed(context: Context, id: Long) = context.preferences.edit {
	it[snoozedKey] = it[snoozedKey].orEmpty().filter { text -> Snoozed.parse(text)?.id != id }.toSet()
}

private fun ring(context: Context, item: Snoozed) = context.getSystemService(AlarmManager::class.java).ring(item.at, PendingIntent.getBroadcast(
	context, item.id.toInt(), Intent(context, Reminder::class.java).setAction(snoozedAction).putExtra("id", item.id),
	PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
))

// A restart drops the alarms. One that should have rung meanwhile rings right away.
internal suspend fun restoreSnoozed(context: Context) = snoozed(context).forEach { ring(context, it) }

internal suspend fun wakeSnoozed(context: Context, id: Long) {
	val item = snoozed(context).find { it.id == id } ?: return
	forgetSnoozed(context, id)
	val state = Repo.state.value ?: return
	state.reminded(id, item.stamp)?.let { remind(context, state, it) }
}

// "Complete" and "Snooze" on a reminder.
class ReminderAction : BroadcastReceiver() {
	override fun onReceive(context: Context, intent: Intent) {
		val id = intent.getLongExtra("id", 0)
		val stamp = intent.getStringExtra("stamp")
		dismiss(context, id)
		val pending = goAsync()
		background.launch {
			try {
				val work = background.launch {
					Repo.init(context)
					val state = Repo.state.value ?: return@launch
					val task = state.reminded(id, stamp) ?: return@launch
					if (intent.action == snoozeAction) {
						val item = Snoozed(id, System.currentTimeMillis() + Repo.settings.value.snooze * 60_000L, stamp.orEmpty())
						forgetSnoozed(context, id)
						context.preferences.edit { it[snoozedKey] = it[snoozedKey].orEmpty() + item.toString() }
						ring(context, item)
					} else if (intent.action == completeAction) {
						try {
							toggleTask(task, Repo.settings.value.server, state.me.id)
						} catch (e: CancellationException) {
							throw e
						} catch (e: Exception) {
							Log.w("Pairlist", "Not completed: " + e.message)
							// Still open, so the reminder comes back.
							remind(context, state, task)
							return@launch
						}
						if (!Repo.status.value.offline) Repo.refresh()
					}
				}
				// Android allows a receiver about ten seconds. The change is queued by then, so a later sync can send it.
				if (withTimeoutOrNull(8_000) { work.join() } == null) syncSoon(context)
			} finally {
				pending.finish()
			}
		}
	}
}
