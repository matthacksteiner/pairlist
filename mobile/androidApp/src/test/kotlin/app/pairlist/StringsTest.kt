package app.pairlist

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StringsTest {
	@Test fun languageKeysMatch() {
		fun keys(locale: String): Set<String> {
			val strings = DocumentBuilderFactory.newInstance().newDocumentBuilder()
				.parse(File("src/main/res/values$locale/strings.xml")).getElementsByTagName("string")
			return (0 until strings.length).map {
				strings.item(it).attributes.getNamedItem("name").nodeValue
			}.toSet().also { assertEquals(strings.length, it.size) }
		}
		assertEquals(keys(""), keys("-de"))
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
}
