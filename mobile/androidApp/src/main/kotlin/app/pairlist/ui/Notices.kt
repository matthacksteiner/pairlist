package app.pairlist.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.*
import app.pairlist.*
import app.pairlist.shared.*
import app.pairlist.shared.State
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import app.pairlist.R
import androidx.compose.foundation.lazy.*

@Composable
internal fun Notices(state: State, close: () -> Unit, open: (Task) -> Unit, message: (String) -> Unit) {
	val run = actionRunner(message)
	AlertDialog(onDismissRequest = close, title = { Text(stringResource(R.string.notifications)) },
		text = {
			if (state.notices.isEmpty()) Text(stringResource(R.string.no_new_assignments))
			else LazyColumn {
				items(state.notices) { n ->
					val task = state.tasks.find { it.id == n.task }
					Column(Modifier.fillMaxWidth().clickable(enabled = task != null) { close(); task?.let(open) }.padding(vertical = Tokens.s10)) {
						Text(n.title)
						Text(stringResource(R.string.assigned_by) + " " + n.actor, color = Tokens.muted)
					}
				}
			}
		},
		confirmButton = {
			state.notices.firstOrNull()?.let { newest ->
				TextButton({
					run {
						Repo.online("read", buildJsonObject { put("id", newest.id) })
						Repo.refresh()
						close()
					}
				}) { Text(stringResource(R.string.mark_as_read)) }
			}
		}, dismissButton = { TextButton(close) { Text(stringResource(R.string.close)) } })
}
