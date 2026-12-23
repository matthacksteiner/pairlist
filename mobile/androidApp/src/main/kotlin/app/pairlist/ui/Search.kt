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
	// While selecting, a rotation must not bring up the keyboard over the list.
	LaunchedEffect(Unit) { if (model.selected == null) focus.requestFocus() }
	PairField(model.query, { model.query = it }, Modifier.fillMaxWidth().padding(top = Tokens.s12).focusRequester(focus), singleLine = true,
		placeholder = { Text(stringResource(R.string.search_tasks_notes_and_projects)) },
		trailingIcon = if (model.query.isEmpty()) null else ({
			IconButton({ model.query = ""; focus.requestFocus() }) {
				Icon(painterResource(R.drawable.ic_x), stringResource(R.string.ui_clear_search), Modifier.size(Tokens.s20))
			}
		}))
}
