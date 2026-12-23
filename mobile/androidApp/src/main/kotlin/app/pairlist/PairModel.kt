package app.pairlist

import android.app.Application
import android.content.res.Resources
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.pairlist.shared.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import app.pairlist.ui.Tokens
import app.pairlist.ui.animationsOn
import app.pairlist.ui.errorText
import app.pairlist.ui.formatDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toKotlinLocalDate
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock

class PairModel(app: Application) : AndroidViewModel(app) {
	var ready by mutableStateOf(false)
	var startupError by mutableStateOf<String?>(null)
	var today by mutableStateOf(java.time.LocalDate.now().toKotlinLocalDate())
	var date by mutableStateOf(today)
	private var openView by mutableStateOf<View>(View.Inbox)
	var view: View
		get() = openView
		set(value) {
			// A selection belongs to the list it was made in.
			if (value != openView) selected = null
			openView = value
		}
	// The tasks picked in the list, null while nothing is being selected.
	var selected by mutableStateOf<Set<Long>?>(null)
	// What an action on several tasks says once it is through, with the way back if there is one.
	class Done(val text: (Resources) -> String, val undo: (suspend () -> Unit)?)
	// Consumed once by the UI.
	var done by mutableStateOf<Done?>(null)
	// An action on the selection is being carried out.
	var acting by mutableStateOf(false)
		private set
	var query by mutableStateOf("")
	var filter by mutableStateOf(Filter())
	var report by mutableStateOf(Report())
	// Where the report goes back to: the project it was opened from, otherwise Browse.
	private var back: View = View.Browse
	var draft by mutableStateOf(Task(0))
	// A widget tap waiting for Routes, consumed once.
	var launch by mutableStateOf<Launch?>(null)
	private var user: Pair<String, Long>? = null

	fun account(server: String, id: Long) {
		if (user == (server to id)) return
		user = server to id
		view = View.Inbox
		selected = null
		filter = Filter()
		report = Report()
		back = View.Browse
		query = ""
		date = today
		draft = Task(0)
		saveDone = false
		saveError = ""
		added = null
		reveal = 0
		completed = null
		done = null
		images.clear()
		cancelVoice()
	}

	fun start() = viewModelScope.launch {
		startupError = null
		try {
			Repo.init(getApplication())
			ready = true
		} catch (e: CancellationException) {
			throw e
		} catch (e: Exception) {
			startupError = e.message ?: "Request failed"
		}
	}

	init { start() }

	// From Browse, or with what to show from the menu of a list.
	fun showReport(about: Report? = null) {
		if (about != null) report = about
		back = if (about == null) View.Browse else view
		view = View.Activity
	}

	fun goBack() { view = if (view == View.Activity) back else View.Browse }

	fun newTask(section: String = "") = Task(
		id = 0, p = (view as? View.ProjectView)?.id ?: 0, section = section,
		due = when (view) {
			View.Today, View.Upcoming -> today.toString()
			View.Calendar -> date.toString()
			else -> ""
		},
	)

	val toggling = mutableStateListOf<Long>()

	// Set only by the user's own actions, so lists animate after a tap but never on a background refresh.
	var animate by mutableStateOf(false)
		private set
	private var animateJob: Job? = null
	// Own changes whose refresh has not landed yet. Only the last one lets the animation end.
	private var inFlight = 0

	// Every own() is paired with exactly one refreshed(), also on failure. Background refreshes never call it.
	fun own() {
		inFlight++
		animateJob?.cancel()
		animate = true
		// Fallback if no refresh follows, so a failed write cannot leave the list animating for good.
		animateJob = viewModelScope.launch {
			delay(Tokens.ownTimeout)
			inFlight = 0
			animate = false
		}
	}

	// The refresh that follows the user's own change has landed: keep animating for one more transition.
	private fun refreshed() {
		if (inFlight > 0) inFlight--
		if (inFlight > 0 || !animate) return
		animateJob?.cancel()
		animateJob = viewModelScope.launch {
			delay(Tokens.slow.toLong())
			animate = false
		}
	}

	// A saved or deleted task from the editor: animate the list change that its refresh brings.
	fun saved() {
		val animated = animationsOn(getApplication())
		if (animated) own()
		viewModelScope.launch {
			try {
				if (!Repo.status.value.offline) Repo.refresh()
			} catch (e: CancellationException) { throw e }
			catch (_: Exception) {}
			finally { if (animated) refreshed() }
		}
	}

