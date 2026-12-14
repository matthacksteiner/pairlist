package app.pairlist

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp
import androidx.glance.*
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.*
import androidx.glance.layout.*
import androidx.glance.text.*
import androidx.glance.unit.ColorProvider
import app.pairlist.shared.*
import app.pairlist.ui.Tokens
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.decodeFromJsonElement

private val rows = MutableStateFlow<List<Task>?>(null)
private val titleStyle = TextStyle(color = ColorProvider(Tokens.accent), fontWeight = FontWeight.Bold, fontSize = 18.sp)
private val rowStyle = TextStyle(color = ColorProvider(Color.White), fontSize = 15.sp)

private fun fallback(state: State?) = state?.tasks
	?.filter { it.done == 0 && (it.assigned == 0L || it.assigned == state.me.id) }
	?.sortedWith(compareBy<Task> { it.due.isEmpty() }.thenBy { it.due }.thenBy { it.priority }.thenByDescending { it.id })
	?.take(4)

internal suspend fun updateWidget(context: Context) {
	val ids = AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, Widget::class.java))
	val state = Repo.state.value
	// Keep the shared rows current even with no widget installed, so one added later never shows stale rows.
	rows.value = fallback(state)
	if (ids.isEmpty()) return
	PairWidget().updateAll(context)
	if (state != null && !Repo.status.value.offline && Repo.status.value.pending == 0) {
		val fresh = try {
			json.decodeFromJsonElement<List<Task>>(Repo.online("widget")).take(4)
		} catch (e: CancellationException) {
			throw e
		} catch (_: Exception) {
			return
		}
		if (Repo.state.value === state && rows.value != fresh) {
			rows.value = fresh
			PairWidget().updateAll(context)
		}
	}
}

class Widget : GlanceAppWidgetReceiver() {
	override val glanceAppWidget = PairWidget()

	override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
		super.onUpdate(context, appWidgetManager, appWidgetIds)
		// Like the old Widget.java: a new or refreshed widget also fetches from the server.
		val pending = goAsync()
		background.launch {
			try {
				Repo.init(context)
				updateWidget(context)
			} catch (e: CancellationException) {
				throw e
			} catch (_: Exception) {
			} finally {
				pending.finish()
			}
		}
	}
}

class PairWidget : GlanceAppWidget() {
	override suspend fun provideGlance(context: Context, id: GlanceId) {
		Repo.init(context)
		if (rows.value == null) rows.value = fallback(Repo.state.value)
		provideContent {
			val tasks by rows.collectAsState()
			val status by Repo.status.collectAsState()
			Column(
				GlanceModifier.fillMaxSize().background(Tokens.onAccent)
					.clickable(actionStartActivity<MainActivity>()).padding(Tokens.s16),
			) {
				Text("Pairlist", style = titleStyle)
				Spacer(GlanceModifier.height(Tokens.s8))
				if (tasks == null && status.signedIn) {
					// Signed in but no snapshot yet: show nothing instead of a false "Sign in".
				} else if (tasks.isNullOrEmpty()) {
					Text(context.getString(if (tasks == null) R.string.sign_in else R.string.all_done), style = rowStyle)
				}
				for (task in tasks.orEmpty()) {
					Text("○  " + task.title + task.due.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty(), style = rowStyle, maxLines = 1)
					Spacer(GlanceModifier.height(Tokens.s6))
				}
			}
		}
	}
}
