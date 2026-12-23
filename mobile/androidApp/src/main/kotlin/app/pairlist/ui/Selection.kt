package app.pairlist.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import app.pairlist.R

fun toggled(selected: Set<Long>, id: Long): Set<Long> = if (id in selected) selected - id else selected + id

// Takes everything the list shows, and clears it once that is all taken.
fun allOrNone(selected: Set<Long>, listed: List<Long>): Set<Long> = if (selected.containsAll(listed)) emptySet() else listed.toSet()

// Nothing that is out of sight gets acted on later.
fun kept(selected: Set<Long>, listed: List<Long>): Set<Long> = selected intersect listed.toSet()

// Takes the place of the view's title while tasks are being selected.
@Composable
fun SelectionTitle(count: Int, all: () -> Unit, close: () -> Unit) =
	Row(Modifier.fillMaxWidth().heightIn(min = Tokens.s48).padding(horizontal = Tokens.s6), verticalAlignment = Alignment.CenterVertically) {
		Glyph(R.drawable.ic_x, stringResource(R.string.close), close)
		Text(pluralStringResource(R.plurals.ui_count_selected, count, count), Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
			style = MaterialTheme.typography.titleMedium)
		TextButton(all) { Text(stringResource(R.string.ui_all)) }
	}
