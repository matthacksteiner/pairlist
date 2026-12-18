package app.pairlist.ui

import android.os.SystemClock
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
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
import kotlin.math.sqrt
import kotlin.time.Clock

// What the server or the recorder said, in the language of the app.
@Composable
internal fun voiceMessage(raw: String) = when (raw) {
	"Voice input is not set up" -> tr("Spracheingabe ist nicht eingerichtet", raw)
	"Recording failed" -> tr("Aufnahme fehlgeschlagen", raw)
	"No tasks recognized" -> tr("Keine Aufgaben erkannt", raw)
	else -> raw
}

// Shown while recording, so it is clear that one recording can hold several tasks with dates and priorities.
@Composable
private fun examples() = listOf(
	tr("„Morgen um 9 den Zahnarzt anrufen, Milch und Brot kaufen und bis Donnerstag die Steuer abgeben, das ist dringend.“",
		"“Call the dentist tomorrow at 9, buy milk and bread, and file the taxes by Thursday, that one is urgent.”"),
	tr("„Nächsten Montag das Angebot an Lisa schicken und jeden Sonntag die Pflanzen gießen.“",
		"“Send the quote to Lisa next Monday and water the plants every Sunday.”"),
	tr("„Heute Abend Geschenkpapier besorgen, am Wochenende das Fahrrad putzen und in zwei Wochen die Reifen wechseln.“",
		"“Get wrapping paper tonight, clean the bike this weekend and change the tyres in two weeks.”"),
)

