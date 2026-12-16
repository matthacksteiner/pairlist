package app.pairlist.ui

import android.Manifest.permission.*
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.pairlist.*
import app.pairlist.R
import app.pairlist.shared.*
import app.pairlist.shared.State
import kotlinx.coroutines.*

@Composable
internal fun placeText(place: Place) = stringResource(if (place.leave) R.string.place_leave else R.string.place_arrive, place.name)

private fun openSettings(context: Context, intent: Intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + context.packageName))) = try {
	context.startActivity(intent)
} catch (_: ActivityNotFoundException) {
}

// Asks for what is still missing to notice an arrival. Gone once everything is allowed.
@Composable
internal fun EnablePlaces() {
	val context = LocalContext.current
	var allowed by remember { mutableStateOf(canWatchPlaces(context)) }
	var ready by remember { mutableStateOf(locationReady(context)) }
	LifecycleResumeEffect(Unit) {
		val before = allowed && ready
		allowed = canWatchPlaces(context)
		ready = locationReady(context)
		if (allowed && ready && !before) background.launch { replan(context) }
		onPauseOrDispose {}
	}
	if (allowed && ready) return
	if (allowed) return Column {
		Text(tr("Erinnerungen an Orten kommen erst, wenn Standort und „Standortgenauigkeit“ in den Android-Einstellungen eingeschaltet sind.",
			"Reminders at places only arrive once location and “Location Accuracy” are switched on in the Android settings."),
			color = Tokens.danger, style = MaterialTheme.typography.bodySmall)
		TextButton({ openSettings(context, Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }) { Text(tr("Einstellungen öffnen", "Open settings")) }
	}
	// After two refusals Android answers at once without asking. Then only the settings help.
	var asked by remember { mutableLongStateOf(0L) }
	fun refused() = SystemClock.elapsedRealtime() - asked < 500
	val always = rememberLauncherForActivityResult(RequestMultiplePermissions()) { if (!canWatchPlaces(context) && refused()) openSettings(context) }
	// Android asks for the background only after the location itself is allowed.
	fun askAlways() {
		asked = SystemClock.elapsedRealtime()
		if (Build.VERSION.SDK_INT >= 29) always.launch(arrayOf(ACCESS_BACKGROUND_LOCATION))
	}
	val first = rememberLauncherForActivityResult(RequestMultiplePermissions()) {
		if (canLocate(context)) askAlways() else if (refused()) openSettings(context)
	}
	Column {
		Text(tr("Für Erinnerungen an Orten braucht Pairlist deinen genauen Standort, und zwar immer. Er wird nur auf diesem Gerät geprüft. Gespeichert wird allein der gewählte Ort.",
			"To remind you at places, Pairlist needs your precise location all the time. It is only checked on this device. Only the place you choose is stored."),
			color = Tokens.muted, style = MaterialTheme.typography.bodySmall)
		TextButton({
			if (canLocate(context)) askAlways()
			else {
				asked = SystemClock.elapsedRealtime()
				first.launch(arrayOf(ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION))
			}
		}) { Text(tr("Standort erlauben", "Allow location")) }
	}
}

@Composable
private fun Choice(icon: Int, name: String, click: () -> Unit) =
	Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = click).heightIn(min = Tokens.s48), Arrangement.spacedBy(Tokens.s12), Alignment.CenterVertically) {
		Icon(painterResource(icon), null, Modifier.size(Tokens.s20), tint = Tokens.muted)
		Text(name, Modifier.padding(vertical = Tokens.s6), style = MaterialTheme.typography.bodyMedium)
	}

