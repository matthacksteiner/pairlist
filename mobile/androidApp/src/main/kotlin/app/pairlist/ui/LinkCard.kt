package app.pairlist.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import app.pairlist.R
import app.pairlist.shared.Card
import app.pairlist.shared.hostOf

// What a shared link leads to. A tap opens it. [lines] limits the text where the card is only a preview.
@Composable
internal fun LinkCard(card: Card, modifier: Modifier = Modifier, lines: Int = Int.MAX_VALUE) {
	val links = LocalUriHandler.current
	// Without a browser there is nothing to open it with.
	Frame(modifier, { runCatching { links.openUri(card.url) } }) {
		Row(horizontalArrangement = Arrangement.spacedBy(Tokens.s8), verticalAlignment = Alignment.CenterVertically) {
			Text(card.by, Modifier.weight(1f), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
			Icon(painterResource(R.drawable.ic_link), null, Modifier.size(Tokens.s16), tint = Tokens.muted)
		}
		if (card.text.isNotEmpty()) Text(card.text, maxLines = lines, overflow = TextOverflow.Ellipsis)
		val source = listOf(hostOf(card.url).takeIf { it != card.by }.orEmpty(), if (card.date.isEmpty()) "" else mediumDate(card.date))
			.filter(String::isNotEmpty).joinToString(" · ")
		if (source.isNotEmpty()) Text(source, color = Tokens.muted)
	}
}

// Stands where the card will be while the page is read.
@Composable
internal fun LoadingCard(modifier: Modifier = Modifier) = Frame(modifier, null) {
	Text(stringResource(R.string.ui_loading_preview), color = Tokens.muted)
}

@Composable
private fun Frame(modifier: Modifier, open: (() -> Unit)?, content: @Composable ColumnScope.() -> Unit) {
	val shape = RoundedCornerShape(Tokens.surfaceRadius)
	val border = BorderStroke(Tokens.s1, if (LocalDark.current) Tokens.field else Tokens.line)
	val inside = @Composable {
		ProvideTextStyle(MaterialTheme.typography.bodyMedium) {
			Column(Modifier.padding(Tokens.s12), Arrangement.spacedBy(Tokens.s4), content = content)
		}
	}
	if (open == null) Surface(modifier.fillMaxWidth(), shape, Color.Transparent, Tokens.ink, border = border, content = inside)
	else Surface(open, modifier.fillMaxWidth(), shape = shape, color = Color.Transparent, contentColor = Tokens.ink, border = border, content = inside)
}
