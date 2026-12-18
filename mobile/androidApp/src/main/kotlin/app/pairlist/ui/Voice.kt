package app.pairlist.ui

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.window.DialogProperties
import app.pairlist.PairModel
import app.pairlist.R
import app.pairlist.Repo
import app.pairlist.shared.*
import app.pairlist.shared.State
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.json.*
import kotlin.time.Clock

// What the server or the recorder said, in the language of the app.
@Composable
internal fun voiceMessage(raw: String) = when (raw) {
	"Voice input is not set up" -> tr("Spracheingabe ist nicht eingerichtet", raw)
	"Recording failed" -> tr("Aufnahme fehlgeschlagen", raw)
	"No tasks recognized" -> tr("Keine Aufgaben erkannt", raw)
	else -> raw
}

// The dialogs of voice input, one for each step: recording, waiting, and the review of the lines.
// [add] saves the lines and throws an ApiError with the message to show when one cannot be saved.
@Composable
internal fun VoiceFlow(model: PairModel, state: State, initial: Task, busy: Boolean, add: (List<String>) -> Unit) {
	val cancel = tr("Abbrechen", "Cancel")
	when (model.voice) {
		"recording" -> {
			var seconds by remember { mutableLongStateOf((SystemClock.elapsedRealtime() - model.voiceStart) / 1000) }
			LaunchedEffect(Unit) {
				while (true) {
					delay(250)
					seconds = (SystemClock.elapsedRealtime() - model.voiceStart) / 1000
				}
			}
			AlertDialog(onDismissRequest = {}, properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
				title = { Text(tr("Aufnahme", "Recording")) }, text = {
					Row(horizontalArrangement = Arrangement.spacedBy(Tokens.s12), verticalAlignment = Alignment.CenterVertically) {
						Box(Modifier.size(Tokens.s12).background(Tokens.danger, CircleShape))
						Text("${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}", style = MaterialTheme.typography.titleLarge)
					}
				}, confirmButton = { Button(model::sendVoice) { Text(tr("Stopp", "Stop")) } },
				dismissButton = { TextButton(model::cancelVoice) { Text(cancel) } })
		}
		"working" -> AlertDialog(onDismissRequest = {}, properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
			title = { Text(tr("Ich höre zu…", "Listening…")) }, text = { LinearProgressIndicator(Modifier.fillMaxWidth()) },
			confirmButton = {}, dismissButton = { TextButton(model::cancelVoice) { Text(cancel) } })
		"review" -> VoiceReview(model, state, initial, busy, add)
	}
}

@Composable
private fun VoiceReview(model: PairModel, state: State, initial: Task, busy: Boolean, add: (List<String>) -> Unit) {
	val context = LocalContext.current
	val inbox = tr("Eingang", "Inbox")
	var problem by remember { mutableStateOf("") }
	var transcript by remember { mutableStateOf(false) }
	val count = model.voiceLines.count { it.isNotBlank() }
	AlertDialog(onDismissRequest = { if (!busy) model.cancelVoice() }, properties = DialogProperties(dismissOnClickOutside = false),
		title = { Text(tr("Aufgaben prüfen", "Review tasks")) }, text = {
			Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(Tokens.s8)) {
				model.voiceLines.forEachIndexed { i, line ->
					val now = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault())
					val marks = parseTask(line, state.projects + Project(0, inbox), now, state.sections, initial.p).marks
					Row(verticalAlignment = Alignment.CenterVertically) {
						OutlinedTextField(line, { model.voiceLines[i] = it.take(300); problem = "" }, Modifier.weight(1f), enabled = !busy,
							visualTransformation = highlight(marks), minLines = 1, maxLines = 4)
						IconButton({ model.voiceLines.removeAt(i); problem = "" }, enabled = !busy) {
							Icon(painterResource(R.drawable.ic_x), tr("Entfernen", "Remove"), Modifier.size(Tokens.s18))
						}
					}
				}
				if (model.voiceTranscript.isNotBlank()) {
					TextButton({ transcript = !transcript }) { Text(tr("Transkript", "Transcript") + if (transcript) " ▾" else " ▸") }
					if (transcript) Text(model.voiceTranscript, color = Tokens.muted, style = MaterialTheme.typography.bodyMedium)
				}
				val shown = problem.ifEmpty { voiceMessage(model.voiceError) }
				if (shown.isNotEmpty()) Text(shown, color = Tokens.danger)
			}
		}, confirmButton = {
			Button({
				model.voiceError = ""
				try {
					add(model.voiceLines.filter { it.isNotBlank() })
				} catch (e: ApiError) {
					problem = errorText(context, e.message)
				}
			}, enabled = !busy && count > 0) {
				Text(if (count == 1) tr("1 Aufgabe hinzufügen", "Add 1 task") else tr("$count Aufgaben hinzufügen", "Add $count tasks"))
			}
		}, dismissButton = { TextButton(model::cancelVoice, enabled = !busy) { Text(tr("Abbrechen", "Cancel")) } })
}

