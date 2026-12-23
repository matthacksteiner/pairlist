package app.pairlist

import app.pairlist.ui.ruleText
import java.io.File
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StringsTest {
	@Test fun languageKeysMatch() {
		fun keys(locale: String): Set<String> {
			val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/res/values$locale/strings.xml"))
			val names = listOf("string", "plurals").flatMap { tag ->
				val nodes = document.getElementsByTagName(tag)
				(0 until nodes.length).map { nodes.item(it).attributes.getNamedItem("name").nodeValue }
			}
			return names.toSet().also { assertEquals(names.size, it.size) }
		}
		assertEquals(keys(""), keys("-de"))
	}

	// The same wording as ruleText in public/input.js.
	@Test fun rulesInWords() {
		fun words(rule: String) = ruleText(rule, Locale.GERMAN, say(Locale.GERMAN)) to ruleText(rule, Locale.ENGLISH, say(Locale.ENGLISH))
		assertEquals("Mo, Mi" to "Mon, Wed", words("weekly:1,3"))
		assertEquals("3. Montag, letzter Werktag" to "3rd Monday, last weekday", words("monthly:3#1,-1#w"))
		assertEquals("1., 12., 22., letzter Tag" to "1st, 12th, 22nd, last day", words("monthly:1,12,22,-1"))
		assertEquals("3. Montag im Mai, 24. Dezember" to "3rd Monday of May, 24th of December", words("yearly:5/3#1,12/24"))
	}

	@Test fun noEmptyValues() {
		for (locale in listOf("", "-de")) {
			val strings = DocumentBuilderFactory.newInstance().newDocumentBuilder()
				.parse(File("src/main/res/values$locale/strings.xml")).getElementsByTagName("string")
			for (i in 0 until strings.length) {
				val node = strings.item(i)
				assertTrue(node.attributes.getNamedItem("name").nodeValue + locale, node.textContent.isNotBlank())
			}
		}
	}

	// A text written into the code would show in English in every language.
	@Test fun messagesAreTranslated() {
		val inCode = File("src/main/kotlin").walk().filter { it.extension == "kt" }
			.flatMap { Regex("""\bmessage\("[^"]*""").findAll(it.readText()) }.map { it.value }.toList()
		assertEquals(emptyList<String>(), inCode)
		assertEquals("Posición 2 / 5", say(Locale.forLanguageTag("es"))(R.string.position, 2, 5))
	}
}
