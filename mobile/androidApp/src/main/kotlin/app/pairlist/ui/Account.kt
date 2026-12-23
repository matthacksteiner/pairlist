package app.pairlist.ui

import android.Manifest
import android.app.AlarmManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PersistableBundle
import android.provider.Settings
import android.widget.Toast
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import app.pairlist.R
import app.pairlist.Repo
import app.pairlist.Updates
import app.pairlist.shared.localOrigin
import app.pairlist.shared.normalizeServer
import app.pairlist.installed
import app.pairlist.looksForUpdates
import app.pairlist.setLiveService
import app.pairlist.shared.State
import app.pairlist.shared.watched
import app.pairlist.withoutUpdate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*
import java.io.IOException
import java.time.LocalDate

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

// What an account sees that cannot change a setting: its name and its state, read together.
@Composable
private fun Status(icon: Int, name: String, state: String) =
	Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.heightIn(min = Tokens.s48).padding(vertical = Tokens.s6),
		verticalAlignment = Alignment.CenterVertically) {
		Icon(painterResource(icon), null, Modifier.size(Tokens.s22), tint = Tokens.ink)
		Column(Modifier.padding(start = Tokens.s16)) {
			Text(name, color = Tokens.ink)
			Text(state, color = Tokens.muted, style = MaterialTheme.typography.bodySmall)
		}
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
	val enabled = stringResource(R.string.reminders_enabled)
	val denied = stringResource(R.string.ui_allow_notifications_in_settings)
	fun needsAlarms() = Build.VERSION.SDK_INT >= 31 && context.getSystemService(AlarmManager::class.java)?.canScheduleExactAlarms() == false
	fun exact() {
		if (needsAlarms()) {
			val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, ("package:" + context.packageName).toUri())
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
	// Only while something is missing; it is checked again when the user comes back from the system settings.
	var notifications by remember { mutableStateOf(context.needsNotifications()) }
	var alarms by remember { mutableStateOf(needsAlarms()) }
	LifecycleResumeEffect(Unit) {
		notifications = context.needsNotifications()
		alarms = needsAlarms()
		onPauseOrDispose {}
	}
	if (!notifications && !alarms) return
	// Notifications arrive, only not on time: name what is left.
	val name = stringResource(if (notifications) R.string.enable_reminders else R.string.allow_exact_reminders)
	val click = {
		if (Build.VERSION.SDK_INT >= 33 && notifications) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
		else exact()
	}
	// The button text lines up with the text around it.
	if (row) Act(R.drawable.ic_bell, name, click = click) else TextButton(click, Modifier.offset(x = -Tokens.s12)) { Text(name) }
}

@Composable
fun Account(state: State, onClose: () -> Unit, onTodoist: () -> Unit, message: (String) -> Unit) {
	val settings by Repo.settings.collectAsState()
	val status by Repo.status.collectAsState()
	val context = LocalContext.current
	val resources = LocalResources.current
	val haptics = LocalHapticFeedback.current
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
	val denied = stringResource(R.string.ui_allow_notifications_in_settings)
	val permission = rememberLauncherForActivityResult(RequestPermission()) { if (it) live(true) else message(denied) }
	val exported = stringResource(R.string.ui_data_exported)
	val imported = stringResource(R.string.ui_data_imported)
	val importLabel = stringResource(R.string.ui_import_data)
	var selectedImport by rememberSaveable { mutableStateOf<Uri?>(null) }
	suspend fun useFile(action: suspend () -> Unit) {
		try {
			action()
		} catch (_: IOException) {
			throw IOException("File unavailable")
		} catch (_: SecurityException) {
			throw IOException("File unavailable")
		}
	}
	val create = rememberLauncherForActivityResult(CreateDocument("application/octet-stream")) { uri ->
		if (uri != null && settings.local) perform {
			useFile {
				Repo.exportData(context) {
					context.contentResolver.openOutputStream(uri) ?: throw IOException("File unavailable")
				}
			}
			message(exported)
		}
	}
	val open = rememberLauncherForActivityResult(OpenDocument()) { uri ->
		if (settings.local) selectedImport = uri
	}
	val update = rememberUpdate(settings)
	var offered by rememberSaveable { mutableStateOf("") }
	var exportHint by remember { mutableStateOf(false) }
	LaunchedEffect(settings.local, state) {
		exportHint = settings.local && try {
			Repo.localExportHint(context)
		} catch (e: CancellationException) {
			throw e
		} catch (_: Exception) {
			false
		}
	}

	val recovery = stringResource(R.string.recovery_code)
	val invite = stringResource(R.string.invite_partner)
	val sync = stringResource(R.string.sync_pending_changes_before_signing_out)
	Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = Tokens.s20, vertical = Tokens.s16),
		verticalArrangement = Arrangement.spacedBy(Tokens.s8)) {
		BackTitle(if (settings.local) stringResource(R.string.ui_settings) else state.me.name, !busy, onClose)
		if (!settings.local) Text(settings.server, color = Tokens.muted)
		HorizontalDivider()
		val system = stringResource(R.string.system)
		// Android's own settings can change it too.
		Setting(stringResource(R.string.language), AppCompatDelegate.getApplicationLocales().toLanguageTags().take(2), listOf("" to system) + languages) {
			perform { changeLanguage(it) }
		}
		ThemePicker(settings.theme) {
			perform {
				Repo.setTheme(it)
				// Sends it to the account's other devices.
				Repo.refresh()
			}
		}
		Setting(stringResource(R.string.appearance), settings.appearance,
			listOf("system" to system, "light" to stringResource(R.string.light), "dark" to stringResource(R.string.dark))) {
			perform { Repo.setAppearance(it) }
		}
		if (!settings.local) Row(verticalAlignment = Alignment.CenterVertically) {
			Column(Modifier.weight(1f).padding(end = Tokens.s12)) {
				Text(stringResource(R.string.live_background_notifications))
				Text(stringResource(R.string.ui_live_notifications_hint),
					color = Tokens.muted, style = MaterialTheme.typography.bodySmall)
			}
			Switch(settings.live, { on ->
				// When Android asks first, its dialog answers the tap; Live may stay off.
				if (on && Build.VERSION.SDK_INT >= 33 && context.needsNotifications()) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
				else {
					haptics.performHapticFeedback(if (on) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
					live(on)
				}
			}, enabled = !busy)
		}
		EnableReminders(true)
		Setting(stringResource(R.string.ui_when_snoozed), settings.snooze, listOf(
			5 to stringResource(R.string.ui_5_minutes), 15 to stringResource(R.string.ui_15_minutes), 30 to stringResource(R.string.ui_30_minutes), 60 to stringResource(R.string.ui_1_hour),
			360 to stringResource(R.string.ui_6_hours), 720 to stringResource(R.string.ui_12_hours), 1440 to stringResource(R.string.ui_1_day),
		)) { perform { Repo.setSnooze(it) } }
		// The other person may have set a place this device cannot notice yet.
		if (watched(state).isNotEmpty()) EnablePlaces()
		HorizontalDivider()
		if (!settings.local) Act(R.drawable.ic_key_round, recovery, !busy) { dialog = "recovery" }
		Act(R.drawable.ic_list_plus, stringResource(R.string.import_from_todoist), !busy, click = onTodoist)
		Act(R.drawable.ic_gallery_vertical, stringResource(R.string.ui_show_introduction), !busy) { perform { Repo.setIntroDone(false) } }
		if (!settings.local && state.me.id == 1L) {
			Act(R.drawable.ic_user_plus, invite, !busy) {
				perform {
					error = ""
					code = Repo.online("invite").jsonObject.getValue("code").jsonPrimitive.content
					dialog = "invite"
				}
			}
		}
		if (settings.local || state.me.id == 1L) {
			Act(R.drawable.ic_mic, stringResource(R.string.ui_voice_input), !busy) { dialog = "voice" }
		} else {
			// The first account sets up the speech service for everyone on the server.
			Status(R.drawable.ic_mic, stringResource(R.string.ui_voice_input),
				stringResource(if (state.voice) R.string.ui_voice_set_up_on_server else R.string.ui_voice_first_account_sets_up))
		}
		HorizontalDivider()
		if (settings.local) {
			Act(R.drawable.ic_server, stringResource(R.string.ui_connect_to_a_server), !busy) { dialog = "server" }
			Act(R.drawable.ic_copy, stringResource(R.string.ui_export_data), !busy) {
				create.launch("pairlist-${LocalDate.now()}.pairlist")
			}
			if (exportHint) Text(stringResource(R.string.ui_backup_limit), color = Tokens.muted,
				style = MaterialTheme.typography.bodySmall)
			Act(R.drawable.ic_folder_input, importLabel, !busy) { open.launch(arrayOf("*/*")) }
		} else {
			Act(R.drawable.ic_server, stringResource(R.string.change_server), !busy) { dialog = "server" }
			Act(R.drawable.ic_log_out, stringResource(R.string.sign_out), !busy, Tokens.danger) { if (status.pending > 0) message(sync) else perform { Repo.signOut() } }
		}
		if (busy) LinearProgressIndicator()
		HorizontalDivider()
		if (update != null) Act(R.drawable.ic_download, stringResource(R.string.ui_update_available), !busy) { offered = settings.published }
		Act(R.drawable.ic_sparkles, stringResource(R.string.ui_whats_new), !busy) { dialog = "news" }
		if (looksForUpdates(context)) Act(R.drawable.ic_refresh_cw, stringResource(R.string.ui_look_for_updates_now), !busy) {
			perform {
				val found = Updates.look(context)
				val text = withoutUpdate(found, installed(context))
				if (text == null) offered = found.orEmpty() else message(resources.getString(text))
			}
		}
		if (looksForUpdates(context)) Row(verticalAlignment = Alignment.CenterVertically) {
			Column(Modifier.weight(1f).padding(end = Tokens.s12)) {
				Text(stringResource(R.string.ui_look_for_updates))
				Text(stringResource(R.string.ui_look_for_updates_hint), color = Tokens.muted, style = MaterialTheme.typography.bodySmall)
			}
			Switch(settings.updates, { on ->
				haptics.performHapticFeedback(if (on) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
				perform { Repo.setUpdates(on) }
			}, enabled = !busy)
		}
		val build = remember {
			val info = context.packageManager.getPackageInfo(context.packageName, 0)
			"Build ${if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()} · ${info.versionName}"
		}
		Text(build, Modifier.padding(top = Tokens.s16), color = Tokens.muted, style = MaterialTheme.typography.bodySmall)
	}
	if (settings.local) selectedImport?.let { uri ->
		ConfirmEdit(stringResource(R.string.ui_confirm_import_data), importLabel, { selectedImport = null }) {
			selectedImport = null
			perform {
				useFile {
					Repo.importData(context) {
						context.contentResolver.openInputStream(uri) ?: throw IOException("File unavailable")
					}
				}
				message(imported)
			}
		}
	}
	if (offered.isNotEmpty()) UpdateSheet(offered, state, settings.local) { offered = "" }
	if (dialog == "server") ChangeServerDialog(settings.server, status.pending, ::dismiss)
	else if (dialog == "voice") VoiceSettings(settings.local, ::dismiss)
	else if (dialog == "news") WhatsNew(::dismiss)
	else if (!settings.local && dialog.isNotBlank()) {
		fun create() = perform {
			error = ""
			val data = buildJsonObject { put("password", password) }
			password = ""
			code = Repo.online("recovery", data).jsonObject.getValue("code").jsonPrimitive.content
		}
		FullScreenForm(if (dialog == "invite") invite else recovery, ::dismiss,
			if (code.isNotBlank()) stringResource(R.string.done_alt) else stringResource(R.string.create_code),
			code.isNotBlank() || (!busy && password.isNotEmpty()), { if (code.isNotBlank()) dismiss() else create() }, !busy) {
			if (code.isBlank()) {
				if (dialog == "recovery") Text(stringResource(R.string.creates_a_one_use_code_valid_for_one_year_this_invalida), color = Tokens.muted)
				PairField(password, { password = it }, Modifier.fillMaxWidth(), singleLine = true,
					visualTransformation = PasswordVisualTransformation(), title = stringResource(R.string.password))
				if (error.isNotEmpty()) Text(error, color = Tokens.danger)
			} else {
				Text(if (dialog == "invite") stringResource(R.string.share_this_one_use_code_privately_it_expires_in_24_hour) else stringResource(R.string.store_this_one_use_code_in_your_password_manager_resett), color = Tokens.muted)
				OneUseCode(code, dialog == "invite")
			}
		}
	}
}

// A one-use code in a tinted field, in even-width characters so it can be read out, with Copy and, for an invite, Share.
// The recovery code belongs in a password manager, so it is not offered to other apps.
@Composable
private fun OneUseCode(code: String, share: Boolean) {
	val context = LocalContext.current
	val copied = stringResource(R.string.ui_copied)
	SelectionContainer(Modifier.fillMaxWidth().background(Tokens.ink.copy(alpha = .06f), RoundedCornerShape(Tokens.fieldRadius))
		.padding(horizontal = Tokens.fieldPadding, vertical = Tokens.s12)) {
		Text(code, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyLarge)
	}
	FlowRow(horizontalArrangement = Arrangement.spacedBy(Tokens.s8), verticalArrangement = Arrangement.spacedBy(Tokens.s8)) {
		OutlinedButton({
			val clip = ClipData.newPlainText(null, code)
			// Keeps it out of the clipboard preview.
			clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
			context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
			// Newer systems confirm it themselves.
			if (Build.VERSION.SDK_INT < 33) Toast.makeText(context, copied, Toast.LENGTH_SHORT).show()
		}, shape = RoundedCornerShape(Tokens.controlRadius)) {
			Icon(painterResource(R.drawable.ic_copy), null, Modifier.size(Tokens.s16))
			Spacer(Modifier.width(Tokens.s8))
			Text(stringResource(R.string.ui_copy_code))
		}
		if (share) OutlinedButton({
			context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, code), null))
		}, shape = RoundedCornerShape(Tokens.controlRadius)) {
			Icon(painterResource(R.drawable.ic_share), null, Modifier.size(Tokens.s16))
			Spacer(Modifier.width(Tokens.s8))
			Text(stringResource(R.string.share))
		}
	}
}

