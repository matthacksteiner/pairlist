package app.pairlist.ui

import android.os.SystemClock
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.foundation.Canvas
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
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
	// What the screen shows while it closes, when the model has already moved on.
	var last by remember { mutableStateOf("") }
	val phase = model.voice.ifEmpty { last }
	SideEffect { if (model.voice.isNotEmpty()) last = model.voice }
	val open = model.voice.isNotEmpty()
	val animated = animationsOn(LocalContext.current)
	// The lines arriving for review answer clearly, a failed recording or recognition with a buzz.
	// The error is read here, as the sheet behind clears it once it has said it.
	val haptics = LocalHapticFeedback.current
	val error = model.voiceError
	LaunchedEffect(model.voice) { if (model.voice == "review") haptics.performHapticFeedback(HapticFeedbackType.Confirm) }
	LaunchedEffect(error) { if (error.isNotEmpty()) haptics.performHapticFeedback(HapticFeedbackType.Reject) }
	if (phase.isEmpty()) return
	val review = phase == "review"
	// While recording, Back would throw the recording away; the cancel button says that it does.
	Dialog({ if (open && review && !busy) model.cancelVoice() }, DialogProperties(dismissOnBackPress = review, dismissOnClickOutside = false,
		usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
		WindowLook(0f)
		// The screen is a circle growing from the plus button, or from the bottom edge when it opened elsewhere.
		// It starts once the window has drawn, else the first frames go by before it shows.
		val reveal = remember { Animatable(if (animated) 0f else 1f) }
		val content = remember { Animatable(if (animated) 0f else 1f) }
		var drawn by remember { mutableStateOf(false) }
		LaunchedEffect(open, drawn) {
			if (!drawn) return@LaunchedEffect
			if (open) {
				launch { reveal.animateTo(1f, tween(if (animated) Tokens.grow else 0, easing = Tokens.emphasized)) }
				content.animateTo(1f, tween(if (animated) Tokens.normal else 0, if (animated) Tokens.fast else 0, Tokens.ease))
			} else {
				content.snapTo(0f)
				reveal.animateTo(0f, tween(if (animated) Tokens.shrink else 0, easing = Tokens.accelerate))
				last = ""
				model.voiceOrigin = null
			}
		}
		val view = LocalView.current
		val bg = Tokens.bg
		val accent = Tokens.accent
		Box(Modifier.fillMaxSize().drawWithContent {
			if (!drawn) drawn = true
			val at = IntArray(2).also(view::getLocationOnScreen)
			val origin = model.voiceOrigin?.let { Offset(it.x - at[0], it.y - at[1]) } ?: Offset(size.width / 2, size.height)
			val far = maxOf(origin.getDistance(), (origin - Offset(size.width, 0f)).getDistance(),
				(origin - Offset(0f, size.height)).getDistance(), (origin - Offset(size.width, size.height)).getDistance())
			val start = 30.dp.toPx()
			val radius = start + (far - start) * reveal.value
			// The list behind settles back a little, so the edge of the page stays visible on the same white.
			drawRect(Color.Black, alpha = .14f * reveal.value)
			// It leaves the button in the button's color and becomes the page on the way.
			drawCircle(lerp(accent, bg, ((reveal.value - .1f) / .5f).coerceIn(0f, 1f)), radius, origin)
			clipPath(Path().apply { addOval(Rect(origin, radius)) }) { this@drawWithContent.drawContent() }
		}) {
			AnimatedContent(review, Modifier.fillMaxSize().systemBarsPadding().imePadding()
				// Gone at once when it closes: the lines are cleared with the save, and an empty review should not show.
				.graphicsLayer { alpha = if (open) content.value else 0f; translationY = (1 - content.value) * 12.dp.toPx() },
				transitionSpec = { fadeIn(tween(Tokens.normal, easing = Tokens.ease)) togetherWith fadeOut(tween(Tokens.fast)) }, label = "voice") {
				if (it) VoiceReview(model, state, initial, busy, add) else Listening(model, phase == "recording")
			}
		}
	}
}

