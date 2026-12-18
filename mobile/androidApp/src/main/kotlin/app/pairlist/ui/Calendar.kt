package app.pairlist.ui

import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.*
import androidx.compose.ui.res.stringResource
import app.pairlist.*
import app.pairlist.shared.*
import app.pairlist.shared.State
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import app.pairlist.R
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import java.time.*
import java.time.format.*
import kotlinx.datetime.toJavaLocalDate
import kotlinx.datetime.toKotlinLocalDate

@Composable
internal fun Calendar(model: PairModel, state: State) {
	val locale = LocalConfiguration.current.locales[0]
	val date = model.date.toJavaLocalDate()
	val month = date.withDayOfMonth(1)
	val start = month.minusDays(month.dayOfWeek.value - 1L)
	val previous = stringResource(R.string.ui_previous_month)
	val next = stringResource(R.string.ui_next_month)
	val counts = remember(state) { state.tasks.filter { it.done == 0 }.groupingBy { it.due }.eachCount() }
	Column(Modifier.padding(horizontal = Tokens.s10)) {
		Row(Modifier.padding(start = Tokens.s10), verticalAlignment = Alignment.CenterVertically) {
			Text(date.format(DateTimeFormatter.ofPattern("LLLL yyyy", locale)), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
			TextButton({ model.date = model.today }) { Text(stringResource(R.string.today)) }
			IconButton({ model.date = month.minusMonths(1).toKotlinLocalDate() }) {
				Icon(painterResource(R.drawable.ic_chevron_right), previous, Modifier.size(Tokens.s20).rotate(180f), tint = Tokens.muted)
			}
			IconButton({ model.date = month.plusMonths(1).toKotlinLocalDate() }) {
				Icon(painterResource(R.drawable.ic_chevron_right), next, Modifier.size(Tokens.s20), tint = Tokens.muted)
			}
		}
		Row {
			repeat(7) { day ->
				Text(start.plusDays(day.toLong()).format(DateTimeFormatter.ofPattern("EE", locale)), Modifier.weight(1f),
					textAlign = TextAlign.Center, color = Tokens.muted, style = MaterialTheme.typography.labelSmall)
			}
		}
		repeat(6) { week ->
			Row {
				repeat(7) { day ->
					val d = start.plusDays((week * 7 + day).toLong())
					val selected = d == date
					val today = d.toString() == model.today.toString()
					val color = if (selected) Tokens.onAccent else if (d.month != month.month) Tokens.muted else Tokens.ink
					val count = counts[d.toString()] ?: 0
					// Read out as "Friday, 18 December, 4 tasks" rather than a bare number.
					val tasks = pluralStringResource(R.plurals.ui_count_tasks, count, count)
					Column(Modifier.weight(1f).heightIn(min = Tokens.s44).semantics(mergeDescendants = true) {
						contentDescription = viewDate(d, locale) + ", " + tasks
						this.selected = selected
					}
						.background(if (selected) Tokens.accent else Tokens.bg, CircleShape)
						.then(if (today) Modifier.border(Tokens.s1, Tokens.ink, CircleShape) else Modifier)
						.clickable { model.date = d.toKotlinLocalDate() },
						horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
						Text(d.dayOfMonth.toString(), color = color, style = MaterialTheme.typography.labelLarge)
						// A dot for a day with tasks. Its room stays free on the others, so all numbers line up.
						Box(Modifier.padding(top = Tokens.s2).size(Tokens.s6).background(if (count > 0) color else Color.Transparent, CircleShape))
					}
				}
			}
		}
		Text(date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(locale)), Modifier.padding(Tokens.s10),
			style = MaterialTheme.typography.titleMedium)
	}
}
