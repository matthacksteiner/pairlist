package app.pairlist

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import app.pairlist.ui.typedName
import kotlin.test.assertEquals
import org.junit.Test

class TaskSheetTest {
	@Test fun aTypedLineBreakEndsTheName() {
		val before = TextFieldValue("Salat", TextRange(3))
		assertEquals(before to true, typedName(before, TextFieldValue("Sal\nat", TextRange(4))))
	}

	@Test fun pastedLineBreaksBecomeSpaces() {
		val (typed, finished) = typedName(TextFieldValue("Salat", TextRange(5)), TextFieldValue("Salat kaufen\nund\n\nwaschen", TextRange(25)))
		assertEquals(false, finished)
		assertEquals("Salat kaufen und waschen", typed.text)
		assertEquals(TextRange(24), typed.selection)
	}

	@Test fun theNameStopsAt300Characters() {
		assertEquals(300, typedName(TextFieldValue(""), TextFieldValue("a".repeat(301))).first.text.length)
	}
}