@Composable
private fun Listening(model: PairModel, recording: Boolean) {
	val example = examples().let { list -> remember { list.indices.random() }.let(list::get) }
	var seconds by remember { mutableLongStateOf(0L) }
	// The loudness of the last few seconds, newest last, and how far the newest bar has slid in.
	// Starts as silence, so the line is there from the first moment.
	val levels = remember { mutableStateListOf<Float>().apply { repeat(96) { add(0f) } } }
	val slide = remember { Animatable(1f) }
	LaunchedEffect(recording) {
		while (recording) {
			levels.add(model.voiceLevel())
			levels.removeAt(0)
			seconds = (SystemClock.elapsedRealtime() - model.voiceStart) / 1000
			slide.snapTo(0f)
			launch { slide.animateTo(1f, tween(60, easing = LinearEasing)) }
			delay(60)
		}
	}
	val pulse by rememberInfiniteTransition(label = "dot").animateFloat(1f, .3f,
		infiniteRepeatable(tween(700, easing = Tokens.ease), RepeatMode.Reverse), label = "dot")
	Column(Modifier.fillMaxSize().padding(horizontal = Tokens.s28)) {
		Column(Modifier.weight(1f).fillMaxWidth(), Arrangement.Center) {
			if (recording) {
				Text(tr("Zum Beispiel", "For example"), color = Tokens.muted, style = MaterialTheme.typography.labelLarge)
				Text(example, Modifier.padding(top = Tokens.s12), color = Tokens.muted,
					style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold))
				Waveform(levels, { slide.value }, Modifier.padding(top = Tokens.s32).fillMaxWidth().height(Tokens.s40))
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
			Box(Modifier.size(Tokens.s64).alpha(if (recording) 1f else .4f).clip(CircleShape).background(Tokens.brand)
				.clickable(recording, role = Role.Button, onClick = model::sendVoice), contentAlignment = Alignment.Center) {
				Icon(painterResource(R.drawable.ic_arrow_up), tr("Fertig", "Done"), Modifier.size(Tokens.s26), tint = Tokens.onBrand)
			}
		}
	}
}

