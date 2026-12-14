package app.pairlist.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.*
import app.pairlist.*
import app.pairlist.R
import app.pairlist.shared.*
import app.pairlist.shared.State
import kotlinx.coroutines.*
import kotlinx.serialization.json.*

@Composable
internal fun Search(model: PairModel) {
	val focus = remember { FocusRequester() }
	LaunchedEffect(Unit) { focus.requestFocus() }
	OutlinedTextField(model.query, { model.query = it }, Modifier.fillMaxWidth().focusRequester(focus), singleLine = true,
		placeholder = { Text(stringResource(R.string.search_tasks_notes_and_projects)) })
}
