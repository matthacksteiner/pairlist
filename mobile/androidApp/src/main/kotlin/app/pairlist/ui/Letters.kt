package app.pairlist.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

// Where the one letter was typed that turns [old] into [next], or -1 for anything else: a pasted text, a corrected or
// swiped word, a space, a deletion.
internal fun typedAt(old: String, next: TextFieldValue): Int {
	val at = next.selection.end - 1
	val text = next.text
	if (text.length != old.length + 1 || !next.selection.collapsed || at < 0) return -1
	if (text[at].isWhitespace() || text[at].isSurrogate()) return -1
	return if (text.removeRange(at, at + 1) == old) at else -1
}

private class Letter(val at: Int) {
	val shown = Animatable(0f)
}

// The letters just typed, which rise into place one by one. The text itself is there at once, only its drawing is late.
@Stable
internal class Letters(private val scope: CoroutineScope) {
	private var fresh by mutableStateOf(listOf<Letter>())
	private var layout by mutableStateOf<TextLayoutResult?>(null)
	// Kept apart from the field, as two letters can arrive before it is composed again.
	private var text = ""

	fun sync(now: String) { text = now }

	fun place(result: TextLayoutResult) { layout = result }

	fun type(next: TextFieldValue, animate: Boolean) {
		if (next.text == text) return
		val at = typedAt(text, next)
		text = next.text
		// Letters typed at the end leave the ones before them where they are. After any other change they just stand there.
		if (at < 0 || !animate) { fresh = emptyList(); return }
		val letter = Letter(at)
		fresh = fresh.filter { it.at < at } + letter
		scope.launch {
			letter.shown.animateTo(1f, tween(Tokens.fast, easing = Tokens.ease))
			fresh = fresh - letter
		}
	}

	// Leaves the fresh letters out of the text, but keeps their room and their mark.
	@Composable
	fun hidden(look: VisualTransformation): VisualTransformation {
		val moving = fresh
		if (moving.isEmpty()) return look
		return VisualTransformation { text ->
			val shown = look.filter(text)
			TransformedText(buildAnnotatedString {
				append(shown.text)
				for (letter in moving) if (letter.at < shown.text.length) addStyle(SpanStyle(color = Color.Transparent), letter.at, letter.at + 1)
			}, shown.offsetMapping)
		}
	}

	// Draws each of them on its way over the text.
	fun modifier(measurer: TextMeasurer, style: TextStyle) = Modifier.drawWithContent {
		drawContent()
		val result = layout ?: return@drawWithContent
		val text = result.layoutInput.text
		for (letter in fresh) if (letter.at < text.length) {
			val shown = letter.shown.value
			val glyph = measurer.measure(text.text.substring(letter.at, letter.at + 1), style)
			val top = result.getLineBaseline(result.getLineForOffset(letter.at)) - glyph.firstBaseline
			drawText(glyph, topLeft = Offset(result.getHorizontalPosition(letter.at, true), top + Tokens.s8.toPx() * (1 - shown)), alpha = shown)
		}
	}
}

@Composable
internal fun rememberLetters(text: String): Letters {
	val scope = rememberCoroutineScope()
	val letters = remember { Letters(scope) }
	SideEffect { letters.sync(text) }
	return letters
}
