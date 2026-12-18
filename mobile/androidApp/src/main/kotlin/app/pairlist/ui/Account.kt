package app.pairlist.ui

import android.Manifest
import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.appcompat.app.AppCompatDelegate
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import app.pairlist.R
import app.pairlist.Repo
import app.pairlist.shared.normalizeServer
import app.pairlist.setLiveService
import app.pairlist.shared.State
import app.pairlist.shared.watched
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*

private fun Context.needsNotifications() = Build.VERSION.SDK_INT >= 33 &&
	checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED

// An action of the account: a row with its icon, starting at the edge of the text around it.
@Composable
private fun Act(icon: Int, name: String, enabled: Boolean = true, color: Color = Tokens.ink, click: () -> Unit) =
	Row(Modifier.fillMaxWidth().clickable(enabled, role = Role.Button, onClick = click).heightIn(min = Tokens.s48).alpha(if (enabled) 1f else .38f),
		verticalAlignment = Alignment.CenterVertically) {
		Icon(painterResource(icon), null, Modifier.size(Tokens.s22), tint = color)
		Text(name, Modifier.padding(start = Tokens.s16), color = color)
	}

// A setting: its name on the left and the choice on the right, which opens the others.
@Composable
private fun <T> Setting(label: String, selected: T, options: List<Pair<T, String>>, change: (T) -> Unit) {
	var expanded by remember { mutableStateOf(false) }
	Row(Modifier.fillMaxWidth().clickable(role = Role.DropdownList) { expanded = true }.heightIn(min = Tokens.s48), verticalAlignment = Alignment.CenterVertically) {
		Text(label, Modifier.weight(1f))
		Box {
			Row(verticalAlignment = Alignment.CenterVertically) {
				Text(options.firstOrNull { it.first == selected }?.second.orEmpty(), color = Tokens.muted)
				Icon(painterResource(R.drawable.ic_chevron_right), null, Modifier.padding(start = Tokens.s6).size(Tokens.s16).rotate(90f), tint = Tokens.muted)
			}
			DropdownMenu(expanded, { expanded = false }) {
				for ((value, name) in options) DropdownMenuItem({ Text(name) }, { expanded = false; change(value) },
					trailingIcon = { if (value == selected) Icon(painterResource(R.drawable.ic_check), null, Modifier.size(Tokens.s18)) })
			}
		}
	}
}

// As a row with its icon in the account, as a plain button below the reminders of a task.
@Composable
internal fun EnableReminders(row: Boolean = false) {
	val context = LocalContext.current
	val enabled = tr("Benachrichtigungen aktiviert", "Reminders enabled")
	val denied = tr("Benachrichtigungen in den Einstellungen erlauben", "Allow notifications in settings")
	fun exact() {
		if (Build.VERSION.SDK_INT >= 31 && context.getSystemService(AlarmManager::class.java)?.canScheduleExactAlarms() == false) {
			val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:" + context.packageName))
			try {
				context.startActivity(intent)
			} catch (_: android.content.ActivityNotFoundException) {
				context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, intent.data))
			}
		} else Toast.makeText(context, enabled, Toast.LENGTH_SHORT).show()
	}
	val permission = rememberLauncherForActivityResult(RequestPermission()) {
		if (it) exact() else Toast.makeText(context, denied, Toast.LENGTH_SHORT).show()
	}
	val name = tr("Erinnerungen aktivieren", "Enable reminders")
	val click = {
		if (Build.VERSION.SDK_INT >= 33 && context.needsNotifications()) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
		else exact()
	}
	if (row) Act(R.drawable.ic_bell, name, click = click) else TextButton(click) { Text(name) }
}

