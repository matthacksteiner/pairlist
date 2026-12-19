package app.pairlist

import app.pairlist.shared.localOrigin
import app.pairlist.shared.parseTask
import app.pairlist.ui.IntroPage.*
import app.pairlist.ui.introPages
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import kotlinx.datetime.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IntroTest {
	// An update from a version without the introduction skips it; a fresh install shows it.
	@Test fun introDefault() {
		assertTrue(introDefault("https://tasks.example.org"))
		assertTrue(introDefault(localOrigin))
		assertFalse(introDefault(""))
	}

	@Test fun pages() {
		assertEquals(listOf(Type, Speak, Remind), introPages(local = true, voice = false))
		assertEquals(listOf(Type, Share, Remind), introPages(local = false, voice = false))
		assertEquals(listOf(Type, Speak, Share, Remind), introPages(local = false, voice = true))
	}

	// The example on the first page must read as tomorrow at 8 with priority 1 in its own language.
	@Test fun examples() {
		val now = LocalDateTime(2026, 12, 19, 10, 0)
		for (lang in listOf("", "de", "es", "fr", "it", "nl")) {
			val file = File("src/main/res/values${if (lang.isEmpty()) "" else "-$lang"}/strings.xml")
			val strings = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).getElementsByTagName("string")
			val example = (0 until strings.length).map { strings.item(it) }
				.first { it.attributes.getNamedItem("name").nodeValue == "ui_intro_type_example" }.textContent
			val parsed = parseTask(example, emptyList(), now, emptyList(), 0, lang = lang)
			assertEquals(lang, "2026-12-20", parsed.due)
			assertEquals(lang, "2026-12-20T08:00", parsed.alarm)
			assertEquals(lang, 1, parsed.priority)
			assertFalse(lang, parsed.title.contains("p1"))
		}
	}
}
