package app.pairlist.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.*
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import app.pairlist.R
import app.pairlist.Repo
import app.pairlist.shared.normalizeServer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.io.IOException

// The name with its marker stroke and the language on top, the step below.
@Composable
internal fun Welcome(content: @Composable ColumnScope.() -> Unit) {
	val scope = rememberCoroutineScope()
	// Without a translation the app shows English.
	val current = LocalConfiguration.current.locales[0].language.takeIf { code -> languages.any { it.first == code } } ?: "en"
	var open by remember { mutableStateOf(false) }
	Column(Modifier.widthIn(max = Tokens.maxFormWidth).fillMaxSize().padding(horizontal = Tokens.s24)) {
		Row(Modifier.padding(top = Tokens.s24), verticalAlignment = Alignment.CenterVertically) {
			Wordmark()
			Spacer(Modifier.weight(1f))
			// One button with the current language: six would crowd the name out on a phone.
			Box {
				TextButton({ open = true }, colors = ButtonDefaults.textButtonColors(contentColor = Tokens.ink)) {
					Text(languages.first { it.first == current }.second)
					Icon(painterResource(R.drawable.ic_chevron_right), null, Modifier.padding(start = Tokens.s6).size(Tokens.s16).rotate(90f))
				}
				DropdownMenu(open, { open = false }) {
					for ((language, name) in languages) DropdownMenuItem({ Text(name) }, { open = false; scope.launch { changeLanguage(language) } },
						trailingIcon = { if (language == current) Icon(painterResource(R.drawable.ic_check), null, Modifier.size(Tokens.s18)) })
				}
			}
		}
		// The name stays put while the steps change below it, each in the middle of what is left.
		BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
			Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = maxHeight).padding(vertical = Tokens.s24),
				verticalArrangement = Arrangement.Center, content = content)
		}
	}
}

// The title of a step on the yellow.
@Composable
internal fun StageTitle(text: String) {
	Text(text, Modifier.padding(bottom = Tokens.s16), style = MaterialTheme.typography.headlineMedium)
}

// The one action of a step: a navy pill with an arrow that sinks under the finger.
@Composable
internal fun AccentButton(label: String, enabled: Boolean = true, onClick: () -> Unit) {
	val haptics = LocalHapticFeedback.current
	val interaction = remember { MutableInteractionSource() }
	val sink = interaction.sink()
	val drop = with(LocalDensity.current) { Tokens.s2.toPx() }
	Row(Modifier.fillMaxWidth().heightIn(min = Tokens.s52).graphicsLayer {
		translationY = sink * drop
		scaleX = 1f - .02f * sink
		scaleY = 1f - .02f * sink
	}.clip(CircleShape).background(if (enabled) Tokens.accent else Tokens.accent.copy(alpha = .4f))
		.clickable(interaction, null, enabled, role = Role.Button) { haptics.performHapticFeedback(HapticFeedbackType.VirtualKey); onClick() }
		.padding(horizontal = Tokens.s24), horizontalArrangement = Arrangement.spacedBy(Tokens.s12, Alignment.CenterHorizontally),
		verticalAlignment = Alignment.CenterVertically) {
		Text(label, color = Tokens.onAccent, style = MaterialTheme.typography.titleMedium)
		Icon(painterResource(R.drawable.ic_arrow_left), null, Modifier.size(Tokens.s20).rotate(180f), tint = Tokens.onAccent)
	}
}

// One way to use Pairlist, as a white card to tap. It straightens and sinks under the finger.
@Composable
private fun Choice(title: String, text: String, tilt: Float, order: Int, enabled: Boolean, glyph: @Composable () -> Unit, onClick: () -> Unit) {
	val haptics = LocalHapticFeedback.current
	val interaction = remember { MutableInteractionSource() }
	val sink = interaction.sink()
	PaperCard(Modifier.fillMaxWidth().clickable(interaction, null, enabled, role = Role.Button) {
		haptics.performHapticFeedback(HapticFeedbackType.VirtualKey)
		onClick()
	}.graphicsLayer {
		scaleX = 1f - .03f * sink
		scaleY = 1f - .03f * sink
	}, tilt, order, sink, land = true) {
		Row(Modifier.padding(Tokens.s20), horizontalArrangement = Arrangement.spacedBy(Tokens.s16), verticalAlignment = Alignment.CenterVertically) {
			Box(Modifier.size(Tokens.s48).background(Tokens.ink, RoundedCornerShape(Tokens.surfaceRadius)), contentAlignment = Alignment.Center) { glyph() }
			Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Tokens.s2)) {
				Text(title, color = Tokens.ink, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold))
				Text(text, color = sceneMuted, style = MaterialTheme.typography.bodyMedium)
			}
			Box(Modifier.size(Tokens.s40).background(sceneMark, CircleShape), contentAlignment = Alignment.Center) {
				Icon(painterResource(R.drawable.ic_arrow_left), null, Modifier.size(Tokens.s20).rotate(180f), tint = Tokens.ink)
			}
		}
	}
}