@Composable
fun Account(state: State, onClose: () -> Unit, onTodoist: () -> Unit, message: (String) -> Unit) {
	val settings by Repo.settings.collectAsState()
	val status by Repo.status.collectAsState()
	val context = LocalContext.current
	val scope = rememberCoroutineScope()
	var busy by remember { mutableStateOf(false) }
	// The recovery password is deliberately not saved across recreation.
	var dialog by rememberSaveable { mutableStateOf("") }
	var password by remember { mutableStateOf("") }
	var code by rememberSaveable { mutableStateOf("") }
	var error by rememberSaveable { mutableStateOf("") }
	fun dismiss() {
		password = ""
		code = ""
		dialog = ""
		error = ""
	}
	fun perform(action: suspend () -> Unit) {
		if (busy) return
		busy = true
		scope.launch {
			try {
				action()
			} catch (e: CancellationException) {
				throw e
			} catch (e: Exception) {
				// Under an open dialog the snackbar would sit behind the scrim, so the error goes into the dialog.
				val text = errorText(context, e.message ?: "Request failed")
				if (dialog.isNotBlank()) error = text else message(text)
			} finally { busy = false }
		}
	}
	fun live(on: Boolean) = perform {
		Repo.setLive(on)
		try {
			setLiveService(context, on)
		} catch (e: Exception) {
			if (on) Repo.setLive(false)
			throw e
		}
	}
	val denied = tr("Benachrichtigungen in den Einstellungen erlauben", "Allow notifications in settings")
	val permission = rememberLauncherForActivityResult(RequestPermission()) { if (it) live(true) else message(denied) }
	val recovery = tr("Wiederherstellungscode", "Recovery code")
	val invite = tr("Partner einladen", "Invite partner")
	val sync = tr("Bitte synchronisiere zuerst die offenen Änderungen.", "Sync pending changes before signing out.")
	Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().verticalScroll(rememberScrollState()).padding(Tokens.s16),
		verticalArrangement = Arrangement.spacedBy(Tokens.s8)) {
		BackTitle(state.me.name, !busy, onClose)
		Text(settings.server, color = Tokens.muted)
		HorizontalDivider()
		val system = tr("System", "System")
		// Android's own settings can change it too.
		Setting(tr("Sprache", "Language"), AppCompatDelegate.getApplicationLocales().toLanguageTags().take(2), listOf("" to system, "de" to "Deutsch", "en" to "English")) {
			perform { changeLanguage(it) }
		}
		ThemePicker(settings.theme) {
			perform {
				Repo.setTheme(it)
				// Sends it to the account's other devices.
				Repo.refresh()
			}
		}
		Setting(tr("Darstellung", "Appearance"), settings.appearance,
			listOf("system" to system, "light" to tr("Hell", "Light"), "dark" to tr("Dunkel", "Dark"))) {
			perform { Repo.setAppearance(it) }
		}
		Row(verticalAlignment = Alignment.CenterVertically) {
			Column(Modifier.weight(1f).padding(end = Tokens.s12)) {
				Text(tr("Live-Benachrichtigungen im Hintergrund", "Live background notifications"))
				Text(tr("Meldet sofort, wenn dir jemand eine Aufgabe zuweist. Sonst kann das 15 Minuten oder länger dauern. " +
					"Erinnerungen mit Uhrzeit brauchen das nicht. Dafür bleibt eine Benachrichtigung sichtbar, und der Akku hält kürzer.",
					"Tells you at once when someone assigns you a task. Otherwise that can take 15 minutes or longer. " +
						"Timed reminders do not need this. In return, one notification stays visible and the battery drains faster."),
					color = Tokens.muted, style = MaterialTheme.typography.bodySmall)
			}
			Switch(settings.live, { on ->
				if (on && Build.VERSION.SDK_INT >= 33 && context.needsNotifications()) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
				else live(on)
			}, enabled = !busy)
		}
		EnableReminders(true)
		Setting(tr("Schlummer-Pause", "When snoozed"), settings.snooze, listOf(
			5 to tr("5 Minuten", "5 minutes"), 15 to tr("15 Minuten", "15 minutes"), 30 to tr("30 Minuten", "30 minutes"), 60 to tr("1 Stunde", "1 hour"),
			360 to tr("6 Stunden", "6 hours"), 720 to tr("12 Stunden", "12 hours"), 1440 to tr("1 Tag", "1 day"),
		)) { perform { Repo.setSnooze(it) } }
		// The other person may have set a place this device cannot notice yet.
		if (watched(state).isNotEmpty()) EnablePlaces()
		HorizontalDivider()
		Act(R.drawable.ic_key_round, recovery, !busy) { dialog = "recovery" }
		Act(R.drawable.ic_list_plus, tr("Aus Todoist importieren", "Import from Todoist"), !busy, click = onTodoist)
		if (state.me.id == 1L) Act(R.drawable.ic_user_plus, invite, !busy) {
			perform {
				error = ""
				code = Repo.online("invite").jsonObject.getValue("code").jsonPrimitive.content
				dialog = "invite"
			}
		}
		if (state.me.id == 1L) Act(R.drawable.ic_mic, tr("Spracheingabe", "Voice input"), !busy) { dialog = "voice" }
		HorizontalDivider()
		Act(R.drawable.ic_server, tr("Server wechseln", "Change server"), !busy) { dialog = "server" }
		Act(R.drawable.ic_log_out, tr("Abmelden", "Sign out"), !busy, Tokens.danger) { if (status.pending > 0) message(sync) else perform { Repo.signOut() } }
		if (busy) LinearProgressIndicator()
		val build = remember {
			val info = context.packageManager.getPackageInfo(context.packageName, 0)
			"Build ${if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()} · ${info.versionName}"
		}
		Text(build, Modifier.padding(top = Tokens.s16), color = Tokens.muted, style = MaterialTheme.typography.bodySmall)
	}
	if (dialog == "server") ChangeServerDialog(settings.server, status.pending, ::dismiss)
	else if (dialog == "voice") VoiceSettings(::dismiss)
	else if (dialog.isNotBlank()) AlertDialog(onDismissRequest = { if (!busy) dismiss() }, title = {
		Text(if (dialog == "invite") invite else recovery)
	}, text = {
		if (code.isBlank()) Column(verticalArrangement = Arrangement.spacedBy(Tokens.s12)) {
			if (dialog == "recovery") Text(tr("Erstellt einen Einmalcode für ein Jahr. Der bisherige Code wird ungültig.",
				"Creates a one-use code valid for one year. This invalidates any previous code."))
			OutlinedTextField(password, { password = it }, singleLine = true,
				visualTransformation = PasswordVisualTransformation(), label = { Text(tr("Passwort", "Password")) })
			if (error.isNotEmpty()) Text(error, color = Tokens.danger)
		}
		else Column(verticalArrangement = Arrangement.spacedBy(Tokens.s12)) {
			Text(if (dialog == "invite") tr(
				"Gib diesen Einmalcode privat weiter. Er läuft in 24 Stunden ab. Teile nach der Registrierung ein Projekt mit dem Benutzernamen.",
				"Share this one-use code privately. It expires in 24 hours. Once they register, share a project with their username."
			) else tr(
				"Speichere diesen Einmalcode in deinem Passwortmanager. Beim Zurücksetzen werden alle Geräte abgemeldet.",
				"Store this one-use code in your password manager. Resetting signs out every device."
			))
			SelectionContainer { Text(code, style = MaterialTheme.typography.titleLarge) }
		}
	}, confirmButton = {
		if (code.isNotBlank()) Button(::dismiss) { Text(tr("Fertig", "Done")) }
		else Button({
			perform {
				error = ""
				val data = buildJsonObject { put("password", password) }
				password = ""
				code = Repo.online("recovery", data).jsonObject.getValue("code").jsonPrimitive.content
			}
		}, enabled = !busy && password.isNotEmpty()) { Text(tr("Code erstellen", "Create code")) }
	}, dismissButton = {
		if (code.isBlank()) TextButton(::dismiss, enabled = !busy) { Text(tr("Abbrechen", "Cancel")) }
	})
}

