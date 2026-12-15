package app.pairlist.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.*
import app.pairlist.*
import app.pairlist.R
import app.pairlist.shared.*
import app.pairlist.shared.State
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.style.TextDecoration
import java.time.*
import java.time.format.*

@Composable
internal fun Avatar(name: String, me: Boolean) {
	Box(Modifier.size(Tokens.s28).background(if (me) Tokens.accent else Tokens.partner, CircleShape),
		contentAlignment = Alignment.Center) {
		Text(name.take(1).uppercase(), color = Tokens.onAccent, style = MaterialTheme.typography.labelLarge)
	}
}

@Composable
internal fun TaskRow(modifier: Modifier, t: Task, depth: Int, state: State, model: PairModel, open: (Task) -> Unit,
	message: (String) -> Unit, sortable: List<Long>, drag: Drag, move: (List<Long>, Long, String?) -> Boolean) {
	val project = state.projects.find { it.id == t.p }
	val context = LocalContext.current
	val syncFirst = stringResource(R.string.error_sync_first)
	val run = actionRunner(message)
	val pending = t.id in model.toggling
	val checked = t.done != 0 || pending
	val color = when (t.priority) {
		1 -> Tokens.danger
		2 -> Tokens.p2
		3 -> Tokens.partner
		else -> Tokens.check
	}
	val target = if (checked) Tokens.accent else Tokens.bg
	// The fill animates only for the user's own tap, a remote change just appears.
	val animated by animateColorAsState(target, tween(Tokens.fast, easing = Tokens.ease))
	val fill = if (pending) animated else target
	// Web: dividers in light, soft surface cards with a gap in dark.
	val dark = LocalDark.current
	val card = if (dark) Modifier.padding(horizontal = Tokens.s12).padding(bottom = Tokens.s8)
		.background(Tokens.surface, RoundedCornerShape(Tokens.rowRadius)) else Modifier
	// Drop line and dragged-row dimming are read in the draw phase, so a moving finger redraws instead of recomposing every row.
	val mark = Tokens.partner
	val markHeight = with(LocalDensity.current) { Tokens.s3.toPx() }
	Row(modifier.then(card).graphicsLayer { alpha = if (drag.source == t.id) 0.5f else 1f }.drawBehind {
		if (drag.target == t.id) drawRect(mark, Offset(0f, if (drag.after) size.height - markHeight else 0f), Size(size.width, markHeight))
	}.fillMaxWidth().padding(start = Tokens.s6 + Tokens.s14 * depth.coerceAtMost(5), end = Tokens.s10),
		verticalAlignment = Alignment.CenterVertically) {
		if (sortable.isNotEmpty() && t.id > 0) Reorder(t, sortable, drag, move)
		IconButton({
			model.toggle(t, context, message)
		}, enabled = !pending) {
			Box(Modifier.size(Tokens.s23).background(fill, CircleShape)
				.border(Tokens.s2, if (checked) Tokens.accent else color, CircleShape), contentAlignment = Alignment.Center) {
				Icon(painterResource(if (checked) R.drawable.ic_check else R.drawable.ic_circle),
					stringResource(if (checked) R.string.reopen else R.string.complete),
					Modifier.size(Tokens.s17), tint = if (checked) Tokens.onAccent else fill)
			}
		}
		Column(Modifier.weight(1f).clickable { open(t) }.padding(vertical = Tokens.s14)) {
			Text(t.title, textDecoration = if (checked) TextDecoration.LineThrough else null)
			FlowRow(horizontalArrangement = Arrangement.spacedBy(Tokens.s6), verticalArrangement = Arrangement.spacedBy(Tokens.s2)) {
				@Composable fun meta(icon: Int, text: String = "", tint: androidx.compose.ui.graphics.Color = Tokens.muted) {
					Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Tokens.s3)) {
						Icon(painterResource(icon), null, Modifier.size(Tokens.s13), tint = tint)
						if (text.isNotBlank()) Text(text, color = tint, style = MaterialTheme.typography.bodySmall)
					}
				}
				if (t.priority < 4) meta(R.drawable.ic_flag, "P${t.priority}", color)
				if (t.due.isNotEmpty()) {
					val locale = LocalConfiguration.current.locales[0]
					val due = if (t.due == model.today.toString()) stringResource(R.string.today)
						else runCatching { formatDate(t.due, locale) }.getOrDefault(t.due)
					meta(R.drawable.ic_calendar, due, if (t.due < model.today.toString()) Tokens.danger else Tokens.muted)
				}
				if (t.alarm > 0) {
					val whenDue = Instant.ofEpochMilli(t.alarm).atZone(ZoneId.systemDefault())
					meta(R.drawable.ic_bell, whenDue.format(if (whenDue.toLocalDate().toString() == t.due)
						DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT) else DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT)))
				}
				if (t.repeat.isNotEmpty()) meta(R.drawable.ic_repeat, repeatText(t))
				if (t.notes.isNotEmpty()) meta(R.drawable.ic_align_left)
				if (project != null && model.view != View.ProjectView(t.p))
					meta(R.drawable.ic_hash, project.name + if (t.section.isEmpty()) "" else " /${t.section}")
				if (t.commentCount > 0) meta(R.drawable.ic_message_circle, t.commentCount.toString())
				if (t.fileCount > 0) meta(R.drawable.ic_paperclip, t.fileCount.toString())
				if (t.labels.isNotBlank()) Text(t.labels, style = MaterialTheme.typography.bodySmall, color = Tokens.muted)
			}
		}
		if (t.assigned != 0L) {
			val me = t.assigned == state.me.id
			Avatar(if (me) state.me.name else if (t.assigned == project?.owner) project.creator else project?.guest.orEmpty(), me)
		}
		IconButton({
			if (t.id <= 0 || Repo.status.value.offline) message(syncFirst)
			else run {
				Repo.online("favorite", buildJsonObject { put("id", t.id); put("enabled", t.starred == 0) })
				Repo.refresh()
			}
		}) {
			Icon(painterResource(R.drawable.ic_star), stringResource(R.string.favorite), Modifier.size(Tokens.s19),
				tint = if (t.starred == 1) Tokens.p2 else Tokens.field)
		}
	}
	if (!dark) HorizontalDivider(color = Tokens.line)
}
