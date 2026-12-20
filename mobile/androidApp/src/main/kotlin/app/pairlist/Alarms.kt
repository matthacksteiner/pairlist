package app.pairlist

import android.app.*
import android.content.*
import android.os.Build
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import app.pairlist.shared.Reminder as Item
import app.pairlist.shared.Task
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
	context, 0, Intent(context, PairActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP),
	PendingIntent.FLAG_IMMUTABLE,
)

/** Alarm ids arrive as Long (this app) or Int (old Java app). */
internal fun extraId(value: Any?): Long = (value as? Number)?.toLong() ?: 0L

// Some phones ring an exact alarm early: a OnePlus moves it about a minute ahead. A reminder that close counts as due.
private const val earlyMargin = 5 * 60_000L

internal fun ringsNow(task: Task, me: Long, now: Long) =
	task.done == 0 && task.assigned in setOf(0L, me) && task.alarm in 1..now + earlyMargin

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

// Phones may shift or batch exact alarms by minutes; an alarm clock rings on time. Android then shows the alarm icon.
internal fun AlarmManager.ring(context: Context, at: Long, pi: PendingIntent) {
	if (Build.VERSION.SDK_INT < 31 || canScheduleExactAlarms()) {
		try {
			setAlarmClock(AlarmManager.AlarmClockInfo(at, openApp(context)), pi)
			return
		} catch (_: SecurityException) {
			// Permission may be revoked after the check.
		}
	}
	setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
}

// [restarted] also shows what should have rung while the device was off.
internal suspend fun replan(context: Context, restarted: Boolean = false) = planMutex.withLock {
	val prefs = Repo.settings.value
	val state = Repo.state.value
	// Signed in but no snapshot yet (e.g. first start after an upgrade while offline): keep what is planned.
	if (state == null && Repo.status.value.signedIn) return@withLock
	val previous = context.preferences.data.first()[alarmIds] ?: legacyIds(context)
	val old = previous.map { Item(it.toLong(), "", 0, false) }
	val now = System.currentTimeMillis()
	val next = state?.let { reminders(it, now) }.orEmpty()
	// Due, but not rung yet: about to, or the device was off.
	val late = state?.let { missed(it, previous, now) }.orEmpty()
	val plan = planDiff(old, next)
	val manager = context.getSystemService(AlarmManager::class.java)
	val waiting = if (restarted) emptySet() else late.map { it.id }.toSet()
	val ids = (plan.schedule.map { it.id } + waiting).map { it.toString() }.toSet()
	// Keep every request code recoverable even on a process kill mid-update.
	context.preferences.edit { it[alarmIds] = previous + ids }
	for (item in plan.cancel) if (item.id !in waiting) manager.cancel(alarm(context, item.id))
	for (item in plan.schedule) manager.ring(context, item.alarm, alarm(context, item.id))
	context.preferences.edit { it[alarmIds] = ids }
	watchPlaces(context, state)
	// The old app's task list has been consumed; drop it so it cannot be replanned later.
	context.getSharedPreferences("pair", Context.MODE_PRIVATE).edit().remove("tasks").apply()
	if (state == null) {
		val nm = context.getSystemService(NotificationManager::class.java)
		nm.activeNotifications.filter { it.tag == "task" }.forEach { nm.cancel("task", it.id) }
		context.preferences.edit { it.remove(snoozedKey) }
		return@withLock
	}
	dismissStale(context, state)
	if (restarted) for (task in late) remind(context, state, task, missed = true)
	val shown = mutableSetOf<String>()
	for (notice in unseenNotices(prefs.server, next, prefs.seenIds)) {
		if (Repo.state.value !== state) break
		if (tellAssigned(context, state, state.notices.first { it.id == -notice.id })) shown.add("notice:${prefs.server}:${notice.id}")
	}
	val seen = markShown(prefs.server, next, prefs.seenIds, shown)
	if (seen != prefs.seenIds) Repo.setSeenIds(seen)
}

class Reminder : BroadcastReceiver() {
	override fun onReceive(context: Context, intent: Intent) {
		if (intent.action != alarmAction && intent.action != snoozedAction) return
		val pending = goAsync()
		// The old Java app stored id as an Int extra, so getLongExtra would read 0.
		val id = extraId(intent.extras?.get("id"))
		val legacyTitle = intent.getStringExtra("title")?.takeIf { it.isNotEmpty() }
		background.launch {
			try {
				Repo.init(context)
				if (intent.action == snoozedAction) return@launch wakeSnoozed(context, id)
				// Recheck the latest offline preview before posting a delivered alarm.
				val state = Repo.state.value
				val task = state?.tasks?.find { it.id == id }
				if (state == null || task == null) {
					// No snapshot yet (migrated session) or unknown task: behave like the old app.
					if (legacyTitle != null) remindByTitle(context, id, legacyTitle)
					return@launch
				}
				if (ringsNow(task, state.me.id, System.currentTimeMillis())) remind(context, state, task)
				// It rang, so a restart does not count it as missed.
				planMutex.withLock { context.preferences.edit { saved -> saved[alarmIds]?.let { saved[alarmIds] = it - id.toString() } } }
			} finally {
				pending.finish()
			}
		}
	}
}
