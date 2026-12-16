package app.pairlist

import androidx.core.content.ContextCompat
import android.annotation.SuppressLint
import android.app.*
import android.content.*
import android.os.Build
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import app.pairlist.shared.Reminder as Item
import app.pairlist.shared.reminders
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray

internal data class Plan(val cancel: List<Item>, val schedule: List<Item>)

internal fun planDiff(old: List<Item>, new: List<Item>) =
	Plan(old.filterNot { it.notice }, new.filterNot { it.notice })

internal fun unseenNotices(server: String, items: List<Item>, seen: Set<String>) =
	items.filter { it.notice && "notice:$server:${it.id}" !in seen }

// Drop seen keys of this server whose notice is gone, so the set cannot grow forever; add the newly shown ones.
internal fun markShown(server: String, items: List<Item>, seen: Set<String>, shown: Set<String>): Set<String> {
	val prefix = "notice:$server:"
	val live = items.filter { it.notice }.map { prefix + it.id }.toSet()
	return seen.filter { !it.startsWith(prefix) || it in live }.toSet() + shown
}

internal fun openApp(context: Context): PendingIntent = PendingIntent.getActivity(
	context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP),
	PendingIntent.FLAG_IMMUTABLE,
)

/** Alarm ids arrive as Long (this app) or Int (old Java app). */
internal fun extraId(value: Any?): Long = (value as? Number)?.toLong() ?: 0L

private const val alarmAction = "app.pairlist.ALARM"
private val alarmIds = stringSetPreferencesKey("alarmIds")
private val planMutex = Mutex()

private fun alarm(context: Context, id: Long): PendingIntent = PendingIntent.getBroadcast(
	context, id.toInt(), Intent(context, Reminder::class.java).setAction(alarmAction).putExtra("id", id),
	PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
)

// Same receiver class, action and request codes as the old app, including on upgrade.
private fun legacyIds(context: Context): Set<String> {
	val tasks = context.getSharedPreferences("pair", Context.MODE_PRIVATE).getString("tasks", "[]")
	val array = runCatching { JSONArray(tasks) }.getOrNull() ?: return emptySet()
	return (0 until array.length()).mapNotNull { array.optJSONObject(it)?.optLong("id")?.toString() }.toSet()
}

@SuppressLint("MissingPermission")
internal fun show(context: Context, id: Long, title: String, heading: String = "Pairlist"): Boolean {
	val manager = context.getSystemService(NotificationManager::class.java)
	if (!manager.areNotificationsEnabled()) return false
	manager.createNotificationChannel(NotificationChannel("tasks", ContextCompat.getContextForLanguage(context).getString(R.string.reminders), NotificationManager.IMPORTANCE_HIGH))
	if (manager.getNotificationChannel("tasks").importance == NotificationManager.IMPORTANCE_NONE) return false
	val message = Notification.Builder(context, "tasks")
		.setSmallIcon(R.drawable.ic_launcher_monochrome)
		.setContentTitle(heading)
		.setContentText(title)
		.setVisibility(Notification.VISIBILITY_PRIVATE)
		.setContentIntent(openApp(context))
		.setAutoCancel(true)
		.build()
	return try {
		manager.notify("task", id.toInt(), message)
		true
	} catch (_: SecurityException) {
		false
	}
}

private fun AlarmManager.schedule(context: Context, item: Item) {
	val pi = alarm(context, item.id)
	if (Build.VERSION.SDK_INT < 31 || canScheduleExactAlarms()) {
		try {
			setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, item.alarm, pi)
			return
		} catch (_: SecurityException) {
			// Permission may be revoked after the check.
		}
	}
	setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, item.alarm, pi)
}

internal suspend fun replan(context: Context) = planMutex.withLock {
	val prefs = Repo.settings.value
	val state = Repo.state.value
	// Signed in but no snapshot yet (e.g. first start after an upgrade while offline): keep what is planned.
	if (state == null && Repo.status.value.signedIn) return@withLock
	val previous = context.preferences.data.first()[alarmIds] ?: legacyIds(context)
	val old = previous.map { Item(it.toLong(), "", 0, false) }
	val next = state?.let { reminders(it, System.currentTimeMillis()) }.orEmpty()
	val plan = planDiff(old, next)
	val manager = context.getSystemService(AlarmManager::class.java)
	val ids = plan.schedule.map { it.id.toString() }.toSet()
	// Keep every request code recoverable even on a process kill mid-update.
	context.preferences.edit { it[alarmIds] = previous + ids }
	for (item in plan.cancel) manager.cancel(alarm(context, item.id))
	for (item in plan.schedule) manager.schedule(context, item)
	context.preferences.edit { it[alarmIds] = ids }
	watchPlaces(context, state)
	// The old app's task list has been consumed; drop it so it cannot be replanned later.
	context.getSharedPreferences("pair", Context.MODE_PRIVATE).edit().remove("tasks").apply()
	if (state == null) {
		val nm = context.getSystemService(NotificationManager::class.java)
		nm.activeNotifications.filter { it.tag == "task" }.forEach { nm.cancel("task", it.id) }
		return@withLock
	}
	val shown = mutableSetOf<String>()
	for (notice in unseenNotices(prefs.server, next, prefs.seenIds)) {
		if (Repo.state.value !== state) break
		if (show(context, notice.id, notice.title)) shown.add("notice:${prefs.server}:${notice.id}")
	}
	val seen = markShown(prefs.server, next, prefs.seenIds, shown)
	if (seen != prefs.seenIds) Repo.setSeenIds(seen)
}

class Reminder : BroadcastReceiver() {
	override fun onReceive(context: Context, intent: Intent) {
		if (intent.action != alarmAction) return
		val pending = goAsync()
		// The old Java app stored id as an Int extra, so getLongExtra would read 0.
		val id = extraId(intent.extras?.get("id"))
		val legacyTitle = intent.getStringExtra("title")?.takeIf { it.isNotEmpty() }
		background.launch {
			try {
				Repo.init(context)
				// Recheck the latest offline preview before posting a delivered alarm.
				val state = Repo.state.value
				val task = state?.tasks?.find { it.id == id }
				if (state == null || task == null) {
					// No snapshot yet (migrated session) or unknown task: behave like the old app.
					if (legacyTitle != null) show(context, id, legacyTitle)
					return@launch
				}
				if (task.done == 0 && task.assigned in setOf(0L, state.me.id) && task.alarm in 1..System.currentTimeMillis()) {
					show(context, id, task.title)
				}
			} finally {
				pending.finish()
			}
		}
	}
}