// The voice as it comes in: thin bars that enter on the right in the partner color and fade to the left into the accent.
// Silence leaves a dotted line. Square root and some gain, so speech at arm's length still moves them.
@Composable
private fun Waveform(levels: List<Float>, slide: () -> Float, modifier: Modifier) {
	val older = Tokens.accent
	val newer = Tokens.partner
	Canvas(modifier.clipToBounds().clearAndSetSemantics {}) {
		val bar = 3.dp.toPx()
		val pitch = bar * 2
		val count = (size.width / pitch).toInt() + 2
		val brush = Brush.horizontalGradient(listOf(older, newer), 0f, size.width)
		val offset = (1 - slide()) * pitch
		for (i in 0 until minOf(count, levels.size)) {
			val level = (sqrt(levels[levels.size - 1 - i].coerceIn(0f, 1f)) * 1.6f).coerceAtMost(1f)
			val height = bar + (size.height - bar) * level
			val x = size.width - bar - i * pitch + offset
			drawRoundRect(brush, Offset(x, (size.height - height) / 2), Size(bar, height), CornerRadius(bar / 2),
				alpha = (1f - i.toFloat() / count).coerceAtLeast(0f))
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
				val parsed = parseTask(text, state.projects + Project(0, inbox), now, state.sections, initial.p, lang = java.util.Locale.getDefault().language)
				// A row like in the list: the circle in the color of the priority, the divider below the title.
				Row(Modifier.fillMaxWidth().drawBehind {
					drawRect(line, Offset(Tokens.s20.toPx(), size.height - Tokens.s1.toPx()), Size(size.width, Tokens.s1.toPx()))
				}.padding(start = Tokens.s8, end = Tokens.s8), verticalAlignment = Alignment.CenterVertically) {
					Box(Modifier.size(Tokens.s48), contentAlignment = Alignment.Center) {
						Box(Modifier.size(Tokens.s20).border(Tokens.ring, priorityColor(parsed.priority ?: 4), CircleShape))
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
			PairButton({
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

internal enum class KeyMode { Keep, Replace, Remove }

// Whether two addresses reach the same service, as the server decides whether a saved key stays.
internal fun sameService(before: String, after: String): Boolean {
	if (after.isBlank()) return false
	fun origin(url: String) = runCatching {
		val u = java.net.URI(url.trim())
		val scheme = u.scheme?.lowercase()
		val port = if (u.port != -1) u.port else if (scheme == "https") 443 else 80
		"$scheme://${u.host?.lowercase()}:$port"
	}.getOrNull()
	// An unreadable address is refused on save.
	return origin(after)?.let { it == origin(before) } ?: true
}

// A saved key in one line instead of an empty field: it says so and offers to replace or remove it.
// [moved]: the address now points to another service, which drops the key on save.
@Composable
private fun SavedKey(mode: KeyMode, moved: Boolean, enabled: Boolean, change: (KeyMode) -> Unit) {
	val gone = mode == KeyMode.Remove || moved
	val color = if (gone) Tokens.danger else Tokens.ink
	val shape = RoundedCornerShape(Tokens.fieldRadius)
	Row(Modifier.fillMaxWidth().heightIn(min = Tokens.fieldHeight).background(Tokens.ink.copy(alpha = .06f), shape)
		.padding(start = Tokens.fieldPadding, end = Tokens.s4), Arrangement.spacedBy(Tokens.s8), Alignment.CenterVertically) {
		Icon(painterResource(if (gone) R.drawable.ic_trash2 else R.drawable.ic_key_round), null, Modifier.size(Tokens.s16), tint = color)
		Text(when {
			moved -> tr("Wird mit der neuen Adresse entfernt", "Removed with the new address")
			gone -> tr("Wird beim Speichern entfernt", "Removed when you save")
			else -> tr("Gespeichert", "Saved")
		}, Modifier.weight(1f).padding(vertical = Tokens.s10).semantics { liveRegion = LiveRegionMode.Polite }, color = color,
			fontWeight = FontWeight.Medium)
		TextButton({ change(if (mode == KeyMode.Remove) KeyMode.Keep else KeyMode.Replace) }, enabled = enabled) {
			Text(when {
				mode == KeyMode.Remove -> tr("Rückgängig", "Undo")
				moved -> tr("Neuer Schlüssel", "New key")
				else -> tr("Ersetzen", "Replace")
			}, color = Tokens.ink)
		}
		if (!gone) TextButton({ change(KeyMode.Remove) }, enabled = enabled) { Text(tr("Entfernen", "Remove"), color = Tokens.ink) }
	}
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
	// A saved key is kept, replaced by a new one, or removed on save.
	var keyMode by remember { mutableStateOf(KeyMode.Keep) }
	// The address the saved key belongs to.
	var savedUrl by remember { mutableStateOf("") }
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
		savedUrl = url
		key = ""
		keyMode = if (keySet) KeyMode.Keep else KeyMode.Replace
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
	fun save() {
		// A suggestion counts only where it is shown; otherwise the fields say what is used.
		val chosen = presets.find { it.first == choice }?.takeIf { suggested }
		perform {
			read(Repo.online("voiceSettings", buildJsonObject {
				put("save", true)
				put("url", url.trim())
				put("key", if (keyMode == KeyMode.Replace) key.trim() else "")
				put("transcribe", (chosen?.second ?: transcribe).trim())
				put("model", (chosen?.third ?: model).trim())
				put("clearKey", keyMode == KeyMode.Remove)
			}))
			// The microphone shows up with the next state.
			try { Repo.refresh() } catch (e: CancellationException) { throw e } catch (_: Exception) {}
			dismiss()
		}
	}
	FullScreenForm(tr("Spracheingabe", "Voice input"), dismiss, tr("Speichern", "Save"), enabled, ::save, !busy) {
		Text(tr("Ein Dienst mit OpenAI-kompatibler Schnittstelle erkennt die Sprache und macht daraus Aufgaben. Die Einstellung gilt für alle Konten auf diesem Server.",
			"A service with an OpenAI-compatible API recognizes the speech and turns it into tasks. The setting applies to every account on this server."),
			color = Tokens.muted, style = MaterialTheme.typography.bodyMedium)
		PairField(url, { url = it }, Modifier.fillMaxWidth(), singleLine = true, enabled = enabled, title = tr("Basis-URL", "Base URL"),
			placeholder = { Text("https://openrouter.ai/api/v1") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
		if (keySet && keyMode != KeyMode.Replace) {
			Column {
				Text(tr("API-Schlüssel", "API key"), Modifier.padding(bottom = Tokens.s6), color = Tokens.muted, style = MaterialTheme.typography.labelLarge)
				SavedKey(keyMode, !sameService(savedUrl, url), enabled) { keyMode = it; key = "" }
			}
		} else {
			val focus = remember { FocusRequester() }
			// Opened by "Replace": the field takes the keyboard right away.
			if (keySet) LaunchedEffect(Unit) { focus.requestFocus() }
			PairField(key, { key = it }, Modifier.fillMaxWidth().focusRequester(focus), singleLine = true, enabled = enabled,
				visualTransformation = PasswordVisualTransformation(),
				title = if (keySet) tr("Neuer API-Schlüssel", "New API key") else tr("API-Schlüssel", "API key"),
				trailingIcon = if (keySet) { {
					IconButton({ keyMode = KeyMode.Keep; key = "" }, enabled = enabled) {
						Icon(painterResource(R.drawable.ic_x), tr("Gespeicherten Schlüssel behalten", "Keep the saved key"), Modifier.size(Tokens.s20))
					}
				} } else null)
		}
		FormHeading(tr("Modelle", "Models"))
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
				title = tr("Transkriptionsmodell (optional)", "Transcription model (optional)"),
				supportingText = { Text(tr("Leer lassen, wenn das Aufgabenmodell Audio selbst versteht.", "Leave empty if the task model understands audio itself.")) })
			PairField(model, { model = it; choice = "" }, Modifier.fillMaxWidth(), singleLine = true, enabled = enabled,
				title = tr("Aufgabenmodell", "Task model"))
		}
		if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
		if (error.isNotEmpty()) Text(error, color = Tokens.danger)
	}
}
