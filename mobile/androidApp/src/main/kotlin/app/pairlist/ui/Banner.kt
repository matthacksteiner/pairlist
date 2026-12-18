package app.pairlist.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.*
import androidx.compose.ui.res.stringResource
import app.pairlist.*
import app.pairlist.R
import app.pairlist.shared.*
import app.pairlist.shared.State
import kotlinx.coroutines.*
import kotlinx.serialization.json.*

@Composable
internal fun Banner(status: Status, message: (String) -> Unit) {
	if (!status.offline && status.pending == 0 && status.conflict == null) return
	var confirm by remember { mutableStateOf(false) }
	val run = actionRunner(message)
	val reason = status.conflict?.let { stringResource(R.string.review_conflict) + " · " + errorText(LocalContext.current, it) }
	val label = reason ?: if (status.offline) "Offline" else stringResource(R.string.sync)
	TextButton({ if (reason != null) confirm = true else run { Repo.refresh() } }) {
		Text("$label · ${status.pending} " + stringResource(R.string.pending), color = if (reason == null) Tokens.ink else Tokens.danger)
	}
	if (confirm) ConfirmEdit(stringResource(R.string.discard_the_conflicting_local_edit_and_dependent_edits_),
		stringResource(R.string.sync), { confirm = false }) {
		confirm = false
		run { Repo.resolveConflict() }
	}
}