	// The editor's save/delete runs here, so a rotation cannot cancel it and the restored editor cannot send a second create.
	var saving by mutableStateOf(false)
		private set
	var saveError by mutableStateOf("")
	var saveDone by mutableStateOf(false)
	// The task just created as it was sent, for the message that offers to open it. Consumed once.
	var added by mutableStateOf<Task?>(null)
	// The task just added, until the list has scrolled to it. 0 without one.
	var reveal by mutableLongStateOf(0)
	// Pasted images of the task being added. They follow once it exists.
	val images = mutableStateListOf<Document>()
	// The task was added, but not every image or subtask: the text that says so, or 0.
	var lost by mutableIntStateOf(0)

	// [below] are the subtasks of a new task, in their order.
	fun save(action: String, payload: JsonObject, below: List<JsonObject> = emptyList()) {
		if (saving) return
		saving = true
		saveError = ""
		saveDone = false
		viewModelScope.launch {
			try {
				val (reply, whole) = if (below.isEmpty()) Repo.write(action, payload) to true else addWithSubtasks(payload, below)
				var last = 0L
				if (action == "save" && "id" !in payload) {
					val id = reply.getValue("id").jsonPrimitive.long
					lost = if (!attach(id)) R.string.ui_task_added_but_not_all_images else if (!whole) R.string.ui_task_added_but_not_all_subtasks else 0
					val subtask = (payload["parent"]?.jsonPrimitive?.long ?: 0) != 0L
					// A subtask shows right away in the task it was added to.
					if (subtask) last = id else reveal = id
					if (!subtask || lost != 0) added = JsonObject(payload + ("id" to JsonPrimitive(id))).toTask()
				}
				// The sheet is free for the next one while this one finds its place.
				viewModelScope.launch {
					if (last > 0) placeLast(last)
					saved()
				}
				saveDone = true
			} catch (e: CancellationException) {
				throw e
			} catch (e: Exception) {
				saveError = errorText(getApplication(), e.message ?: "Request failed")
			} finally { saving = false }
		}
	}

	private suspend fun attach(id: Long): Boolean {
		val waiting = images.toList()
		images.clear()
		var complete = true
		// Transfers have no timeout of their own, and the sheet waits for this one.
		return waiting.isEmpty() || withTimeoutOrNull(60_000) {
			for (image in waiting) {
				// One that fails does not hold back the others.
				try { Repo.online("upload", buildJsonObject { put("id", id); put("data", image.data); put("name", image.name) }) }
				catch (e: CancellationException) { throw e }
				catch (_: Exception) { complete = false }
			}
			complete
		} == true
	}

	// Voice input. The recording and what came of it live here, so a rotation cannot lose them.
	// "" while idle, then "recording", "working" (sent, waiting for the lines) and "review".
	var voice by mutableStateOf("")
		private set
	var voiceStart = 0L
		private set
	// Set by holding the plus button or by the app shortcut: the next new-task sheet starts recording right away.
	var voiceNext = false
	// The middle of the plus button on the screen when holding it started voice input: the recording screen grows from there.
	var voiceOrigin: androidx.compose.ui.geometry.Offset? = null
	val voiceLines = mutableStateListOf<String>()
	var voiceTranscript by mutableStateOf("")
		private set
	// The message of the last failure, as the server or the recorder gave it.
	var voiceError by mutableStateOf("")
	private var recorder: android.media.MediaRecorder? = null
	private var voiceJob: Job? = null
	private var voiceLang = "en"
	private var voiceProject = 0L
	private val voiceFile get() = java.io.File(getApplication<Application>().cacheDir, "voice.m4a")

	fun startVoice(lang: String, project: Long) {
		if (voice.isNotEmpty()) return
		voiceError = ""
		try {
			recorder = startRecorder(getApplication(), voiceFile)
		} catch (e: Exception) {
			voiceFile.delete()
			voiceError = "Recording failed"
			return
		}
		voiceLang = lang
		voiceProject = project
		voiceStart = android.os.SystemClock.elapsedRealtime()
		voice = "recording"
		// Stops by itself after five minutes.
		voiceJob = viewModelScope.launch {
			delay(300_000)
			sendVoice()
		}
	}

	// The finger lifts off the plus button that started the recording. After a short hold the recording stays open
	// and ends with its buttons; after a longer one, letting go sends it.
	fun letGoVoice() {
		if (voice == "recording" && android.os.SystemClock.elapsedRealtime() - voiceStart >= 1_000) sendVoice()
	}

