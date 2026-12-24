package app.pairlist

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.runtime.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import app.pairlist.shared.State
import app.pairlist.shared.View
import app.pairlist.ui.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

// "Pairlist" in the share sheet: the new-task sheet, filled with what was shared, over the app it came from.
class ShareTask : AppCompatActivity() {
	private val model: PairModel by viewModels()

	override fun onCreate(savedInstanceState: Bundle?) {
		val stored = runBlocking { preferences.data.first().settings() }
		AppCompatDelegate.setDefaultNightMode(nightMode(stored.appearance))
		super.onCreate(savedInstanceState)
		enableEdgeToEdge()
		// The activity is exported, so an explicit intent can skip the filter in the manifest.
		val plain = intent.action == Intent.ACTION_SEND && intent.type?.substringBefore(';')?.trim() == "text/plain"
		// Some apps send styled text, which a plain getStringExtra drops.
		val content = if (plain) shared(intent.getCharSequenceExtra(Intent.EXTRA_SUBJECT)?.toString(),
			intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()) else null
		if (content == null) return finish()
		lifecycleScope.launch {
			val ready = try {
				Repo.init(applicationContext)
				if (Repo.state.value == null && Repo.status.value.signedIn) Repo.refresh()
				Repo.state.value != null
			} catch (e: CancellationException) {
				throw e
			} catch (_: Exception) {
				false
			}
			if (!ready) {
				Toast.makeText(applicationContext, getString(R.string.share_open_first), Toast.LENGTH_LONG).show()
				return@launch finish()
			}
			setContent {
				val settings by Repo.settings.collectAsStateWithLifecycle()
				val state by Repo.state.collectAsStateWithLifecycle()
				val draft = remember { newTaskFor(View.Inbox, model.today).copy(title = content.title, notes = content.notes) }
				PairTheme(settings.appearance, settings.theme) {
					Dialog(::finish, DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false, usePlatformDefaultWidth = false,
						decorFitsSystemWindows = false)) {
						val current = state
						// Signed out in the meantime: nothing to add to.
						if (current == null) LaunchedEffect(Unit) { finish() }
						// Without the microphone: every model records to the same file.
						else Editor(model, current.copy(voice = false), null, draft, { confirm(current); finish() }, {}, { Toast.makeText(applicationContext, it, Toast.LENGTH_LONG).show() },
							exact = true)
					}
				}
			}
		}
	}

	// The app behind the sheet is not ours, so a toast says where the task went. Closed without saving, there is none.
	private fun confirm(state: State) {
		val added = model.added ?: return
		model.added = null
		val project = state.projects.find { it.id == added.p }?.name ?: getString(R.string.inbox)
		if (model.lost != 0) Toast.makeText(applicationContext, getString(model.lost), Toast.LENGTH_LONG).show()
		else Toast.makeText(applicationContext, getString(R.string.ui_added_to_project, project), Toast.LENGTH_SHORT).show()
	}
}

// What another app shared, as the title and notes of a new task.
data class Shared(val title: String, val notes: String)

// A subject, as a browser sends the page title, names the task, and the text goes to the notes.
// Without one, the first line names it. A title over the limit is cut, and the whole of it heads the notes.
fun shared(subject: String?, text: String?): Shared? {
	fun clean(value: String?) = value.orEmpty().replace(Regex("\r\n?"), "\n").trim()
	val about = clean(subject)
	val body = clean(text)
	if (about.isEmpty() && body.isEmpty()) return null
	val (raw, rest) = when {
		about.isNotEmpty() -> about to if (body == about) "" else body
		else -> body.substringBefore('\n') to body.substringAfter('\n', "").trim()
	}
	val whole = raw.replace(Regex("""\s+"""), " ")
	if (whole.length <= 300) return Shared(whole, rest.cut(4000))
	return Shared(whole.cut(300), (if (rest.isEmpty()) whole else whole + "\n\n" + rest).cut(4000))
}

// Cut to a length without splitting an emoji or another character that takes two units.
private fun String.cut(max: Int) = if (length > max && this[max - 1].isHighSurrogate()) take(max - 1) else take(max)
