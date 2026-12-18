package app.pairlist.shared

import kotlinx.datetime.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private val wednesday = LocalDateTime(2026, 12, 16, 16, 0)

private fun read(text: String, now: LocalDateTime = wednesday, lang: String = "") =
	parseTask(text, emptyList(), now, emptyList(), 0, lang)

private fun summary(text: String, lang: String): String {
	val t = read(text, lang = lang)
	val rule = t.repeat + (if (t.interval > 1) "*${t.interval}" else "") + (if (t.fromDone) "!" else "")
	return listOf(t.due, t.alarm.drop(11), rule, t.until, t.title, t.invalid).joinToString(" | ")
}

// input.test.js checks the web client against the same table.
class PhrasesTest {
	@Test
	fun understandsEveryPhrase() {
		val wrong = mutableListOf<String>()
		// A "# lang: fr" line sets the interface language for the lines below it.
		var lang = ""
		for (line in readResource("phrases.txt").lines()) {
			Regex("^# lang: (\\w+)").find(line)?.let { lang = it.groupValues[1] }
			if (line.isBlank() || line.startsWith("#")) continue
			val cells = line.split("|").map { it.trim() }
			val title = cells.getOrElse(5) { "" }
			fun check(text: String, name: String) {
				val expected = ((1..4).map { cells.getOrElse(it) { "" } } + name + false).joinToString(" | ")
				val found = summary(text, lang)
				if (found != expected) wrong.add("($lang) $text\n  expected $expected\n  found    $found")
			}
			check(cells[0], title)
			if (title.isEmpty()) check("Tee " + cells[0], "Tee")
		}
		assertTrue(wrong.isEmpty(), "\n" + wrong.joinToString("\n"))
	}

	@Test
	fun noDateClearsTheDueDate() {
		for (text in listOf("Tee kein Datum", "Tee no date")) {
			val t = read(text)
			assertTrue(t.noDate)
			assertEquals("Tee", t.title)
			assertEquals("", t.due)
		}
		assertFalse(read("Tee").noDate)
	}

	@Test
	fun intervalsOutsideTheLimitAreInvalid() {
		for (text in listOf("every 0 days", "every 400 days", "alle 0 Wochen")) assertTrue(read(text).invalid, text)
		assertFalse(read("every 365 days").invalid)
	}
}
