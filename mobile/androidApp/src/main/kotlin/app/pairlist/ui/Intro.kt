package app.pairlist.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import app.pairlist.R
import app.pairlist.shared.State
import app.pairlist.shared.parseTask
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.launch
import kotlinx.datetime.toKotlinLocalDateTime

enum class IntroPage { Type, Speak, Share, Remind }

// Voice input is offered where it can work: with the server's speech service, or with an own key on the device.
// Sharing needs a server.
fun introPages(local: Boolean, voice: Boolean): List<IntroPage> = buildList {
	add(IntroPage.Type)
	if (local || voice) add(IntroPage.Speak)
	if (!local) add(IntroPage.Share)
	add(IntroPage.Remind)
}

// Shown once after the first start, and again from the account. Skip, Back on the first page and Start all end it.
@Composable
fun Intro(state: State, local: Boolean, onDone: () -> Unit) {
	val pages = remember(local, state.voice) { introPages(local, state.voice) }
	val pager = rememberPagerState { pages.size }
	val scope = rememberCoroutineScope()
	val last = pager.currentPage == pages.lastIndex
	BackHandler { if (pager.currentPage == 0) onDone() else scope.launch { pager.animateScrollToPage(pager.currentPage - 1) } }
	Column(Modifier.fillMaxSize().safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
		Row(Modifier.fillMaxWidth().padding(horizontal = Tokens.s12), horizontalArrangement = Arrangement.End) {
			TextButton(onDone) { Text(stringResource(R.string.ui_skip)) }
		}
		HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth()) { index ->
			Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
				Column(Modifier.widthIn(max = Tokens.maxFormWidth).fillMaxWidth().verticalScroll(rememberScrollState())
					.padding(Tokens.s24), verticalArrangement = Arrangement.spacedBy(Tokens.s16)) {
					Page(pages[index], state, local)
				}
			}
		}
		Row(Modifier.padding(top = Tokens.s8), horizontalArrangement = Arrangement.spacedBy(Tokens.s8)) {
			for (i in pages.indices) Box(Modifier.size(Tokens.s8).clip(CircleShape)
				.background(if (i == pager.currentPage) Tokens.ink else Tokens.line))
		}
		Box(Modifier.widthIn(max = Tokens.maxFormWidth).fillMaxWidth().padding(Tokens.s24)) {
			AccentButton(stringResource(if (last) R.string.ui_start else R.string.text_continue)) {
				if (last) onDone() else scope.launch { pager.animateScrollToPage(pager.currentPage + 1) }
			}
		}
	}
}

@Composable
private fun Page(page: IntroPage, state: State, local: Boolean) {
	val (icon, title, body) = when (page) {
		IntroPage.Type -> Triple(R.drawable.ic_pencil, R.string.ui_intro_type_title, R.string.ui_intro_type_body)
		IntroPage.Speak -> Triple(R.drawable.ic_mic, R.string.ui_intro_speak_title, R.string.ui_intro_speak_body)
		IntroPage.Share -> Triple(R.drawable.ic_users, R.string.ui_intro_share_title, R.string.ui_intro_share_body)
		IntroPage.Remind -> Triple(R.drawable.ic_bell, R.string.ui_intro_remind_title, R.string.ui_intro_remind_body)
	}
	Icon(painterResource(icon), null, Modifier.size(Tokens.s28), tint = Tokens.ink)
	Text(stringResource(title), style = MaterialTheme.typography.headlineMedium)
	if (page == IntroPage.Type) TypeExample()
	Text(stringResource(body), style = MaterialTheme.typography.bodyLarge)
	when (page) {
		IntroPage.Speak -> if (local) Text(stringResource(R.string.ui_intro_speak_local), color = Tokens.muted)
		IntroPage.Share -> if (state.me.id == 1L) Text(stringResource(R.string.ui_intro_share_invite), color = Tokens.muted)
		IntroPage.Remind -> EnableReminders()
		IntroPage.Type -> Unit
	}
}

// The example as the quick input reads it: the recognized parts marked, then the task they make.
@Composable
private fun TypeExample() {
	val example = stringResource(R.string.ui_intro_type_example)
	val locale = LocalConfiguration.current.locales[0]
	val parsed = remember(example) {
		parseTask(example, emptyList(), java.time.LocalDateTime.now().toKotlinLocalDateTime(), emptyList(), 0, lang = appLanguage())
	}
	val marked = highlight(parsed.marks).filter(AnnotatedString(example)).text
	Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(Tokens.controlRadius)).background(Tokens.field).padding(Tokens.s16),
		verticalArrangement = Arrangement.spacedBy(Tokens.s12)) {
		Text(marked, style = MaterialTheme.typography.bodyLarge)
		HorizontalDivider(color = Tokens.line)
		Text(parsed.title, style = MaterialTheme.typography.titleMedium)
		Row(horizontalArrangement = Arrangement.spacedBy(Tokens.s16), verticalAlignment = Alignment.CenterVertically) {
			val at = runCatching { java.time.LocalDateTime.parse(parsed.alarm) }.getOrNull()
			if (at != null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Tokens.s6)) {
				Icon(painterResource(R.drawable.ic_calendar), null, Modifier.size(Tokens.s16), tint = Tokens.muted)
				Text(at.format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(locale)),
					color = Tokens.muted, style = MaterialTheme.typography.bodyMedium)
			}
			parsed.priority?.let { priority ->
				Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Tokens.s6)) {
					Icon(painterResource(R.drawable.ic_flag), null, Modifier.size(Tokens.s16), tint = priorityColor(priority))
					Text("P$priority", color = Tokens.muted, style = MaterialTheme.typography.bodyMedium)
				}
			}
		}
	}
}
