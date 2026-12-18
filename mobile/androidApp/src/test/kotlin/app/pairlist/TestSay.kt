package app.pairlist

import app.pairlist.ui.Say
import java.io.File
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

// The texts of one language, read from its strings.xml like Android would, for the wording rules that take a Say.
internal fun say(locale: Locale): Say {
	val folder = if (locale.language == "en") "values" else "values-${locale.language}"
	val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/res/$folder/strings.xml"))
	fun text(value: String) = value.replace("\\'", "'").replace("\\\"", "\"").replace("\\n", "\n")
	val strings = document.getElementsByTagName("string").let { list ->
		(0 until list.length).associate { (list.item(it) as Element).getAttribute("name") to text(list.item(it).textContent) }
	}
	val plurals = document.getElementsByTagName("plurals").let { list ->
		(0 until list.length).associate {
			val items = (list.item(it) as Element).getElementsByTagName("item")
			(list.item(it) as Element).getAttribute("name") to (0 until items.length).associate { i ->
				(items.item(i) as Element).getAttribute("quantity") to text(items.item(i).textContent)
			}
		}
	}
	fun name(group: Class<*>, id: Int) = group.fields.first { it.getInt(null) == id }.name
	return Say(
		{ id, args -> String.format(locale, strings.getValue(name(R.string::class.java, id)), *args) },
		{ id, n, args -> String.format(locale, plurals.getValue(name(R.plurals::class.java, id)).getValue(if (n == 1) "one" else "other"), *args) },
	)
}
