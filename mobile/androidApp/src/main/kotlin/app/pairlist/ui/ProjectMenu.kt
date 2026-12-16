package app.pairlist.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.pairlist.*
import app.pairlist.R
import app.pairlist.shared.*
import app.pairlist.shared.State
import kotlinx.serialization.json.*

@Composable
private fun MenuEntry(name: String, icon: Int, close: () -> Unit, color: Color = Tokens.ink, action: () -> Unit) =
	DropdownMenuItem({ Text(name, color = color) }, { close(); action() },
		leadingIcon = { Icon(painterResource(icon), null, Modifier.size(Tokens.s20), tint = color) })

// What has been going on in a project, 0 is the inbox.
@Composable
private fun DoneAndHistory(id: Long, model: PairModel, state: State, run: (suspend () -> Unit) -> Unit, message: (String) -> Unit, close: () -> Unit) {
	val settings by Repo.settings.collectAsStateWithLifecycle()
	val shown = settings.showsDone(id)
	val none = tr("Hier ist noch nichts erledigt", "Nothing completed here yet")
	MenuEntry(if (shown) tr("Erledigte Aufgaben ausblenden", "Hide completed tasks") else tr("Erledigte Aufgaben anzeigen", "Show completed tasks"),
		R.drawable.ic_circle_check, close) {
		run {
			Repo.setShowsDone(id, !shown)
			model.view = if (id == 0L) View.Inbox else View.ProjectView(id)
			if (!shown && state.tasks.none { it.p == id && it.done != 0 }) message(none)
		}
	}
	MenuEntry(tr("Verlauf anzeigen", "Show activity"), R.drawable.ic_history, close) { model.showReport(id) }
}

@Composable
internal fun InboxMenu(model: PairModel, state: State, run: (suspend () -> Unit) -> Unit, message: (String) -> Unit) = Box {
	var expanded by remember { mutableStateOf(false) }
	Glyph(R.drawable.ic_ellipsis, stringResource(R.string.project_options, stringResource(R.string.inbox))) { expanded = true }
	DropdownMenu(expanded, { expanded = false }) { DoneAndHistory(0, model, state, run, message) { expanded = false } }
}

@Composable
internal fun deleteQuestion(p: Project?, state: State?): String = stringResource(R.string.delete_project_permanently) +
	if (p == null || state?.projects.orEmpty().none { it.parent == p.id }) ""
	else " " + tr("Seine Unterprojekte rücken eine Ebene nach oben.", "Its subprojects move up one level.")

// The three dots of a project. Above the open project, [addSection] takes the place of adding projects.
// [run] belongs to the screen, so an action outlives the row it was started from.
@Composable
internal fun ProjectMenu(p: Project, model: PairModel, state: State, project: (String) -> Unit, run: (suspend () -> Unit) -> Unit,
	message: (String) -> Unit, addSection: (() -> Unit)? = null) = Box {
	val context = LocalContext.current
	var expanded by remember { mutableStateOf(false) }
	var delete by rememberSaveable { mutableStateOf(false) }
	Glyph(R.drawable.ic_ellipsis, stringResource(R.string.project_options, p.name)) { expanded = true }
	DropdownMenu(expanded, { expanded = false }) {
		@Composable fun item(name: String, icon: Int, color: Color = Tokens.ink, action: () -> Unit) =
			MenuEntry(name, icon, { expanded = false }, color, action)
		val own = p.owner == state.me.id
		if (addSection == null) {
			item(stringResource(R.string.project_above), R.drawable.ic_arrow_up) { project("0?above=${p.id}") }
			item(stringResource(R.string.project_below), R.drawable.ic_arrow_down) { project("0?below=${p.id}") }
			HorizontalDivider(color = Tokens.line)
		}
		item(stringResource(R.string.project_edit), R.drawable.ic_pencil) { project("${p.id}") }
		val on = p.favorite != 0
		item(stringResource(if (on) R.string.favorite_remove else R.string.favorite_add), if (on) R.drawable.ic_star_off else R.drawable.ic_star) {
			run { favorite(p, !on) }
		}
		if (addSection != null) item(stringResource(R.string.add_section), R.drawable.ic_list_plus, action = addSection)
		if (own) item(stringResource(R.string.share), R.drawable.ic_user_plus) { project("${p.id}?share=1") }
		HorizontalDivider(color = Tokens.line)
		val copied = tr("Kopiert", "Copied")
		item(tr("Link zum Projekt kopieren", "Copy link to project"), R.drawable.ic_link) {
			context.getSystemService(ClipboardManager::class.java)
				.setPrimaryClip(ClipData.newPlainText(p.name, "${Repo.settings.value.server}/#project-${p.id}"))
			// Newer systems confirm it themselves.
			if (Build.VERSION.SDK_INT < 33) message(copied)
		}
		HorizontalDivider(color = Tokens.line)
		DoneAndHistory(p.id, model, state, run, message) { expanded = false }
		if (own) {
			HorizontalDivider(color = Tokens.line)
			item(stringResource(R.string.text_delete), R.drawable.ic_trash2, Tokens.danger) { delete = true }
		}
	}
	if (delete) ConfirmEdit(deleteQuestion(p, state), stringResource(R.string.text_delete), { delete = false }) {
		delete = false
		run {
			Repo.online("deleteProject", buildJsonObject { put("id", p.id) })
			Repo.refresh()
		}
	}
}
