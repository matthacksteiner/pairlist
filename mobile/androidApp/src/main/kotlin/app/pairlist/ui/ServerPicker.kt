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
import androidx.compose.ui.draw.rotate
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

@Composable
internal fun Welcome(title: String, content: @Composable ColumnScope.() -> Unit) {
	val scope = rememberCoroutineScope()
	// Without a translation the app shows English.
	val current = LocalConfiguration.current.locales[0].language.takeIf { code -> languages.any { it.first == code } } ?: "en"
	var open by remember { mutableStateOf(false) }
	Column(Modifier.widthIn(max = Tokens.maxFormWidth).fillMaxWidth().verticalScroll(rememberScrollState())
		.padding(Tokens.s24), verticalArrangement = Arrangement.spacedBy(Tokens.s12)) {
		Row(verticalAlignment = Alignment.CenterVertically) {
			Text("Pairlist", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
			// One button with the current language: six would crowd the name out on a phone.
			Box {
				TextButton({ open = true }) {
					Text(languages.first { it.first == current }.second)
					Icon(painterResource(R.drawable.ic_chevron_right), null, Modifier.padding(start = Tokens.s6).size(Tokens.s16).rotate(90f))
				}
				DropdownMenu(open, { open = false }) {
					for ((language, name) in languages) DropdownMenuItem({ Text(name) }, { open = false; scope.launch { changeLanguage(language) } },
						trailingIcon = { if (language == current) Icon(painterResource(R.drawable.ic_check), null, Modifier.size(Tokens.s18)) })
				}
			}
		}
		Spacer(Modifier.height(Tokens.s24))
		Logo(Tokens.s56)
		Text(title, style = MaterialTheme.typography.headlineMedium)
		content()
	}
}

@Composable
internal fun AccentButton(label: String, enabled: Boolean = true, onClick: () -> Unit) {
	PairButton(onClick, Modifier.fillMaxWidth().heightIn(min = Tokens.s50), enabled,
		colors = ButtonDefaults.buttonColors(containerColor = Tokens.accent, contentColor = Tokens.onAccent)) {
		Text(label, style = MaterialTheme.typography.titleMedium)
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
	Welcome(stringResource(if (connecting) R.string.ui_your_pairlist_server else R.string.ui_how_to_use)) {
		if (connecting) {
			Text(stringResource(R.string.ui_only_connect_to_your_own_trusted_server))
			PairField(input, { input = it; invalid = false }, Modifier.fillMaxWidth(), singleLine = true,
				label = { Text(stringResource(R.string.server_address)) }, placeholder = { Text("https://") },
				isError = invalid, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
			if (invalid) Text(stringResource(R.string.error_invalid_server), color = Tokens.danger)
			AccentButton(stringResource(R.string.text_continue), !busy) {
				val server = normalizeServer(input)
				if (server == null) invalid = true
				else {
					busy = true
					scope.launch {
						try {
							Repo.changeServer(server)
							onReady()
						} catch (e: CancellationException) {
							throw e
						} catch (_: Exception) {
							invalid = true
						} finally { busy = false }
					}
				}
			}
			TextButton({ useLocal() }, Modifier.offset(x = -Tokens.s12), enabled = !busy) { Text(stringResource(R.string.ui_skip_use_on_phone)) }
			// For people who found the app before the project: where a server comes from.
			Text(stringResource(R.string.ui_no_server_yet), Modifier.padding(top = Tokens.s16), color = Tokens.muted)
			TextButton({ links.openUri(SETUP_GUIDE) }, Modifier.offset(x = -Tokens.s12)) { Text(stringResource(R.string.ui_how_to_set_up_server)) }
			TextButton({ connecting = false }, Modifier.offset(x = -Tokens.s12), enabled = !busy) { Text(stringResource(R.string.back)) }
		} else {
			Column(verticalArrangement = Arrangement.spacedBy(Tokens.s6)) {
				AccentButton(stringResource(R.string.ui_use_on_this_device), !busy) { useLocal() }
				Text(stringResource(R.string.ui_local_tasks_stay_on_phone), color = Tokens.muted, style = MaterialTheme.typography.bodyMedium)
			}
			if (error.isNotEmpty()) {
				Text(error, color = Tokens.danger)
				TextButton({ pickImport.launch(arrayOf("*/*")) }, enabled = !busy) {
					Text(stringResource(R.string.ui_import_data))
				}
			}
			Column(verticalArrangement = Arrangement.spacedBy(Tokens.s6)) {
				OutlinedButton({ connecting = true }, Modifier.fillMaxWidth().heightIn(min = Tokens.s50), enabled = !busy,
					shape = RoundedCornerShape(Tokens.controlRadius)) {
					Text(stringResource(R.string.ui_with_my_server), style = MaterialTheme.typography.titleMedium)
				}
				Text(stringResource(R.string.ui_server_syncs), color = Tokens.muted, style = MaterialTheme.typography.bodyMedium)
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