// Voice input on its own screen: recording with an example of what to say, waiting, then the review of the lines.
// [add] saves the lines and throws an ApiError with the message to show when one cannot be saved.
@Composable
internal fun VoiceFlow(model: PairModel, state: State, initial: Task, busy: Boolean, add: (List<String>) -> Unit) {
	if (model.voice.isEmpty()) return
	val review = model.voice == "review"
	// While recording, Back would throw the recording away; the cancel button says that it does.
	Dialog({ if (review && !busy) model.cancelVoice() }, DialogProperties(dismissOnBackPress = review, dismissOnClickOutside = false,
		usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
		// The screen is its own window, so its bars follow the app's appearance here as well.
		val view = LocalView.current
		val dark = LocalDark.current
		val window = (view.parent as? DialogWindowProvider)?.window
		SideEffect {
			window?.let {
				it.setDimAmount(0f)
				WindowCompat.getInsetsController(it, view).apply {
					isAppearanceLightStatusBars = !dark
					isAppearanceLightNavigationBars = !dark
				}
			}
		}
		val shown = remember { MutableTransitionState(false) }.apply { targetState = true }
		AnimatedVisibility(shown, enter = fadeIn(tween(Tokens.normal, easing = Tokens.ease)) +
			slideInVertically(tween(Tokens.normal, easing = Tokens.ease)) { it / 16 }) {
			Surface(Modifier.fillMaxSize(), color = Tokens.bg) {
				AnimatedContent(review, Modifier.fillMaxSize().systemBarsPadding().imePadding(),
					transitionSpec = { fadeIn(tween(Tokens.normal, easing = Tokens.ease)) togetherWith fadeOut(tween(Tokens.fast)) }, label = "voice") {
					if (it) VoiceReview(model, state, initial, busy, add) else Listening(model)
				}
			}
		}
	}
}

@Composable
private fun Listening(model: PairModel) {
	val recording = model.voice == "recording"
	val example = examples().let { list -> remember { list.indices.random() }.let(list::get) }
	var seconds by remember { mutableLongStateOf(0L) }
	val level by produceState(0f, recording) {
		while (recording) {
			value = model.voiceLevel()
			seconds = (SystemClock.elapsedRealtime() - model.voiceStart) / 1000
			delay(90)
		}
		value = 0f
	}
	// The ring behind the done button follows the voice; square root, so quiet speech still moves it.
	val ring by animateFloatAsState(1f + sqrt(level) * .45f, tween(90), label = "level")
	val pulse by rememberInfiniteTransition(label = "dot").animateFloat(1f, .3f,
		infiniteRepeatable(tween(700, easing = Tokens.ease), RepeatMode.Reverse), label = "dot")
	Column(Modifier.fillMaxSize().padding(horizontal = Tokens.s28)) {
		Column(Modifier.weight(1f).fillMaxWidth(), Arrangement.Center) {
			if (recording) {
				Text(tr("Zum Beispiel", "For example"), color = Tokens.muted, style = MaterialTheme.typography.labelLarge)
				Text(example, Modifier.padding(top = Tokens.s12), color = Tokens.muted,
					style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold))
			} else {
				Text(tr("Aufgaben werden erkannt …", "Finding the tasks…"), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
					style = MaterialTheme.typography.headlineSmall)
				LinearProgressIndicator(Modifier.padding(top = Tokens.s20).fillMaxWidth(.4f), color = Tokens.ink, trackColor = Tokens.line)
			}
		}
		Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Tokens.s8)) {
			if (recording) Box(Modifier.size(Tokens.s8).alpha(pulse).background(Tokens.danger, CircleShape))
			Text(if (recording) "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}" else tr("Einen Moment", "One moment"),
				style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"))
		}
		Text(if (recording) tr("Sprich ruhig mehrere Aufgaben hintereinander. Du prüfst sie, bevor sie gespeichert werden.",
			"Say as many tasks as you like. You check them before they are saved.")
			else tr("Die Aufnahme wird ausgewertet.", "The recording is being read."),
			Modifier.padding(top = Tokens.s4), color = Tokens.muted, style = MaterialTheme.typography.bodyMedium)
		Row(Modifier.fillMaxWidth().padding(top = Tokens.s24, bottom = Tokens.s24), Arrangement.SpaceBetween, Alignment.CenterVertically) {
			Box(Modifier.size(Tokens.s56).clip(CircleShape).background(Tokens.ink.copy(alpha = .07f))
				.clickable(role = Role.Button, onClickLabel = tr("Abbrechen", "Cancel"), onClick = model::cancelVoice), contentAlignment = Alignment.Center) {
				Icon(painterResource(R.drawable.ic_x), tr("Abbrechen", "Cancel"), Modifier.size(Tokens.s22))
			}
			Box(contentAlignment = Alignment.Center) {
				Box(Modifier.size(Tokens.s64).graphicsLayer { scaleX = ring; scaleY = ring }.background(Tokens.brand.copy(alpha = .16f), CircleShape))
				Box(Modifier.size(Tokens.s64).alpha(if (recording) 1f else .4f).clip(CircleShape).background(Tokens.brand)
					.clickable(recording, role = Role.Button, onClick = model::sendVoice), contentAlignment = Alignment.Center) {
					Icon(painterResource(R.drawable.ic_arrow_up), tr("Fertig", "Done"), Modifier.size(Tokens.s26), tint = Tokens.onBrand)
				}
			}
		}
	}
}