// The session stays until Connect, so Cancel leaves everything as it was. Pending changes block it like sign-out.
@Composable
internal fun ChangeServerDialog(current: String, pending: Int, dismiss: () -> Unit) {
	val scope = rememberCoroutineScope()
	var server by rememberSaveable { mutableStateOf(if (current == localOrigin) "" else current) }
	var invalid by rememberSaveable { mutableStateOf(false) }
	var busy by remember { mutableStateOf(false) }
	var error by remember { mutableStateOf("") }
	val context = LocalContext.current
	val sync = stringResource(R.string.ui_sync_pending_changes_before_server)
	fun onDevice() {
		if (pending > 0) {
			error = sync
			return
		}
		busy = true
		scope.launch {
			try {
				Repo.startLocal()
			} catch (e: CancellationException) {
				throw e
			} catch (e: Exception) {
				error = errorText(context, e.message ?: "Request failed")
			} finally { busy = false }
		}
	}
	fun connect() {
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
	}
	FullScreenForm(stringResource(R.string.ui_your_pairlist_server), dismiss, stringResource(R.string.ui_connect), !busy && server.isNotBlank(), ::connect, !busy) {
		Text(stringResource(R.string.ui_only_connect_to_your_own_trusted_server), color = Tokens.muted)
		PairField(server, { server = it; invalid = false; error = "" }, Modifier.fillMaxWidth(), singleLine = true,
			title = stringResource(R.string.server_address), placeholder = { Text("https://") },
			isError = invalid, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
		if (invalid) Text(stringResource(R.string.error_invalid_server), color = Tokens.danger)
		if (current != localOrigin) {
			TextButton(::onDevice, Modifier.offset(x = -Tokens.s12), enabled = !busy) { Text(stringResource(R.string.ui_use_on_this_device)) }
		}
		if (error.isNotEmpty()) Text(error, color = Tokens.danger)
	}
}
