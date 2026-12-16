package app.pairlist

import androidx.core.content.ContextCompat
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import androidx.glance.color.ColorProvider
import androidx.glance.layout.*
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.*
import app.pairlist.shared.*
import app.pairlist.ui.Theme
import app.pairlist.ui.Tokens
import app.pairlist.ui.formatDate
import app.pairlist.ui.theme
import kotlinx.coroutines.CancellationException
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toKotlinLocalDate

internal val listKey = stringPreferencesKey("list")

// The widget follows the system's day and night, not the appearance chosen in the app.
private class WidgetColors(theme: Theme) {
	val bg = ColorProvider(theme.light.bg, theme.dark.bg)
	val ink = ColorProvider(theme.light.ink, theme.dark.ink)
	val muted = ColorProvider(theme.light.muted, theme.dark.muted)
	val danger = ColorProvider(theme.light.danger, theme.dark.danger)
	val check = ColorProvider(theme.light.check, theme.dark.check)
	val p3 = ColorProvider(theme.light.p3, theme.dark.p3)
	val p2 = androidx.glance.unit.ColorProvider(Tokens.p2)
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
	Intent(Intent.ACTION_VIEW, Uri.parse(launchUri(launch))).setClass(context, MainActivity::class.java),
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
			Column(GlanceModifier.fillMaxSize().appWidgetBackground().background(colors.bg).cornerRadius(Tokens.s16).padding(Tokens.s12)) {
				ListContent(inAppLanguage, colors, state, status.signedIn, settings.server, view, today)
			}
		}
	}
}

@Composable
private fun ListContent(context: Context, colors: WidgetColors, state: State?, signedIn: Boolean, server: String, view: View, today: LocalDate) {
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
		Box(GlanceModifier.size(40.dp).clickable(openApp(context, Launch.NewTask(key))), contentAlignment = Alignment.Center) {
			Image(ImageProvider(R.drawable.ic_plus), context.getString(R.string.add_task), GlanceModifier.size(24.dp), colorFilter = ColorFilter.tint(colors.ink))
		}
	}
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

@Composable
private fun Message(colors: WidgetColors, text: String, open: androidx.glance.action.Action) {
	Text(text, GlanceModifier.fillMaxWidth().padding(vertical = Tokens.s8).clickable(open), style = TextStyle(color = colors.muted, fontSize = 15.sp))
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
			Image(ImageProvider(R.drawable.ic_circle), context.getString(R.string.complete), GlanceModifier.size(20.dp), colorFilter = ColorFilter.tint(tint))
		}
		Column(GlanceModifier.defaultWeight().padding(vertical = Tokens.s6).clickable(openApp(context, Launch.OpenTask(task.id)))) {
			Text(task.title, style = TextStyle(color = colors.ink, fontSize = 15.sp), maxLines = 1)
			if (task.due.isNotEmpty()) {
				val date = runCatching { formatDate(task.due, context.resources.configuration.locales[0]) }.getOrDefault(task.due)
				Text(date, style = TextStyle(color = if (task.due < today.toString()) colors.danger else colors.muted, fontSize = 12.sp), maxLines = 1)
			}
		}
	}
}