// The speech service of the server: where it is, what it may use. The key is never sent back, only whether one is saved.
@Composable
internal fun VoiceSettings(dismiss: () -> Unit) {
	val context = LocalContext.current
	val scope = rememberCoroutineScope()
	var loaded by remember { mutableStateOf(false) }
	var busy by remember { mutableStateOf(false) }
	var url by remember { mutableStateOf("") }
	var key by remember { mutableStateOf("") }
	var keySet by remember { mutableStateOf(false) }
	var clear by remember { mutableStateOf(false) }
	var transcribe by remember { mutableStateOf("") }
	var model by remember { mutableStateOf("") }
	// Suggested model pairs from the server: id, transcription model, task model.
	var presets by remember { mutableStateOf(listOf<Triple<String, String, String>>()) }
	var error by remember { mutableStateOf("") }
	fun read(reply: JsonElement) {
		val settings = reply.jsonObject
		fun text(name: String) = (settings[name] as? JsonPrimitive)?.contentOrNull.orEmpty()
		url = text("url")
		transcribe = text("transcribe")
		model = text("model")
		keySet = (settings["keySet"] as? JsonPrimitive)?.booleanOrNull == true
		presets = (settings["presets"] as? JsonArray).orEmpty().mapNotNull { item ->
			val x = item as? JsonObject ?: return@mapNotNull null
			fun field(name: String) = (x[name] as? JsonPrimitive)?.contentOrNull.orEmpty()
			Triple(field("id"), field("transcribe"), field("model"))
		}
		key = ""
		clear = false
	}
	fun perform(action: suspend () -> Unit) {
		busy = true
		error = ""
		scope.launch {
			try {
				action()
			} catch (e: CancellationException) {
				throw e
			} catch (e: Exception) {
				error = errorText(context, e.message ?: "Request failed")
			} finally { busy = false }
		}
	}
	LaunchedEffect(Unit) { perform { read(Repo.online("voiceSettings")); loaded = true } }
	AlertDialog(onDismissRequest = { if (!busy) dismiss() }, title = { Text(tr("Spracheingabe", "Voice input")) }, text = {
		Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(Tokens.s8)) {
			Text(tr("Ein Dienst mit OpenAI-kompatibler Schnittstelle erkennt die Sprache und macht daraus Aufgaben.",
				"A service with an OpenAI-compatible API recognizes the speech and turns it into tasks."), color = Tokens.muted)
			OutlinedTextField(url, { url = it }, Modifier.fillMaxWidth(), singleLine = true, enabled = loaded && !busy,
				label = { Text(tr("Basis-URL", "Base URL")) }, placeholder = { Text("https://openrouter.ai/api/v1") },
				keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
			OutlinedTextField(key, { key = it; clear = false }, Modifier.fillMaxWidth(), singleLine = true, enabled = loaded && !busy,
				visualTransformation = PasswordVisualTransformation(), label = { Text(tr("API-Schlüssel", "API key")) },
				supportingText = {
					if (clear) Text(tr("Wird beim Speichern entfernt", "Removed when you save"))
					else if (keySet) Text(tr("Ein Schlüssel ist gespeichert. Leer lassen, um ihn zu behalten.", "A key is saved. Leave empty to keep it."))
				})
			if (keySet && !clear) TextButton({ clear = true; key = "" }, enabled = loaded && !busy) { Text(tr("Schlüssel entfernen", "Remove key")) }
			if (presets.isNotEmpty()) Text(tr("Vorschlag für OpenRouter", "Suggestion for OpenRouter"), style = MaterialTheme.typography.labelLarge)
			for ((id, t, m) in presets) FilterChip(transcribe == t && model == m, { transcribe = t; model = m }, enabled = loaded && !busy,
				label = {
					Text(when (id) {
						"best" -> tr("Empfohlen: Voxtral + Claude Haiku", "Recommended: Voxtral + Claude Haiku")
						"cheap" -> tr("Günstig: Nemotron + MiMo", "Cheapest: Nemotron + MiMo")
						"direct" -> tr("Ein Schritt: MiMo hört selbst zu", "One step: MiMo listens itself")
						else -> id
					})
				})
			OutlinedTextField(transcribe, { transcribe = it }, Modifier.fillMaxWidth(), singleLine = true, enabled = loaded && !busy,
				label = { Text(tr("Transkriptionsmodell (optional)", "Transcription model (optional)")) })
			OutlinedTextField(model, { model = it }, Modifier.fillMaxWidth(), singleLine = true, enabled = loaded && !busy,
				label = { Text(tr("Aufgabenmodell", "Task model")) })
			if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
			if (error.isNotEmpty()) Text(error, color = Tokens.danger)
		}
	}, confirmButton = {
		Button({
			perform {
				read(Repo.online("voiceSettings", buildJsonObject {
					put("save", true)
					put("url", url.trim())
					put("key", key.trim())
					put("transcribe", transcribe.trim())
					put("model", model.trim())
					put("clearKey", clear)
				}))
				// The microphone shows up with the next state.
				try { Repo.refresh() } catch (e: CancellationException) { throw e } catch (_: Exception) {}
				dismiss()
			}
		}, enabled = loaded && !busy) { Text(tr("Speichern", "Save")) }
	}, dismissButton = { TextButton(dismiss, enabled = !busy) { Text(tr("Abbrechen", "Cancel")) } })
}
