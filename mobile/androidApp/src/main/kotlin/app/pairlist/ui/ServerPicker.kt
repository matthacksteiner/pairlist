package app.pairlist.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.*
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import app.pairlist.R
import app.pairlist.Repo
import app.pairlist.shared.normalizeServer
import kotlinx.coroutines.launch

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

@Composable
fun ServerPicker() {
	var input by remember { mutableStateOf("") }
	var invalid by remember { mutableStateOf(false) }
	val scope = rememberCoroutineScope()
	Welcome(stringResource(R.string.ui_your_pairlist_server)) {
		Text(stringResource(R.string.ui_only_connect_to_your_own_trusted_server))
		PairField(input, { input = it; invalid = false }, Modifier.fillMaxWidth(), singleLine = true,
			label = { Text(stringResource(R.string.server_address)) }, placeholder = { Text("https://") },
			isError = invalid, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
		if (invalid) Text(stringResource(R.string.error_invalid_server), color = Tokens.danger)
		AccentButton(stringResource(R.string.text_continue)) {
			val server = normalizeServer(input)
			if (server == null) invalid = true
			else scope.launch { runCatching { Repo.changeServer(server) }.onFailure { invalid = true } }
		}
	}
}