// Null removes the place.
@Composable
internal fun PlaceDialog(state: State, current: Place?, onClose: () -> Unit, pick: (Place?) -> Unit) {
	val context = LocalContext.current
	val locale = LocalConfiguration.current.locales[0]
	val scope = rememberCoroutineScope()
	var place by rememberSaveable(stateSaver = androidx.compose.runtime.saveable.Saver<Place?, String>({ it?.encoded().orEmpty() }, { placeOf(Task(0, place = it)) })) {
		mutableStateOf(current)
	}
	var leave by rememberSaveable { mutableStateOf(current?.leave == true) }
	var query by rememberSaveable { mutableStateOf("") }
	var found by remember { mutableStateOf<List<Place>>(emptyList()) }
	var error by remember { mutableStateOf("") }
	var busy by remember { mutableStateOf(false) }
	val nothing = tr("Kein Ort gefunden", "No place found")
	val unavailable = tr("Suche gerade nicht möglich. Prüfe die Verbindung.", "Search unavailable right now. Check your connection.")
	val unknown = tr("Standort nicht verfügbar. Ist er eingeschaltet?", "Location unavailable. Is it switched on?")
	val here = tr("Aktueller Standort", "Current location")
	fun run(failed: String, action: suspend () -> Unit) {
		if (busy) return
		busy = true
		error = ""
		scope.launch {
			try { action() }
			catch (e: CancellationException) { throw e }
			catch (_: Exception) { error = failed }
			finally { busy = false }
		}
	}
	fun search() {
		if (query.isNotBlank()) run(unavailable) {
			found = findPlaces(context, query.trim(), locale)
			if (found.isEmpty()) error = nothing
		}
	}
	fun locate() = run(unknown) {
		val spot = currentPlace(context, locale)
		if (spot == null) error = unknown else place = spot.copy(name = spot.name.ifEmpty { here })
	}
	val permission = rememberLauncherForActivityResult(RequestMultiplePermissions()) { if (canLocate(context)) locate() else error = unknown }
	AlertDialog(onClose, title = { Text(tr("Erinnerung an einem Ort", "Reminder at a place")) }, text = {
		Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(Tokens.s8)) {
			SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
				listOf(tr("Bei Ankunft", "Arriving"), tr("Beim Verlassen", "Leaving")).forEachIndexed { i, name ->
					SegmentedButton(leave == (i == 1), { leave = i == 1 }, SegmentedButtonDefaults.itemShape(i, 2), icon = {}) { Text(name, maxLines = 1) }
				}
			}
			val chosen = place
			if (chosen == null) {
				OutlinedTextField(query, { query = it.take(200) }, Modifier.fillMaxWidth(), singleLine = true,
					label = { Text(tr("Adresse oder Ort suchen", "Search address or place")) },
					keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { search() }),
					trailingIcon = { IconButton(::search, enabled = !busy && query.isNotBlank()) { Icon(painterResource(R.drawable.ic_search), stringResource(R.string.search), Modifier.size(Tokens.s20)) } })
				if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
				if (error.isNotEmpty()) Text(error, color = Tokens.danger, style = MaterialTheme.typography.bodySmall)
				Column {
					for (spot in found) Choice(R.drawable.ic_map_pin, spot.name) { place = spot }
					if (found.isEmpty()) {
						Choice(R.drawable.ic_locate, here) {
							if (canLocate(context)) locate() else permission.launch(arrayOf(ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION))
						}
						for (spot in knownPlaces(state)) Choice(R.drawable.ic_map_pin, spot.name) { place = spot }
					}
				}
			} else {
				OutlinedTextField(chosen.name, { place = chosen.copy(name = it.take(120)) }, Modifier.fillMaxWidth(), label = { Text(tr("Name", "Name")) }, maxLines = 3)
				Text(tr("Umkreis", "Radius"), color = Tokens.muted, style = MaterialTheme.typography.bodySmall)
				FlowRow(horizontalArrangement = Arrangement.spacedBy(Tokens.s6)) {
					for (meters in listOf(100, 250, 500, 1000)) FilterChip(chosen.radius == meters, { place = chosen.copy(radius = meters) },
						{ Text(if (meters < 1000) "$meters m" else "${meters / 1000} km") })
				}
				TextButton({ place = null; found = emptyList() }) { Text(tr("Anderer Ort", "Another place")) }
				EnablePlaces()
			}
			if (current != null) TextButton({ pick(null) }) { Text(tr("Ort entfernen", "Remove place"), color = Tokens.danger) }
		}
	}, confirmButton = {
		TextButton({ place?.let { pick(it.copy(name = it.name.trim(), leave = leave)) } }, enabled = place?.name?.isNotBlank() == true) { Text(tr("Speichern", "Save")) }
	}, dismissButton = { TextButton(onClose) { Text(stringResource(R.string.cancel)) } })
}