@Composable
private fun VoiceReview(model: PairModel, state: State, initial: Task, busy: Boolean, add: (List<String>) -> Unit) {
	val context = LocalContext.current
	val inbox = tr("Eingang", "Inbox")
	var problem by remember { mutableStateOf("") }
	var transcript by remember { mutableStateOf(false) }
	val count = model.voiceLines.count { it.isNotBlank() }
	val line = Tokens.line
	Column(Modifier.fillMaxSize()) {
		Column(Modifier.padding(start = Tokens.s20, end = Tokens.s20, top = Tokens.s16, bottom = Tokens.s4)) {
			Text(tr("Aufgaben prüfen", "Review tasks"), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
			Text(tr("Tippe auf eine Zeile, um sie zu ändern.", "Tap a line to change it."), color = Tokens.muted,
				style = MaterialTheme.typography.bodyMedium)
		}
		Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
			model.voiceLines.forEachIndexed { i, text ->
				val now = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault())
				val parsed = parseTask(text, state.projects + Project(0, inbox), now, state.sections, initial.p)
				// A row like in the list: the circle in the color of the priority, the divider below the title.
				Row(Modifier.fillMaxWidth().drawBehind {
					drawRect(line, Offset(Tokens.s20.toPx(), size.height - Tokens.s1.toPx()), Size(size.width, Tokens.s1.toPx()))
				}.padding(start = Tokens.s8, end = Tokens.s8), verticalAlignment = Alignment.CenterVertically) {
					Box(Modifier.size(Tokens.s48), contentAlignment = Alignment.Center) {
						Box(Modifier.size(Tokens.s23).border(Tokens.s2, priorityColor(parsed.priority ?: 4), CircleShape))
					}
					BasicTextField(text, { model.voiceLines[i] = it.take(300); problem = "" }, Modifier.weight(1f).padding(vertical = Tokens.s14),
						enabled = !busy, textStyle = MaterialTheme.typography.bodyLarge.copy(color = Tokens.ink), maxLines = 4,
						visualTransformation = highlight(parsed.marks), cursorBrush = SolidColor(Tokens.ink))
					IconButton({ model.voiceLines.removeAt(i); problem = "" }, enabled = !busy) {
						Icon(painterResource(R.drawable.ic_x), tr("Entfernen", "Remove"), Modifier.size(Tokens.s18), tint = Tokens.muted)
					}
				}
			}
			if (model.voiceTranscript.isNotBlank()) {
				Row(Modifier.fillMaxWidth().toggleable(transcript, role = Role.Switch) { transcript = it }.heightIn(min = Tokens.s48)
					.padding(horizontal = Tokens.s20), Arrangement.spacedBy(Tokens.s8), Alignment.CenterVertically) {
					Icon(painterResource(R.drawable.ic_chevron_right), null, Modifier.size(Tokens.s16).rotate(if (transcript) 90f else 0f), tint = Tokens.muted)
					Text(tr("Transkript", "Transcript"), color = Tokens.muted, style = MaterialTheme.typography.bodyMedium)
				}
				if (transcript) Text(model.voiceTranscript, Modifier.padding(start = Tokens.s20, end = Tokens.s20, bottom = Tokens.s12),
					color = Tokens.muted, style = MaterialTheme.typography.bodyMedium)
			}
			val shown = problem.ifEmpty { voiceMessage(model.voiceError) }
			if (shown.isNotEmpty()) Text(shown, Modifier.padding(horizontal = Tokens.s20, vertical = Tokens.s8), color = Tokens.danger)
		}
		Row(Modifier.fillMaxWidth().padding(horizontal = Tokens.s16, vertical = Tokens.s12), Arrangement.spacedBy(Tokens.s8, Alignment.End),
			Alignment.CenterVertically) {
			TextButton(model::cancelVoice, enabled = !busy) { Text(tr("Abbrechen", "Cancel")) }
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
		}
	}
}

// The suggested model pairs, as names the server's ids stand for.
@Composable
private fun presetName(id: String) = when (id) {
	"best" -> tr("Empfohlen", "Recommended") to "Voxtral + Claude Haiku"
	"cheap" -> tr("Günstig", "Cheapest") to "Nemotron + MiMo"
	"direct" -> tr("Ein Schritt", "One step") to tr("MiMo hört selbst zu", "MiMo listens itself")
	else -> id to ""
}

