package app.pairlist

import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import app.pairlist.shared.Task
import app.pairlist.ui.*
import java.time.ZonedDateTime
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first

// "Schedule" on a reminder: only the dates, over whatever is open.
class ScheduleTask : AppCompatActivity() {
	override fun onCreate(savedInstanceState: Bundle?) {
		val stored = runBlocking { preferences.data.first().settings() }
		AppCompatDelegate.setDefaultNightMode(nightMode(stored.appearance))
		super.onCreate(savedInstanceState)
		enableEdgeToEdge()
		val id = intent.getLongExtra("id", 0)
		lifecycleScope.launch {
			runCatching { Repo.init(applicationContext) }
			val task = Repo.state.value?.tasks?.find { it.id == id && it.done == 0 }
			if (task == null) {
				dismiss(applicationContext, id)
				return@launch finish()
			}
			setContent {
				val settings by Repo.settings.collectAsStateWithLifecycle()
				PairTheme(settings.appearance, settings.theme) { Dates(task, ::finish) { save(id, it) } }
			}
		}
	}

	// Outlives this screen, which closes at once.
	private fun save(id: Long, next: Task.() -> Task) {
		val app = applicationContext
		dismiss(app, id)
		background.launch {
			try {
				changeTask(id, next)
				if (!Repo.status.value.offline) Repo.refresh()
			} catch (e: CancellationException) {
				throw e
			} catch (e: Exception) {
				withContext(Dispatchers.Main) { Toast.makeText(app, errorText(app, e.message ?: "Request failed"), Toast.LENGTH_LONG).show() }
			}
		}
	}
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Dates(task: Task, close: () -> Unit, save: (Task.() -> Task) -> Unit) {
	val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
	val scope = rememberCoroutineScope()
	var chosen by remember { mutableStateOf(false) }
	fun pick(next: Task.() -> Task) {
		if (chosen) return
		chosen = true
		save(next)
		scope.launch { sheet.hide() }.invokeOnCompletion { close() }
	}
	ModalBottomSheet(close, sheetState = sheet, containerColor = Tokens.surface, contentColor = Tokens.ink) {
		Text(task.title, Modifier.padding(horizontal = Tokens.s18, vertical = Tokens.s8), maxLines = 2, overflow = TextOverflow.Ellipsis,
			style = MaterialTheme.typography.titleMedium)
		Column(Modifier.verticalScroll(rememberScrollState())) {
			DateChoices(task, { day -> pick { scheduled(this, day, ZonedDateTime.now()) } }) { at, day ->
				pick { copy(alarm = at, due = day, zone = java.time.ZoneId.systemDefault().id) }
			}
		}
	}
}
