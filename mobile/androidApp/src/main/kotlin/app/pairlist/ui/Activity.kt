package app.pairlist.ui

import androidx.compose.ui.platform.LocalConfiguration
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
import java.time.*
import java.time.format.*

internal fun LazyListScope.activity(state: State, open: (Task) -> Unit) {
	if (state.history.isEmpty()) item { Text(stringResource(R.string.no_activity_yet), Modifier.padding(Tokens.s24)) }
	items(state.history, key = { it.id }) { h ->
		val task = state.tasks.find { it.id == h.task }
		val action = stringResource(when (h.action) {
			"create" -> R.string.created
			"edit" -> R.string.edited
			"complete" -> R.string.completed_alt
			"repeat" -> R.string.completed_and_repeated
			"delete" -> R.string.deleted
			"reopen" -> R.string.reopened
			"comment" -> R.string.commented
			"upload" -> R.string.file_attached
			"removeFile" -> R.string.file_removed
			else -> R.string.comment_removed
		})
		val date = Instant.ofEpochMilli(h.created).atZone(ZoneId.systemDefault())
			.format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(LocalConfiguration.current.locales[0]))
		val name = state.projects.find { it.id == h.p }?.name ?: stringResource(R.string.inbox)
		Column(Modifier.fillMaxWidth().clickable(enabled = task != null) { task?.let(open) }.padding(Tokens.s16)) {
			Text("${h.actor} · $action · $date", color = Tokens.muted, style = MaterialTheme.typography.bodySmall)
			Text(h.title)
			Text(name, color = Tokens.muted, style = MaterialTheme.typography.bodySmall)
		}
		HorizontalDivider(color = Tokens.line)
	}
}