// The suggestions are OpenRouter's model ids, so they are offered only for its address.
internal fun isOpenRouter(url: String) = runCatching { java.net.URI(url.trim()).host?.lowercase() }.getOrNull()
	?.let { it == "openrouter.ai" || it.endsWith(".openrouter.ai") } == true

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
	// The id of the chosen suggestion, or "" for own models.
	var choice by remember { mutableStateOf("") }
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
		choice = presets.find { it.second == transcribe && it.third == model }?.first.orEmpty()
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
	val enabled = loaded && !busy
	val suggested = isOpenRouter(url) && presets.isNotEmpty()
	val own = !suggested || choice.isEmpty()
	PairDialog(onDismissRequest = { if (!busy) dismiss() }, title = { Text(tr("Spracheingabe", "Voice input")) }, text = {
		Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(Tokens.s8)) {
			Text(tr("Ein Dienst mit OpenAI-kompatibler Schnittstelle erkennt die Sprache und macht daraus Aufgaben.",
				"A service with an OpenAI-compatible API recognizes the speech and turns it into tasks."), color = Tokens.muted,
				style = MaterialTheme.typography.bodyMedium)
			PairField(url, { url = it }, Modifier.fillMaxWidth(), singleLine = true, enabled = enabled,
				label = { Text(tr("Basis-URL", "Base URL")) }, placeholder = { Text("https://openrouter.ai/api/v1") },
				keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
			PairField(key, { key = it; if (it.isNotEmpty()) clear = false }, Modifier.fillMaxWidth(), singleLine = true, enabled = enabled && !clear,
				visualTransformation = PasswordVisualTransformation(), label = { Text(tr("API-Schlüssel", "API key")) },
				supportingText = if (keySet && !clear) { { Text(tr("Ein Schlüssel ist gespeichert. Leer lassen, um ihn zu behalten.", "A key is saved. Leave empty to keep it.")) } } else null)
			if (keySet) Row(Modifier.fillMaxWidth().toggleable(clear, enabled, Role.Checkbox) { clear = it; if (it) key = "" }
				.heightIn(min = Tokens.s48), Arrangement.spacedBy(Tokens.s4), Alignment.CenterVertically) {
				Checkbox(clear, null, enabled = enabled)
				Text(tr("Gespeicherten Schlüssel entfernen", "Remove the saved key"))
			}
			Text(tr("Modelle", "Models"), Modifier.padding(top = Tokens.s8).semantics { heading() }, color = Tokens.muted,
				style = MaterialTheme.typography.labelLarge)
			if (suggested) Column {
				for ((id, t, m) in presets) {
					val (name, detail) = presetName(id)
					ChoiceRow(choice == id, name, detail, enabled) { choice = id; transcribe = t; model = m }
				}
				ChoiceRow(choice.isEmpty(), tr("Eigene Modelle", "Own models"), tr("Modell-IDs selbst eintragen", "Enter the model ids yourself"), enabled) {
					choice = ""
				}
			}
			if (own) {
				// Typing makes them own models, also while the suggestions are hidden for another address.
				PairField(transcribe, { transcribe = it; choice = "" }, Modifier.fillMaxWidth(), singleLine = true, enabled = enabled,
					label = { Text(tr("Transkriptionsmodell (optional)", "Transcription model (optional)")) },
					supportingText = { Text(tr("Leer lassen, wenn das Aufgabenmodell Audio selbst versteht.", "Leave empty if the task model understands audio itself.")) })
				PairField(model, { model = it; choice = "" }, Modifier.fillMaxWidth(), singleLine = true, enabled = enabled,
					label = { Text(tr("Aufgabenmodell", "Task model")) })
			}
			if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
			if (error.isNotEmpty()) Text(error, color = Tokens.danger)
		}
	}, confirmButton = {
		Button({
			// A suggestion counts only where it is shown; otherwise the fields say what is used.
			val chosen = presets.find { it.first == choice }?.takeIf { suggested }
			perform {
				read(Repo.online("voiceSettings", buildJsonObject {
					put("save", true)
					put("url", url.trim())
					put("key", key.trim())
					put("transcribe", (chosen?.second ?: transcribe).trim())
					put("model", (chosen?.third ?: model).trim())
					put("clearKey", clear)
				}))
				// The microphone shows up with the next state.
				try { Repo.refresh() } catch (e: CancellationException) { throw e } catch (_: Exception) {}
				dismiss()
			}
		}, enabled = enabled) { Text(tr("Speichern", "Save")) }
	}, dismissButton = { TextButton(dismiss, enabled = !busy) { Text(tr("Abbrechen", "Cancel")) } })
}
