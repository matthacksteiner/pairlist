package app.pairlist

import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.glance.*
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.*
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.work.*
import androidx.glance.color.ColorProvider
import androidx.glance.layout.*
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.*
import app.pairlist.shared.*
import app.pairlist.ui.Theme
import app.pairlist.ui.Tokens
import app.pairlist.ui.datePattern
import app.pairlist.ui.formatDate
import app.pairlist.ui.priorityCircle
import app.pairlist.ui.theme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toKotlinLocalDate

internal val listKey = stringPreferencesKey("list")
// When a tap on the reload button started. A time instead of a flag, so a killed refresh stops spinning by itself.
private val refreshingKey = longPreferencesKey("refreshing")
private const val refreshTimeout = 30_000L

// The widget follows the system's day and night, not the appearance chosen in the app.
private class WidgetColors(theme: Theme) {
	val bg = ColorProvider(theme.light.bg, theme.dark.bg)
	val ink = ColorProvider(theme.light.ink, theme.dark.ink)
	val muted = ColorProvider(theme.light.muted, theme.dark.muted)
	val danger = ColorProvider(theme.light.danger, theme.dark.danger)
	val check = ColorProvider(theme.light.check, theme.dark.check)
	val p3 = ColorProvider(theme.light.p3, theme.dark.p3)
	val p2 = ColorProvider(Tokens.p2Light, Tokens.p2Dark)
}

private val idParam = ActionParameters.Key<Long>("id")
private val versionParam = ActionParameters.Key<Long>("v")
private val serverParam = ActionParameters.Key<String>("server")
private val meParam = ActionParameters.Key<Long>("me")

internal suspend fun updateWidget(context: Context) = PairWidget().updateAll(context)

// The add button only changes with the theme.
internal suspend fun updateWidgetTheme(context: Context) {
	updateWidget(context)
	AddGlance().updateAll(context)
}

internal fun openApp(context: Context, launch: Launch) = actionStartActivity(
	Intent(Intent.ACTION_VIEW, launchUri(launch).toUri()).setClass(context, PairActivity::class.java),
)

class Widget : GlanceAppWidgetReceiver() {
	override val glanceAppWidget = PairWidget()
}

class ToggleTask : ActionCallback {
	override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
		val id = parameters[idParam] ?: return
		val server = parameters[serverParam] ?: return
		val me = parameters[meParam] ?: return
		try {
			Repo.init(context)
			// Repo.write publishes the queued state, so the widget redraws without the row even offline.
			toggleTask(Task(id, v = parameters[versionParam] ?: 0), server, me) ?: return
			if (!Repo.status.value.offline) Repo.refresh()
		} catch (e: CancellationException) {
			throw e
		} catch (_: Exception) {
		}
	}
}

// Fetches the newest state now, for changes from other devices or people that the background sync has not brought yet.
// A tap may only run for a few seconds, so a worker does the fetch.
class RefreshWidget : ActionCallback {
	override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
		updateAppWidgetState(context, glanceId) { it[refreshingKey] = System.currentTimeMillis() }
		PairWidget().update(context, glanceId)
		WorkManager.getInstance(context).enqueueUniqueWork(
			"pairlist-reload", ExistingWorkPolicy.KEEP,
			OneTimeWorkRequestBuilder<ReloadWorker>().setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST).build(),
		)
	}
}

// Without a network constraint: offline, the fetch fails at once and the widget says so.
class ReloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
	override suspend fun doWork(): Result {
		try {
			Repo.init(applicationContext)
			Repo.refresh()
		} catch (e: CancellationException) {
			throw e
		} catch (_: Exception) {
		} finally {
			withContext(NonCancellable) {
				val manager = GlanceAppWidgetManager(applicationContext)
				for (id in manager.getGlanceIds(PairWidget::class.java)) updateAppWidgetState(applicationContext, id) { it.remove(refreshingKey) }
				updateWidget(applicationContext)
			}
		}
		return Result.success()
	}

	// Before Android 12 expedited work runs as a foreground service and needs a notification.
	override suspend fun getForegroundInfo(): ForegroundInfo {
		val title = applicationContext.getString(R.string.sync)
		applicationContext.getSystemService(NotificationManager::class.java)
			.createNotificationChannel(NotificationChannel("sync", title, NotificationManager.IMPORTANCE_MIN))
		return ForegroundInfo(2, Notification.Builder(applicationContext, "sync").setSmallIcon(R.drawable.ic_notification).setContentTitle(title).build())
	}
}

class PairWidget : GlanceAppWidget() {
	override val stateDefinition = PreferencesGlanceStateDefinition

	override suspend fun provideGlance(context: Context, id: GlanceId) {
		Repo.init(context)
		// Before Android 13 only activities follow the language chosen in the app.
		val inAppLanguage = ContextCompat.getContextForLanguage(context)
		provideContent {
			val state by Repo.state.collectAsState()
			val status by Repo.status.collectAsState()
			val settings by Repo.settings.collectAsState()
			val colors = WidgetColors(theme(settings.theme))
			val view = storedView(currentState(listKey), settings.server, state)
			val today = java.time.LocalDate.now().toKotlinLocalDate()
			val refreshing = System.currentTimeMillis() - (currentState(refreshingKey) ?: 0) < refreshTimeout
			// Only a server has newer data; the device alone has nothing to fetch.
			val reload = if (!status.signedIn || settings.local) null else refreshing
			val synced = if (reload == null) null else syncedText(inAppLanguage, status.fetched, status.offline)
			Column(GlanceModifier.fillMaxSize().appWidgetBackground().background(colors.bg).cornerRadius(Tokens.s16).padding(Tokens.s12)) {
				ListContent(inAppLanguage, colors, state, status.signedIn, settings.server, view, today, reload, synced, status.offline)
			}
		}
	}
}

