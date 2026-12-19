package app.pairlist.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import app.pairlist.R
import app.pairlist.Repo
import kotlinx.coroutines.*
import kotlinx.serialization.json.*

@Composable
fun Auth() {
	var register by remember { mutableStateOf(false) }
	var reset by remember { mutableStateOf(false) }
	val scope = rememberCoroutineScope()
	Welcome {
		Toss(register, back = { from, to -> from && !to }) { creating ->
			Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Tokens.s12)) {
				StageTitle(stringResource(if (creating) R.string.create_your_account else R.string.welcome_back))
				Credentials(if (creating) "register" else "login")
				if (!creating) StageLink(stringResource(R.string.forgot_password)) { reset = true }
				StageLink(stringResource(if (creating) R.string.already_registered_sign_in else R.string.have_an_invitation_create_account)) {
					register = !register
				}
				StageLink(stringResource(R.string.change_server)) { scope.launch { Repo.changeServer("") } }
			}
		}
	}
	if (reset) FullScreenForm(stringResource(R.string.reset_password), { reset = false }) { Credentials("reset") }
}

@Composable
private fun Credentials(action: String) {
	var name by remember { mutableStateOf("") }
	var password by remember { mutableStateOf("") }
	var code by remember { mutableStateOf("") }
	var busy by remember { mutableStateOf(false) }
	var error by remember { mutableStateOf("") }
	val context = LocalContext.current
	val scope = rememberCoroutineScope()
	fun submit() {
		if (busy || (action != "login" && code.isBlank())) return
		error = when {
			!Regex("[A-Za-z0-9._-]{2,32}").matches(name.trim()) -> "Use 2–32 letters, numbers, dots, underscores or dashes"
			password.length !in 10..200 -> "Use 10–200 characters for your password"
			else -> ""
		}
		if (error.isEmpty()) scope.launch {
			busy = true
			try {
				Repo.signIn(action, buildJsonObject {
					put("name", name.trim())
					put("password", password)
					if (action != "login") put("code", code.trim())
				})
			} catch (e: CancellationException) {
				throw e
			} catch (e: Exception) {
				error = e.message ?: "Request failed"
			} finally { busy = false }
		}
	}
	PairField(name, { name = it }, Modifier.fillMaxWidth().background(paper, RoundedCornerShape(Tokens.fieldRadius)).semantics { contentType = ContentType.Username },
		singleLine = true, label = { Text(stringResource(R.string.username)) },
		keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, capitalization = KeyboardCapitalization.None,
			imeAction = ImeAction.Next))
	PairField(password, { password = it }, Modifier.fillMaxWidth().background(paper, RoundedCornerShape(Tokens.fieldRadius)).semantics {
		contentType = if (action == "login") ContentType.Password else ContentType.NewPassword
	}, singleLine = true, visualTransformation = PasswordVisualTransformation(),
		keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, capitalization = KeyboardCapitalization.None,
			keyboardType = KeyboardType.Password, imeAction = if (action == "login") ImeAction.Done else ImeAction.Next),
		keyboardActions = KeyboardActions(onDone = { submit() }),
		label = { Text(stringResource(if (action == "reset") R.string.new_password else R.string.password)) })
	if (action != "login") PairField(code, { code = it }, Modifier.fillMaxWidth().background(paper, RoundedCornerShape(Tokens.fieldRadius)), singleLine = true,
		keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, capitalization = KeyboardCapitalization.None,
			imeAction = ImeAction.Done),
		keyboardActions = KeyboardActions(onDone = { submit() }),
		label = { Text(stringResource(if (action == "reset") R.string.recovery_code else R.string.invitation_code)) })
	if (error.isNotEmpty()) Text(errorText(context, error), color = Tokens.danger)
	val submitLabel = when (action) {
		"register" -> R.string.create_account
		"reset" -> R.string.reset_password
		else -> R.string.sign_in
	}
	AccentButton(stringResource(submitLabel), !busy && (action == "login" || code.isNotBlank())) { submit() }
}
