package app.pairlist

import app.pairlist.ui.themes
import androidx.compose.ui.graphics.toArgb
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Test
import org.w3c.dom.Element

class AppIconTest {
	private val android = "http://schemas.android.com/apk/res/android"
	private fun parse(path: String) = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(File(path))
	private fun elements(path: String, tag: String) = parse(path).getElementsByTagName(tag).let { nodes -> (0 until nodes.length).map { nodes.item(it) as Element } }

	// Every theme has a launcher entry with its own icon, and only Lemon's is on before the app picks one.
	@Test fun everyThemeHasALauncherEntry() {
		val aliases = elements("src/main/AndroidManifest.xml", "activity-alias").associateBy { "app.pairlist" + it.getAttributeNS(android, "name") }
		assertEquals(themes.map { iconAlias(it.id) }.toSet(), aliases.keys)
		for (theme in themes) {
			val alias = aliases.getValue(iconAlias(theme.id))
			val suffix = if (theme.id == "lemon") "" else "_${theme.id}"
			assertEquals(".PairActivity", alias.getAttributeNS(android, "targetActivity"))
			assertEquals("@mipmap/ic_launcher$suffix", alias.getAttributeNS(android, "icon"))
			assertEquals(if (theme.id == "lemon") "" else "false", alias.getAttributeNS(android, "enabled"))
			assertEquals("android.intent.category.LAUNCHER", (alias.getElementsByTagName("category").item(0) as Element).getAttributeNS(android, "name"))
		}
	}

	// The icon takes the brand colors of its theme.
	@Test fun iconColorsMatchTheThemes() {
		val colors = elements("src/main/res/values/themes.xml", "color").associate { it.getAttribute("name") to it.textContent.trim().uppercase() }
		fun hex(color: androidx.compose.ui.graphics.Color) = "#%06X".format(color.toArgb() and 0xffffff)
		for (theme in themes) {
			val suffix = if (theme.id == "lemon") "" else "_${theme.id}"
			assertEquals(theme.id, hex(theme.brand), colors["ic_launcher_background$suffix"])
			assertEquals(theme.id, hex(theme.onBrand), colors["ic_launcher_mark$suffix"])
		}
	}
}
