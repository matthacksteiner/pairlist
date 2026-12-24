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
import app.pairlist.shared.Card
import app.pairlist.shared.State
import app.pairlist.shared.View
import app.pairlist.ui.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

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
		val subject = intent.getCharSequenceExtra(Intent.EXTRA_SUBJECT)?.toString()
		val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
		val content = if (plain) shared(subject, text) else null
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
			val linked = sharedLink(subject, text)?.let { link ->
				async {
					// An older server would drop the card and with it the link. The saved state can be from before its update.
					if (!cards()) withTimeoutOrNull(6_000) { runCatching { Repo.refresh() } }
					if (cards()) look(link)?.let { withPreview(subject, text, link, it) } else null
				}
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
							exact = true, linked = linked)
					}
				}
			}
		}
	}

	private fun cards() = Repo.state.value?.cards == true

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

// The web address a shared text starts or ends with, if it is the only one. In the middle of a sentence it has to stay there.
fun sharedLink(subject: String?, text: String?): String? {
	val body = text.orEmpty().trim().ifEmpty { subject.orEmpty().trim() }
	val url = Regex("^https?://[^\\s/]\\S*|(?<=\\s)https?://[^\\s/]\\S*$", RegexOption.IGNORE_CASE).find(body)?.value ?: return null
	return url.takeIf { it.length <= 2000 && body.split("://").size == 2 }
}

// A new task with a card. The link moves into the card, and the page names the task unless the other app did.
data class Linked(val title: String, val notes: String, val card: Card)

fun withPreview(subject: String?, text: String?, url: String, page: Preview): Linked {
	val own = shared(subject?.takeUnless { "://" in it }, text.orEmpty().trim().removePrefix(url).removeSuffix(url))
		?: return Linked(page.title, "", page.card)
	// The name of the page has no other place then. A post cut for its name stands in the card as a whole already.
	val known = own.title == page.title || (page.title.endsWith("…") && page.card.text.startsWith(page.title.dropLast(1)))
	val about = if (known) page.card.text else (page.title + "\n" + page.card.text).trim().cut(1000)
	return Linked(own.title, own.notes, page.card.copy(text = about))
}

// Cut to a length without splitting an emoji or another character that takes two units.
internal fun String.cut(max: Int) = if (length > max && this[max - 1].isHighSurrogate()) take(max - 1) else take(max)
