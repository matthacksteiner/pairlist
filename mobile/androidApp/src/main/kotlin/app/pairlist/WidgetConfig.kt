package app.pairlist

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import app.pairlist.shared.View
import app.pairlist.shared.shared
import app.pairlist.ui.PairTheme
import app.pairlist.ui.Tokens
import kotlinx.coroutines.launch

// Asked by the launcher when the list widget is placed or reconfigured.
class WidgetConfig : AppCompatActivity() {
	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		val id = intent?.extras?.getInt(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
			?: AppWidgetManager.INVALID_APPWIDGET_ID
		val result = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
		// Backing out cancels: the launcher then drops a newly placed widget.
		setResult(RESULT_CANCELED, result)
		if (id == AppWidgetManager.INVALID_APPWIDGET_ID) return finish()
		enableEdgeToEdge()
		var ready by mutableStateOf(false)
		lifecycleScope.launch {
			runCatching { Repo.init(applicationContext) }
			ready = true
		}
		setContent {
			val settings by Repo.settings.collectAsStateWithLifecycle()
			val state by Repo.state.collectAsStateWithLifecycle()
			PairTheme(settings.appearance, settings.theme) {
				Surface(Modifier.fillMaxSize()) {
					if (!ready) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
					else Choices(widgetChoices(state), state?.projects.orEmpty()) { view ->
						lifecycleScope.launch {
							// Exported for the launcher, so any app can start this with an id that is not one of ours.
							val glanceId = runCatching { GlanceAppWidgetManager(applicationContext).getGlanceIdBy(id) }.getOrNull() ?: return@launch finish()
							val stored = storedKey(Repo.settings.value.server, Repo.state.value?.me?.id ?: 0, view)
							updateAppWidgetState(applicationContext, glanceId) { it[listKey] = stored }
							PairWidget().update(applicationContext, glanceId)
							setResult(RESULT_OK, result)
							finish()
						}
					}
				}
			}
		}
	}
}

@Composable
private fun Choices(choices: List<View>, projects: List<app.pairlist.shared.Project>, pick: (View) -> Unit) {
	LazyColumn(Modifier.fillMaxSize().safeDrawingPadding()) {
		item {
			Text(stringResource(R.string.widget_choose_list), Modifier.padding(Tokens.s16), style = MaterialTheme.typography.titleLarge)
		}
		items(choices) { view ->
			val project = (view as? View.ProjectView)?.let { v -> projects.find { it.id == v.id } }
			val (label, icon) = when {
				project != null -> project.name to if (!project.shared) R.drawable.ic_hash else R.drawable.ic_users
				view == View.Inbox -> stringResource(R.string.inbox) to R.drawable.ic_inbox
				view == View.Upcoming -> stringResource(R.string.upcoming) to R.drawable.ic_calendar_days
				else -> stringResource(R.string.today) to R.drawable.ic_calendar_check
			}
			Row(
				Modifier.fillMaxWidth().clickable { pick(view) }.heightIn(min = Tokens.navItemHeight).padding(horizontal = Tokens.s16),
				verticalAlignment = Alignment.CenterVertically,
			) {
				Icon(painterResource(icon), null, Modifier.size(Tokens.s20), tint = Tokens.muted)
				Spacer(Modifier.width(Tokens.s12))
				Text(label, color = Tokens.ink)
			}
		}
	}
}