// The session stays until Connect, so Cancel leaves everything as it was. Pending changes block it like sign-out.
@Composable
internal fun ChangeServerDialog(current: String, pending: Int, dismiss: () -> Unit) {
	val scope = rememberCoroutineScope()
	var server by rememberSaveable { mutableStateOf(current) }
	var invalid by rememberSaveable { mutableStateOf(false) }
	var busy by remember { mutableStateOf(false) }
	var error by remember { mutableStateOf("") }
	val sync = tr("Bitte synchronisiere zuerst die offenen Änderungen.", "Sync pending changes before changing server.")
	AlertDialog(onDismissRequest = { if (!busy) dismiss() },
		title = { Text(tr("Dein Pairlist-Server", "Your Pairlist server")) }, text = {
			Column(verticalArrangement = Arrangement.spacedBy(Tokens.s8)) {
				Text(tr("Verbinde dich nur mit deinem eigenen Server.", "Only connect to your own trusted server."))
				OutlinedTextField(server, { server = it; invalid = false; error = "" }, Modifier.fillMaxWidth(), singleLine = true,
					label = { Text(stringResource(R.string.server_address)) }, placeholder = { Text("https://") },
					isError = invalid, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
				if (invalid) Text(stringResource(R.string.error_invalid_server), color = Tokens.danger)
				if (error.isNotEmpty()) Text(error, color = Tokens.danger)
			}
		}, confirmButton = {
			Button({
				val next = normalizeServer(server)
				if (next == null) invalid = true
				else if (next == current) dismiss()
				else if (pending > 0) error = sync
				else {
					busy = true
					scope.launch {
						try {
							Repo.changeServer(next)
						} catch (e: CancellationException) {
							throw e
						} catch (_: Exception) {
							invalid = true
						} finally { busy = false }
					}
				}
			}, enabled = !busy && server.isNotBlank()) { Text(tr("Verbinden", "Connect")) }
		}, dismissButton = { TextButton(dismiss, enabled = !busy) { Text(tr("Abbrechen", "Cancel")) } })
}
