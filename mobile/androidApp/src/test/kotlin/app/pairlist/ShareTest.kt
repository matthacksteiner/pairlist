package app.pairlist

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ShareTest {
	@Test fun subjectBecomesTitleAndTextTheNotes() {
		assertEquals(Shared("Page", "https://x.y/a"), shared("Page", "https://x.y/a"))
	}

	@Test fun sameSubjectAndTextKeepNotesEmpty() {
		assertEquals(Shared("Hi", ""), shared("Hi", "Hi"))
	}

	@Test fun singleLineTextIsTheTitle() {
		assertEquals(Shared("https://x.y/a", ""), shared(null, "  https://x.y/a  "))
	}

	@Test fun firstNonBlankLineIsTheTitle() {
		assertEquals(Shared("Buy milk", "and eggs\n  bread"), shared("", "\r\n\nBuy milk\r\nand eggs\r\n  bread "))
	}

	@Test fun titleWhitespaceCollapses() {
		assertEquals("a b", shared("a \t  b", null)!!.title)
	}

	@Test fun longTitleIsCutAndKeptInNotes() {
		val long = "w".repeat(350)
		assertEquals(Shared(long.take(300), long + "\n\nrest"), shared(long, "rest"))
		assertEquals(Shared(long.take(300), long), shared(null, long))
	}

	@Test fun notesAreCappedAt4000() {
		assertEquals(4000, shared("t", "n".repeat(5000))!!.notes.length)
	}

	@Test fun cuttingKeepsEmojiWhole() {
		val title = "w".repeat(299) + "😀" + "w"
		assertEquals("w".repeat(299), shared(title, null)!!.title)
	}

	@Test fun nothingUsableIsNull() {
		assertNull(shared(null, null))
		assertNull(shared(" ", "\n "))
	}
}
