package app.pairlist

import app.pairlist.shared.Card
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

	@Test fun onlyALinkAtAnEndGetsACard() {
		assertEquals("https://x.y/a", sharedLink(null, " https://x.y/a\n"))
		assertEquals("https://x.y/a", sharedLink(null, "Look at this https://x.y/a"))
		assertEquals("https://x.y/a", sharedLink(null, "https://x.y/a Look at this"))
		assertEquals("https://x.y/a", sharedLink("https://x.y/a", null))
		assertNull(sharedLink(null, "See https://x.y/a for details"))
		assertNull(sharedLink(null, "https://x.y/a https://x.y/b"))
		assertNull(sharedLink(null, "Buy milk"))
		assertNull(sharedLink(null, null))
	}

	@Test fun pageNamesTheTaskUnlessTheOtherAppDid() {
		val url = "https://x.y/a"
		val page = Preview("Page", Card(url, "x.y", "", ""))
		val named = page.card.copy(text = "Page")
		assertEquals(Linked("Page", "", page.card), withPreview(null, url, url, page))
		assertEquals(Linked("Page", "", page.card), withPreview(url, url, url, page))
		assertEquals(Linked("Subject", "", named), withPreview("Subject", url, url, page))
		assertEquals(Linked("Look", "at this", named), withPreview("", "Look\nat this $url", url, page))
		assertEquals(Linked("Page", "", page.card), withPreview("Page", url, url, page))
		assertEquals(Linked("Look", "", named), withPreview(null, "$url Look", url, page))
		assertEquals(Linked("Page", "", page.card), withPreview(url, null, url, page))
	}

	@Test fun pageTitleStaysWhenTheOtherAppNamesTheTask() {
		val url = "https://x.y/a"
		val mars = Preview("Mars", Card(url, "x.y", "Marsupials", ""))
		assertEquals("Mars\nMarsupials", withPreview("Look", url, url, mars).card.text)
		val cut = Preview("A long…", Card(url, "x.y", "A long post", ""))
		assertEquals("A long post", withPreview("Look", url, url, cut).card.text)
	}

	@Test fun nothingUsableIsNull() {
		assertNull(shared(null, null))
		assertNull(shared(" ", "\n "))
	}
}
