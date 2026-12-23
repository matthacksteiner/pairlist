package app.pairlist.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.pairlist.*
import app.pairlist.R
import app.pairlist.shared.*
import app.pairlist.shared.State
import kotlinx.coroutines.launch

// The published version this app can become, or null.
@Composable
internal fun rememberUpdate(settings: Settings): Update? {
	val context = LocalContext.current
	return remember(settings.updates, settings.published) {
		if (!settings.updates || !looksForUpdates(context)) null
		else parseUpdate(settings.published)?.takeIf { it.fits(installed(context)) }
	}
}

private suspend fun dismissNotes(update: Update) = Repo.setNotesSeen(update.notes.maxOfOrNull { it.id } ?: 0)

// One quiet line above the list. It takes the place of the sync line while that has nothing to say.
@Composable
internal fun UpdateHint(update: Update, seen: Int, view: () -> Unit) {
	val context = LocalContext.current
	if (!update.hints(installed(context), seen)) return
	val scope = rememberCoroutineScope()
	Row(Modifier.fillMaxWidth().heightIn(min = Tokens.s48), verticalAlignment = Alignment.CenterVertically) {
		Text(stringResource(R.string.ui_update_hint), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
		TextButton(view) { Text(stringResource(R.string.ui_update_view)) }
		Box(Modifier.offset(x = Tokens.s14)) { Glyph(R.drawable.ic_x, stringResource(R.string.close)) { scope.launch { dismissNotes(update) } } }
	}
}

@Composable
private fun NoteList(notes: List<Note>) = Column(verticalArrangement = Arrangement.spacedBy(Tokens.s8)) {
	val language = appLanguage()
	for (note in notes) Row {
		Text("•", Modifier.width(Tokens.s16), color = Tokens.muted)
		Text(note.text(language))
	}
}

// What is new and the way to it. A rotation keeps a running download, closing the sheet ends it.
// [published] is the update.json from when the sheet was opened. The caller saves it, so what was read here is what gets
// installed, also when a check finds another release meanwhile or none.
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun UpdateSheet(published: String, state: State, local: Boolean, close: () -> Unit) {
	val context = LocalContext.current
	val update = remember(published) { parseUpdate(published)?.takeIf { it.fits(installed(context)) } }
	// Android restored the sheet after the update went through.
	if (update == null) return LaunchedEffect(Unit) { close() }
	val scope = rememberCoroutineScope()
	val step by Updates.step.collectAsStateWithLifecycle()
	val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
	fun mayInstall() = context.packageManager.canRequestPackageInstalls()
	var allowed by remember { mutableStateOf(mayInstall()) }
	// Saved, because Android 11 ends the app when the permission is given.
	var asking by rememberSaveable { mutableStateOf(false) }
	LifecycleResumeEffect(Unit) {
		allowed = mayInstall()
		if (allowed) asking = false
		onPauseOrDispose {}
	}
	LifecycleResumeEffect(step) {
		(step as? UpdateStep.Confirm)?.let {
			Updates.confirmed()
			if (runCatching { context.startActivity(it.intent) }.isFailure) Updates.cancel(context)
		}
		onPauseOrDispose {}
	}
	fun leave() {
		Updates.cancel(context)
		close()
	}
	val tooOld = update.needsServer(state, local)
	val busy = step is UpdateStep.Loading || step is UpdateStep.Confirm || step is UpdateStep.Installing
	ModalBottomSheet(::leave, sheetState = sheet, shape = RoundedCornerShape(topStart = Tokens.sheetRadius, topEnd = Tokens.sheetRadius),
		containerColor = if (LocalDark.current) Tokens.surface else Tokens.bg, contentColor = Tokens.ink, dragHandle = {
			Box(Modifier.padding(vertical = Tokens.s10).size(Tokens.s24, Tokens.s4).background(Tokens.field, CircleShape))
		}) {
		Column(Modifier.padding(horizontal = Tokens.s16)) {
			Text(stringResource(R.string.ui_update_news), Modifier.padding(vertical = Tokens.s8).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
			Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState())) {
				val notes = update.missing(installed(context))
				if (notes.isEmpty()) Text(stringResource(R.string.ui_update_small)) else NoteList(notes)
			}
			val failed = step as? UpdateStep.Failed
			Text(stringResource(when {
				tooOld -> R.string.ui_update_needs_server
				failed != null -> failed.text
				step is UpdateStep.Loading -> R.string.ui_update_loading
				busy -> R.string.ui_update_installing
				asking -> R.string.ui_update_allow
				else -> R.string.ui_update_closes
			}), Modifier.padding(top = Tokens.s16), color = if (failed != null && !tooOld) Tokens.danger else Tokens.muted, style = MaterialTheme.typography.bodyMedium)
			if (busy) {
				val bar = Modifier.padding(top = Tokens.s12).fillMaxWidth()
				val loading = step as? UpdateStep.Loading
				if (loading != null) LinearProgressIndicator({ loading.part }, bar) else LinearProgressIndicator(bar)
			}
			FlowRow(Modifier.fillMaxWidth().padding(vertical = Tokens.s16), Arrangement.spacedBy(Tokens.s8, Alignment.End),
				Arrangement.spacedBy(Tokens.s4), itemVerticalAlignment = Alignment.CenterVertically) {
				if (busy) TextButton({ Updates.cancel(context) }) { Text(stringResource(R.string.cancel)) }
				else {
					TextButton({
						scope.launch {
							dismissNotes(update)
							leave()
						}
					}) { Text(stringResource(R.string.ui_later)) }
					if (!tooOld) PairButton({
						if (asking) context.startActivity(Intent(ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + context.packageName)))
						else if (allowed) Updates.install(context, update)
						else asking = true
					}) { Text(stringResource(if (asking) R.string.ui_open_settings else R.string.ui_update_now)) }
				}
			}
		}
	}
}

// The notes of the version on this device.
@Composable
internal fun WhatsNew(close: () -> Unit) {
	val context = LocalContext.current
	FullScreenForm(stringResource(R.string.ui_whats_new), close) { NoteList(installed(context).notes) }
}
