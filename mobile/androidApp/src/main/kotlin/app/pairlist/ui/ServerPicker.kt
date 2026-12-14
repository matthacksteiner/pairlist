package app.pairlist.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.*
import androidx.compose.ui.text.input.KeyboardType
import app.pairlist.R
import app.pairlist.Repo
import app.pairlist.shared.normalizeServer
import kotlinx.coroutines.launch

@Composable
internal fun Welcome(title: String, content: @Composable ColumnScope.() -> Unit) {
	val scope = rememberCoroutineScope()
	Column(Modifier.widthIn(max = Tokens.maxFormWidth).fillMaxWidth().verticalScroll(rememberScrollState())
		.padding(Tokens.s24), verticalArrangement = Arrangement.spacedBy(Tokens.s12)) {
		Row(verticalAlignment = Alignment.CenterVertically) {
			Text("Pairlist", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
			for (language in listOf("de", "en")) {
				TextButton({ scope.launch { changeLanguage(language) } }) { Text(language.uppercase()) }
			}
		}
		Spacer(Modifier.height(Tokens.s24))
		Image(painterResource(R.drawable.ic_logo), null, Modifier.size(Tokens.s56))
		Text(title, style = MaterialTheme.typography.headlineMedium)
		content()
	}
}

@Composable
internal fun YellowButton(label: String, enabled: Boolean = true, onClick: () -> Unit) {
	Button(onClick, Modifier.fillMaxWidth().heightIn(min = Tokens.s50), enabled,
		colors = ButtonDefaults.buttonColors(containerColor = Tokens.accent, contentColor = Tokens.onAccent)) {
		Text(label, style = MaterialTheme.typography.titleMedium)
	}
}

@Composable
fun ServerPicker() {
	var input by remember { mutableStateOf("") }
	var invalid by remember { mutableStateOf(false) }
	val scope = rememberCoroutineScope()
	Welcome(tr("Dein Pairlist-Server", "Your Pairlist server")) {
		Text(tr("Verbinde dich nur mit deinem eigenen Server.", "Only connect to your own trusted server."))
		OutlinedTextField(input, { input = it; invalid = false }, Modifier.fillMaxWidth(), singleLine = true,
			label = { Text(stringResource(R.string.server_address)) }, placeholder = { Text("https://") },
			isError = invalid, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
		if (invalid) Text(stringResource(R.string.error_invalid_server), color = Tokens.danger)
		YellowButton(stringResource(R.string.text_continue)) {
			val server = normalizeServer(input)
			if (server == null) invalid = true
			else scope.launch { runCatching { Repo.changeServer(server) }.onFailure { invalid = true } }
		}
	}
}
