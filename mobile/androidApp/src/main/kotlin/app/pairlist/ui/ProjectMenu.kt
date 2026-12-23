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
import androidx.compose.ui.res.stringResource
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

// Absent while the list shows no task.
@Composable
private fun SelectTasks(select: (() -> Unit)?, close: () -> Unit) {
	if (select != null) MenuEntry(stringResource(R.string.ui_select_tasks), R.drawable.ic_list_checks, close, action = select)
}

// What has been going on in a project, in the inbox or today.
@Composable
private fun DoneAndHistory(view: View, model: PairModel, state: State, run: (suspend () -> Unit) -> Unit, message: (String) -> Unit, close: () -> Unit) {
	val settings by Repo.settings.collectAsStateWithLifecycle()
	val shown = settings.showsDone(view)
	val none = stringResource(R.string.ui_nothing_completed_here_yet)
	MenuEntry(if (shown) stringResource(R.string.ui_hide_completed_tasks) else stringResource(R.string.ui_show_completed_tasks),
		R.drawable.ic_circle_check, close) {
		run {
			Repo.setShowsDone(view, !shown)
			if (!shown && visible(state, view, model.today, model.today, Filter(), "", withDone = true).none { it.done != 0 }) message(none)
		}
	}
	MenuEntry(stringResource(R.string.ui_show_activity), R.drawable.ic_history, close) {
		model.showReport(Report(p = projectOf(view), kind = "", days = if (view == View.Today) 1 else 0))
	}
}

@Composable
internal fun ViewMenu(view: View, name: String, model: PairModel, state: State, run: (suspend () -> Unit) -> Unit, message: (String) -> Unit,
	select: (() -> Unit)?) = Box {
	var expanded by remember { mutableStateOf(false) }
	Glyph(R.drawable.ic_ellipsis, stringResource(R.string.project_options, name)) { expanded = true }
	DropdownMenu(expanded, { expanded = false }) {
		SelectTasks(select) { expanded = false }
		// The other lists keep no completed tasks and have no activity of their own.
		if (view == View.Inbox || view == View.Today) DoneAndHistory(view, model, state, run, message) { expanded = false }
	}
}

@Composable
internal fun deleteQuestion(p: Project?, state: State?): String = stringResource(R.string.delete_project_permanently) +
	if (p == null || state?.projects.orEmpty().none { it.parent == p.id }) ""
	else " " + stringResource(R.string.ui_its_subprojects_move_up_one_level)

// The three dots of the open project, the only place to manage it. The lists only open projects.
@Composable
internal fun ProjectMenu(p: Project, model: PairModel, state: State, project: (String) -> Unit, run: (suspend () -> Unit) -> Unit,
	message: (String) -> Unit, addSection: () -> Unit, select: (() -> Unit)?) = Box {
	val context = LocalContext.current
	val settings by Repo.settings.collectAsStateWithLifecycle()
	var expanded by remember { mutableStateOf(false) }
	var delete by rememberSaveable { mutableStateOf(false) }
	Glyph(R.drawable.ic_ellipsis, stringResource(R.string.project_options, p.name)) { expanded = true }
	DropdownMenu(expanded, { expanded = false }) {
		@Composable fun item(name: String, icon: Int, color: Color = Tokens.ink, action: () -> Unit) =
			MenuEntry(name, icon, { expanded = false }, color, action)
		val own = p.owner == state.me.id
		item(stringResource(R.string.project_edit), R.drawable.ic_pencil) { project("${p.id}") }
		val on = p.favorite != 0
		item(stringResource(if (on) R.string.favorite_remove else R.string.favorite_add), if (on) R.drawable.ic_star_off else R.drawable.ic_star) {
			run { favorite(p, !on) }
		}
		item(stringResource(R.string.add_section), R.drawable.ic_list_plus, action = addSection)
		if (own && !settings.local) item(stringResource(R.string.share), R.drawable.ic_user_plus) { project("${p.id}?share=1") }
		HorizontalDivider(color = Tokens.line)
		if (!settings.local) {
			val copied = stringResource(R.string.ui_copied)
			item(stringResource(R.string.ui_copy_link_to_project), R.drawable.ic_link) {
				context.getSystemService(ClipboardManager::class.java)
					.setPrimaryClip(ClipData.newPlainText(p.name, "${settings.server}/#project-${p.id}"))
				// Newer systems confirm it themselves.
				if (Build.VERSION.SDK_INT < 33) message(copied)
			}
			HorizontalDivider(color = Tokens.line)
		}
		SelectTasks(select) { expanded = false }
		DoneAndHistory(View.ProjectView(p.id), model, state, run, message) { expanded = false }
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
