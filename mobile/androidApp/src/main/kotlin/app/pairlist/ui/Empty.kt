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
import app.pairlist.R
import app.pairlist.shared.*
import app.pairlist.shared.State
import kotlinx.coroutines.*
import kotlinx.serialization.json.*

@Composable
internal fun Empty(view: View) {
	Column(Modifier.fillMaxWidth().padding(Tokens.s48), horizontalAlignment = Alignment.CenterHorizontally) {
		Image(painterResource(R.drawable.ic_logo), null)
		Text(stringResource(when (view) {
			View.Search -> R.string.no_matching_tasks
			View.Completed -> R.string.no_completed_tasks_yet
			else -> R.string.all_clear
		}), Modifier.padding(top = Tokens.s16), style = MaterialTheme.typography.titleMedium)
	}
}