// A phone, drawn: the app itself without a server.
@Composable
private fun PhoneGlyph() {
	val color = sceneMark
	Canvas(Modifier.size(Tokens.s24)) {
		val w = size.width
		val stroke = Stroke(w / 12, cap = StrokeCap.Round)
		drawRoundRect(color, Offset(w * .25f, w * .08f), Size(w * .5f, w * .84f), CornerRadius(w * .1f), style = stroke)
		drawLine(color, Offset(w * .44f, w * .78f), Offset(w * .56f, w * .78f), w / 12, StrokeCap.Round)
	}
}

// The ways to run a server, in the project's README.
private const val SETUP_GUIDE = "https://github.com/matthacksteiner/pairlist#three-ways-to-run-it"

@Composable
fun ServerPicker(initialError: String = "", onReady: () -> Unit = {}) {
	var connecting by rememberSaveable { mutableStateOf(false) }
	var input by rememberSaveable { mutableStateOf("") }
	var invalid by rememberSaveable { mutableStateOf(false) }
	var busy by remember { mutableStateOf(false) }
	var error by rememberSaveable { mutableStateOf(initialError) }
	var selectedImport by rememberSaveable { mutableStateOf<Uri?>(null) }
	val context = LocalContext.current
	val scope = rememberCoroutineScope()
	val pickImport = rememberLauncherForActivityResult(OpenDocument()) { selectedImport = it }
	val links = LocalUriHandler.current
	fun useLocal(import: Uri? = null) {
		busy = true
		scope.launch {
			try {
				if (import != null) Repo.importData(context, recover = true) {
					context.contentResolver.openInputStream(import) ?: throw IOException("File unavailable")
				}
				Repo.startLocal()
				onReady()
			} catch (e: CancellationException) {
				throw e
			} catch (e: Exception) {
				error = errorText(context, e.message ?: "Request failed")
			} finally { busy = false }
		}
	}
	BackHandler(connecting || busy) { if (!busy) connecting = false }
	Welcome {
		Toss(connecting, back = { from, to -> from && !to }) { server ->
			Column(Modifier.fillMaxWidth()) {
				if (server) {
					StageTitle(stringResource(R.string.ui_your_pairlist_server))
					Column(verticalArrangement = Arrangement.spacedBy(Tokens.s12)) {
						Text(stringResource(R.string.ui_only_connect_to_your_own_trusted_server))
						PairField(input, { input = it; invalid = false }, Modifier.fillMaxWidth().background(paper, RoundedCornerShape(Tokens.fieldRadius)), singleLine = true,
							label = { Text(stringResource(R.string.server_address)) }, placeholder = { Text("https://") },
							isError = invalid, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
						if (invalid) Text(stringResource(R.string.error_invalid_server), color = Tokens.danger)
						AccentButton(stringResource(R.string.text_continue), !busy) {
							val address = normalizeServer(input)
							if (address == null) invalid = true
							else {
								busy = true
								scope.launch {
									try {
										Repo.changeServer(address)
										onReady()
									} catch (e: CancellationException) {
										throw e
									} catch (_: Exception) {
										invalid = true
									} finally { busy = false }
								}
							}
						}
						StageLink(stringResource(R.string.ui_skip_use_on_phone), !busy) { useLocal() }
						// For people who found the app before the project: where a server comes from.
						Text(stringResource(R.string.ui_no_server_yet), Modifier.padding(top = Tokens.s16), color = Tokens.muted)
						StageLink(stringResource(R.string.ui_how_to_set_up_server)) { links.openUri(SETUP_GUIDE) }
						StageLink(stringResource(R.string.back), !busy) { connecting = false }
					}
				} else {
					StageTitle(stringResource(R.string.ui_how_to_use))
					if (error.isNotEmpty()) {
						Text(error, color = Tokens.danger)
						StageLink(stringResource(R.string.ui_import_data), !busy) { pickImport.launch(arrayOf("*/*")) }
					}
					Box(Modifier.fillMaxWidth().heightIn(min = Tokens.stageChoices), contentAlignment = Alignment.Center) {
						// The drawing from the website around the two cards, with room above and below so it shows.
						Drawing(Modifier.matchParentSize().scale(1.2f))
						Column(verticalArrangement = Arrangement.spacedBy(Tokens.s24)) {
							Choice(stringResource(R.string.ui_use_on_this_device), stringResource(R.string.ui_local_tasks_stay_on_phone),
								-2.5f, 0, !busy, { PhoneGlyph() }) { useLocal() }
							Choice(stringResource(R.string.ui_with_my_server), stringResource(R.string.ui_server_syncs), 2f, 1, !busy, {
								Icon(painterResource(R.drawable.ic_server), null, Modifier.size(Tokens.s24), tint = sceneMark)
							}) { connecting = true }
						}
					}
				}
			}
		}
	}
	selectedImport?.let { uri ->
		ConfirmEdit(stringResource(R.string.ui_confirm_import_data), stringResource(R.string.ui_import_data),
			{ selectedImport = null }) {
			selectedImport = null
			useLocal(uri)
		}
	}
}