// reload is null without a reload button, otherwise whether a reload is running.
@Composable
private fun ListContent(
	context: Context, colors: WidgetColors, state: State?, signedIn: Boolean, server: String, view: View, today: LocalDate,
	reload: Boolean?, synced: String?, offline: Boolean,
) {
	val tasks = state?.let { widgetTasks(it, view, today) }
	val title = when (view) {
		is View.ProjectView -> state?.projects?.find { it.id == view.id }?.name.orEmpty()
		View.Inbox -> context.getString(R.string.inbox)
		View.Upcoming -> context.getString(R.string.upcoming)
		else -> context.getString(R.string.today)
	}
	val key = widgetKey(view)
	Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
		Row(GlanceModifier.defaultWeight().clickable(openApp(context, Launch.OpenView(key))), verticalAlignment = Alignment.CenterVertically) {
			Text(title, style = TextStyle(color = colors.ink, fontWeight = FontWeight.Bold, fontSize = 18.sp), maxLines = 1)
			if (!tasks.isNullOrEmpty()) {
				Spacer(GlanceModifier.width(Tokens.s8))
				Text(tasks.size.toString(), style = TextStyle(color = colors.muted, fontSize = 14.sp))
			}
		}
		// The spinner stays tappable, so a reload that never reported back can be started again.
		if (reload != null) Box(GlanceModifier.size(40.dp).clickable(actionRunCallback<RefreshWidget>()), contentAlignment = Alignment.Center) {
			if (reload) CircularProgressIndicator(GlanceModifier.size(20.dp), color = colors.muted)
			else Image(ImageProvider(R.drawable.ic_refresh_cw), context.getString(R.string.sync), GlanceModifier.size(20.dp), colorFilter = ColorFilter.tint(colors.muted))
		}
		Box(GlanceModifier.size(40.dp).clickable(openApp(context, Launch.NewTask(key))), contentAlignment = Alignment.Center) {
			Image(ImageProvider(R.drawable.ic_plus), context.getString(R.string.add_task), GlanceModifier.size(24.dp), colorFilter = ColorFilter.tint(colors.ink))
		}
	}
	if (synced != null) Text(synced, style = TextStyle(color = if (offline) colors.danger else colors.muted, fontSize = 12.sp), maxLines = 1)
	Spacer(GlanceModifier.height(Tokens.s4))
	when {
		// Signed in but no snapshot yet: show nothing instead of a false "Sign in".
		state == null && signedIn -> {}
		state == null || !signedIn -> Message(colors, context.getString(R.string.sign_in), openApp(context, Launch.OpenView(key)))
		tasks.isNullOrEmpty() -> Message(colors, context.getString(R.string.all_done), openApp(context, Launch.OpenView(key)))
		else -> LazyColumn(GlanceModifier.fillMaxSize()) {
			items(tasks, itemId = { it.id }) { TaskLine(context, colors, it, server, state.me.id, today) }
		}
	}
}

// With the date even today: the widget is drawn only on changes, so a bare time could still be showing tomorrow.
// A snapshot saved before the time was kept has none yet; it shows nothing until the first fetch, or only that it is offline.
private fun syncedText(context: Context, fetched: Long, offline: Boolean): String? {
	if (fetched == 0L) return if (offline) context.getString(R.string.widget_offline) else null
	val locale = context.resources.configuration.locales[0]
	val clock = if (android.text.format.DateFormat.is24HourFormat(context)) "Hm" else "hma"
	val at = java.time.Instant.ofEpochMilli(fetched).atZone(java.time.ZoneId.systemDefault()).format(datePattern(locale, "dMMM$clock"))
	return context.getString(if (offline) R.string.widget_synced_offline else R.string.widget_synced, at)
}

@Composable
private fun Message(colors: WidgetColors, text: String, open: androidx.glance.action.Action) {
	Text(text, GlanceModifier.fillMaxWidth().padding(vertical = Tokens.s8).clickable(open), style = TextStyle(color = colors.muted, fontSize = 16.sp))
}

@Composable
private fun TaskLine(context: Context, colors: WidgetColors, task: Task, server: String, me: Long, today: LocalDate) {
	val tint = when (task.priority) {
		1 -> colors.danger
		2 -> colors.p2
		3 -> colors.p3
		else -> colors.check
	}
	val toggle = actionRunCallback<ToggleTask>(actionParametersOf(idParam to task.id, versionParam to task.v, serverParam to server, meParam to me))
	Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
		Box(GlanceModifier.size(40.dp).clickable(toggle), contentAlignment = Alignment.Center) {
			Image(ImageProvider(priorityCircle(task.priority)), context.getString(R.string.complete), GlanceModifier.size(20.dp), colorFilter = ColorFilter.tint(tint))
		}
		Column(GlanceModifier.defaultWeight().padding(vertical = Tokens.s6).clickable(openApp(context, Launch.OpenTask(task.id)))) {
			Text(task.title, style = TextStyle(color = colors.ink, fontSize = 16.sp), maxLines = 1)
			if (task.due.isNotEmpty()) {
				val date = runCatching { formatDate(task.due, context.resources.configuration.locales[0]) }.getOrDefault(task.due)
				Text(date, style = TextStyle(color = if (task.due < today.toString()) colors.danger else colors.muted, fontSize = 12.sp), maxLines = 1)
			}
		}
	}
}
