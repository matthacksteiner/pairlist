package app.pairlist.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.*
import app.pairlist.*
import app.pairlist.R
import app.pairlist.shared.*
import app.pairlist.shared.State
import kotlinx.serialization.json.*

// The three dots of a project. Above the open project, [addSection] takes the place of adding projects.
// [run] belongs to the screen, so an action outlives the row it was started from.
@Composable
internal fun ProjectMenu(p: Project, state: State, project: (String) -> Unit, open: (Task) -> Unit, run: (suspend () -> Unit) -> Unit,
	message: (String) -> Unit, addSection: (() -> Unit)? = null) = Box {
	val context = LocalContext.current
	var expanded by remember { mutableStateOf(false) }
	var delete by rememberSaveable { mutableStateOf(false) }
	var history by remember { mutableStateOf<List<History>?>(null) }
	Glyph(R.drawable.ic_ellipsis, stringResource(R.string.project_options, p.name)) { expanded = true }
	DropdownMenu(expanded, { expanded = false }) {
		@Composable fun item(name: String, icon: Int, color: Color = Tokens.ink, action: () -> Unit) =
			DropdownMenuItem({ Text(name, color = color) }, { expanded = false; action() },
				leadingIcon = { Icon(painterResource(icon), null, Modifier.size(Tokens.s20), tint = color) })
		val own = p.owner == state.me.id
		if (addSection == null) {
			item(stringResource(R.string.project_above), R.drawable.ic_arrow_up) { project("0?above=${p.id}") }
			item(stringResource(R.string.project_below), R.drawable.ic_arrow_down) { project("0?below=${p.id}") }
			HorizontalDivider(color = Tokens.line)
		}
		if (own) item(stringResource(R.string.project_edit), R.drawable.ic_pencil) { project("${p.id}") }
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
		// The owner finds them in the settings behind "Edit".
		if (!own && !p.importNotes.isNullOrBlank())
			item(stringResource(R.string.todoist_project_comments), R.drawable.ic_message_circle) { project("${p.id}") }
		item(stringResource(R.string.project_activity), R.drawable.ic_history) {
			run { history = json.decodeFromJsonElement<List<History>>(Repo.online("projectActivity", buildJsonObject { put("id", p.id) })) }
		}
		if (own) {
			HorizontalDivider(color = Tokens.line)
			item(stringResource(R.string.text_delete), R.drawable.ic_trash2, Tokens.danger) { delete = true }
		}
	}
	if (delete) ConfirmEdit(stringResource(R.string.delete_project_permanently), stringResource(R.string.text_delete), { delete = false }) {
		delete = false
		run {
			Repo.online("deleteProject", buildJsonObject { put("id", p.id) })
			Repo.refresh()
		}
	}
	history?.let {
		AlertDialog(onDismissRequest = { history = null }, title = { Text(p.name) },
			text = { LazyColumn { activity(state.copy(history = it)) { task -> history = null; open(task) } } },
			confirmButton = { TextButton({ history = null }) { Text(stringResource(R.string.close)) } })
	}
}
