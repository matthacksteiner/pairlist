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
internal fun Empty(view: View) {
	Column(Modifier.fillMaxWidth().padding(Tokens.s48), horizontalAlignment = Alignment.CenterHorizontally) {
		Logo(Tokens.s48)
		Text(when (view) {
			View.Search -> stringResource(R.string.no_matching_tasks)
			View.Activity -> stringResource(R.string.ui_no_activity)
			else -> stringResource(R.string.all_clear)
		}, Modifier.padding(top = Tokens.s16), style = MaterialTheme.typography.titleMedium)
	}
}