	// How loud the recording has been since the last call, from 0 to 1. Drives the level on the recording screen.
	fun voiceLevel() = try { (recorder?.maxAmplitude ?: 0) / 32767f } catch (_: RuntimeException) { 0f }

	private fun release() {
		voiceJob?.cancel()
		voiceJob = null
		recorder?.let { try { it.stop() } catch (_: RuntimeException) {}; it.release() }
		recorder = null
	}

	fun cancelVoice() {
		release()
		voiceFile.delete()
		voice = ""
		voiceLines.clear()
		voiceTranscript = ""
	}

	// Stops the recording and sends it. The file is deleted either way.
	fun sendVoice() {
		val active = recorder ?: return
		voiceJob?.cancel()
		recorder = null
		try { active.stop() } catch (_: RuntimeException) {
			// Nothing was recorded yet.
			active.release()
			voiceFile.delete()
			voice = ""
			voiceError = "Recording failed"
			return
		}
		active.release()
		voice = "working"
		val file = voiceFile
		val now = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault())
		voiceJob = viewModelScope.launch {
			try {
				val bytes = withContext(Dispatchers.IO) { file.readBytes() }
				// Without lines the review says that no task was heard and shows the transcript.
				val (transcript, lines) = voiceReply(Repo.online("voice", voiceBody(bytes, now, voiceLang, voiceProject)))
				voiceTranscript = transcript
				voiceLines.clear()
				voiceLines += lines
				voice = "review"
			} catch (e: CancellationException) {
				throw e
			} catch (e: Exception) {
				voiceError = errorText(getApplication(), e.message ?: "Request failed")
				voice = ""
			} finally { withContext(NonCancellable) { file.delete() } }
		}
	}

	// All lines of the review in one write, so they reach the queue together. The sheet closes on saveDone like for one task.
	fun saveVoice(payloads: List<JsonObject>) {
		if (saving) return
		saving = true
		saveError = ""
		saveDone = false
		viewModelScope.launch {
			try {
				val replies = Repo.writeAll { _, add -> for (payload in payloads) add("save", payload) }
				// The last line is the newest task, the others stand next to it.
				replies.lastOrNull()?.get("id")?.jsonPrimitive?.longOrNull?.let { reveal = it }
				viewModelScope.launch { saved() }
				voice = ""
				voiceLines.clear()
				voiceTranscript = ""
				saveDone = true
			} catch (e: CancellationException) {
				throw e
			} catch (e: Exception) {
				// Only "Sync first" comes before the lines are queued. After that some may be sent already,
				// so the review closes instead of offering them twice.
				if (e.message != "Sync first") {
					voice = ""
					voiceLines.clear()
					voiceTranscript = ""
				}
				saveError = errorText(getApplication(), e.message ?: "Request failed")
			} finally { saving = false }
		}
	}

	// Every model records to the same file. One that never recorded leaves it alone, so closing the share sheet keeps the app's recording.
	override fun onCleared() {
		if (voice.isEmpty()) return
		release()
		voiceFile.delete()
	}

	// A change from the task sheet. It runs here, so closing the sheet cannot cut it off.
	fun change(message: (String) -> Unit, action: suspend () -> Unit): Job =
		viewModelScope.launch {
			try { action() }
			catch (e: CancellationException) { throw e }
			catch (e: Exception) { message(errorText(getApplication(), e.message ?: "Request failed")) }
			// Also after a failure, part of it may have gone through.
			saved()
		}

	// An action on the selected tasks. It ends the selection it was started from once it went through. After an error
	// only that shows, and the tasks still listed stay selected.
	fun act(message: (String) -> Unit, action: suspend () -> Done?) {
		if (acting) return
		acting = true
		val from = selected
		val session = user
		change(message) {
			try {
				val result = action()
				// The user may have left that selection and started another meanwhile.
				if (selected === from) selected = null
				// Its Undo means nothing to another account.
				if (user == session) done = result
			} finally { acting = false }
		}
	}

	// Shown once by the UI after a failed poll, like the web's "Could not sync. Retrying…".
	var syncFailed by mutableStateOf(false)

	// Pull to sync: sends the queued changes and loads the latest state. The spinner stays a moment,
	// so a fast answer still reads as "synced" and not as a flicker.
	var pulling by mutableStateOf(false)
		private set
	// Counts the finished pulls, so a screen with its own data, like the activity report, loads it again.
	var pulls by mutableIntStateOf(0)
		private set

	// [done] learns as the spinner stops whether everything went through: not offline, no conflict, no error.
	fun pull(offline: String, message: (String) -> Unit, done: (Boolean) -> Unit) {
		if (pulling) return
		pulling = true
		viewModelScope.launch {
			val started = System.currentTimeMillis()
			var synced = false
			try {
				Repo.refresh()
				val status = Repo.status.value
				val conflict = status.conflict
				if (status.offline) message(offline)
				// Browse has no banner, so a conflict that still holds the queued edits is said here.
				else if (conflict != null) message(errorText(getApplication(), conflict))
				else synced = true
			} catch (e: CancellationException) { throw e }
			catch (e: Exception) { message(errorText(getApplication(), e.message ?: "Request failed")) }
			finally {
				delay((600 - (System.currentTimeMillis() - started)).coerceAtLeast(0))
				pulling = false
				pulls++
				done(synced)
			}
		}
	}

	// A task just completed and the number of subtasks it took along, for the message that offers to undo it. Consumed once.
	// Recurring tasks get no such message: reopening would not bring back their previous date.
	var completed by mutableStateOf<Pair<Long, Int>?>(null)
	// Tasks being ticked off. The write marks them done at once, but the list keeps showing them open until the tick has played.
	val ticking = mutableStateListOf<Long>()

	fun toggle(task: Task, context: android.content.Context, message: (String) -> Unit) {
		if (task.id in toggling) return
		toggling.add(task.id)
		val session = user
		val started = System.currentTimeMillis()
		val animated = animationsOn(getApplication())
		val tick = task.done == 0 && animated
		if (animated) own()
		if (tick) {
			ticking.add(task.id)
			viewModelScope.launch {
				try { delay(Tokens.tick.toLong()) } finally { ticking.remove(task.id) }
			}
		}
		viewModelScope.launch {
			try {
				val (server, me) = session ?: return@launch
				val result = toggleTask(task, server, me) ?: return@launch
				result["next"]?.jsonPrimitive?.contentOrNull?.let {
					val date = runCatching { formatDate(it, context.resources.configuration.locales[0]) }.getOrDefault(it)
					message(context.getString(R.string.next) + " · " + date)
				}
				val below = result["below"]?.jsonArray.orEmpty().size
				// The request is already on its way. Only the message and the refresh wait out the tick.
				if (tick) delay(Tokens.tick - (System.currentTimeMillis() - started))
				// The message comes up as the row leaves, with the way back.
				if (task.done == 0 && "next" !in result) completed = result.getValue("id").jsonPrimitive.long to below
				if (!Repo.status.value.offline) Repo.refresh()
			} catch (e: CancellationException) { throw e }
			catch (e: Exception) { message(errorText(context, e.message ?: "Request failed")) }
			finally {
				toggling.remove(task.id)
				if (animated) refreshed()
			}
		}
	}

	suspend fun watch() = coroutineScope {
		launch {
			while (isActive) {
				today = java.time.LocalDate.now().toKotlinLocalDate()
				delay(10_000)
			}
		}
		syncFailed = false
		if (Repo.settings.value.local) {
			try {
				Repo.refresh()
			} catch (e: CancellationException) {
				throw e
			} catch (_: Exception) {
				syncFailed = true
			}
			return@coroutineScope
		}
		var cursor = ""
		var failures = 0
		try {
			while (isActive && !Repo.settings.value.local && Repo.status.value.signedIn) {
				try {
					var next = cursor
					// An empty cursor makes the server answer at once: seed it first, so a change
					// landing after the refresh is still caught by the next wait.
					if (cursor.isEmpty() && !Repo.status.value.offline) next = Repo.waitForChange("")
					if (cursor.isEmpty() || Repo.status.value.offline) Repo.refresh()
					if (!Repo.status.value.signedIn) break
					if (Repo.status.value.offline) {
						delay(8000)
						continue
					}
					if (cursor.isNotEmpty()) {
						next = Repo.waitForChange(cursor)
						if (next != cursor || Repo.status.value.pending > 0) Repo.refresh()
					} else if (Repo.status.value.pending > 0) {
						Repo.refresh()
					}
					cursor = next
					syncFailed = false
					failures = 0
				} catch (e: CancellationException) {
					throw e
				} catch (_: Exception) {
					// One interrupted wait (a write cancels it) is not a sync problem. Two in a row are.
					if (++failures >= 2 && Repo.state.value != null) syncFailed = true
					delay(8000)
					cursor = ""
				}
			}
		} finally {
			// Sign-out or an account switch ends the watch, a stale failure must not toast again.
			syncFailed = false
		}
	}
}
