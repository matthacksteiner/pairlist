package app.pairlist

import androidx.core.text.HtmlCompat
import app.pairlist.shared.Card
import app.pairlist.shared.hostOf
import app.pairlist.shared.json
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.charset
import io.ktor.http.contentType
import io.ktor.utils.io.readRemaining
import java.net.URLEncoder
import java.nio.charset.Charset
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.io.readByteArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

// Reads the page behind a shared link, for the name of the task and its card. The phone asks the site itself, so no
// Pairlist server can be made to request an address.

// Apart from the client in Repo, which belongs to the server of the account. No cookie goes to the site.
private val client by lazy {
	HttpClient(OkHttp) {
		expectSuccess = false
		install(HttpTimeout) { connectTimeoutMillis = 5_000 }
	}
}

/** What a link leads to: a name for the task and its card. */
data class Preview(val title: String, val card: Card)

// Some pages carry long scripts before the lines that describe them.
private const val maxPage = 1024L * 1024
private const val patience = 6_000L
private const val longestTitle = 140

private val post = Regex("""^https?://(?:www\.|mobile\.)?(?:x|twitter)\.com/(?:i/web|[^/?#]+)/status/\d+""", RegexOption.IGNORE_CASE)
// Possessive, so a long page cannot make them slow or run out of stack.
private val metaTag = Regex("""<meta\b(?:[^>"']++|"[^"]*+"|'[^']*+')*+>""", RegexOption.IGNORE_CASE)
private val attribute = Regex("""([\w:-]++)\s*+=\s*+(?:"([^"]*+)"|'([^']*+)'|([^\s"'>]++))""")
private val titleTag = Regex("""<title\b[^>]*+>([^<]*+)</title""", RegexOption.IGNORE_CASE)
private val charsetName = Regex("""charset\s*=\s*["']?([\w-]+)""", RegexOption.IGNORE_CASE)
private val paragraph = Regex("""<p\b[^>]*>(.*?)</p>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
private val linkText = Regex("""<a\b[^>]*>([^<]*)</a>""", RegexOption.IGNORE_CASE)
private val trailingLinks = Regex("""(?:\s*(?:https://t\.co/\w+|pic\.twitter\.com/\w+))+\s*$""")
private val sentenceEnd = Regex("""[.!?…](?=\s)""")
private val spaces = Regex("""\s+""")

private fun plainText(html: String) = HtmlCompat.fromHtml(html, HtmlCompat.FROM_HTML_MODE_COMPACT).toString()

suspend fun look(url: String): Preview? = look(client, url, ::plainText)

// Null when there is nothing worth showing: offline, too slow, no web page, or one that only names the site.
internal suspend fun look(client: HttpClient, url: String, plain: (String) -> String): Preview? = try {
	withContext(Dispatchers.IO) {
		withTimeoutOrNull(patience) {
			// The pages of X are empty without a script. Its service for embedding posts has the text.
			val address = post.find(url)?.value
			if (address == null) fetch(client, url)?.let { readPage(url, it, plain) }
			else fetch(client, "https://publish.twitter.com/oembed?omit_script=1&dnt=1&url=" + URLEncoder.encode(address, "UTF-8"))
				?.let { readPost(address, it, plain) }
		}
	}
} catch (e: CancellationException) {
	throw e
} catch (_: Exception) {
	null
}

private suspend fun fetch(client: HttpClient, url: String): String? = client.prepareGet(url) {
	header(HttpHeaders.UserAgent, "Mozilla/5.0 (Android) Pairlist")
	header(HttpHeaders.Accept, "text/html,application/xhtml+xml,application/json")
	header(HttpHeaders.AcceptLanguage, Locale.getDefault().toLanguageTag())
}.execute { response ->
	val type = response.contentType()
	if (response.status != HttpStatusCode.OK || type?.contentSubtype !in setOf("html", "xhtml+xml", "json")) return@execute null
	val bytes = response.bodyAsChannel().readRemaining(maxPage).readByteArray()
	val named = type?.charset() ?: charsetName.find(String(bytes, 0, minOf(bytes.size, 2048), Charsets.ISO_8859_1))
		?.let { runCatching { Charset.forName(it.groupValues[1]) }.getOrNull() }
	String(bytes, named ?: Charsets.UTF_8)
}

internal fun readPage(url: String, html: String, plain: (String) -> String): Preview? {
	val meta = mutableMapOf<String, String>()
	for (tag in metaTag.findAll(html)) {
		val fields = attribute.findAll(tag.value).associate { it.groupValues[1].lowercase() to it.groupValues.drop(2).joinToString("") }
		val name = fields["property"] ?: fields["name"] ?: continue
		val content = plain(fields["content"].orEmpty()).replace(spaces, " ").trim()
		if (content.isNotEmpty()) meta.putIfAbsent(name.lowercase(), content)
	}
	val title = meta["og:title"] ?: meta["twitter:title"]
		?: titleTag.find(html)?.let { plain(it.groupValues[1]).replace(spaces, " ").trim() }?.takeIf(String::isNotEmpty) ?: return null
	val host = hostOf(url)
	val site = meta["og:site_name"] ?: host
	// Behind a login every page is called like the site, and the address says more.
	val inside = url.substringAfter("://").substringAfter('/', "").isNotEmpty()
	if (inside && (title.equals(site, true) || host.split('.').any { it.equals(title, true) })) return null
	val text = meta["og:description"] ?: meta["description"] ?: meta["twitter:description"] ?: ""
	return Preview(title.cut(300), Card(url, site.cut(120), text.cut(1000), ""))
}

// The first sentence names the task, the rest stands in the card.
internal fun readPost(url: String, answer: String, plain: (String) -> String): Preview? {
	val fields = json.parseToJsonElement(answer).jsonObject
	val html = fields["html"]?.jsonPrimitive?.content ?: return null
	val author = fields["author_name"]?.jsonPrimitive?.content.orEmpty().ifBlank { hostOf(url) }.cut(120)
	val text = plain(paragraph.find(html)?.groupValues?.get(1).orEmpty()).replace(trailingLinks, "").replace(Regex("""\s*\n\s*"""), "\n").trim()
	val day = linkText.findAll(html).lastOrNull()?.groupValues?.get(1).orEmpty()
	val date = runCatching { LocalDate.parse(day, DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.ENGLISH)).toString() }.getOrDefault("")
	// Only a picture or a link.
	if (text.isEmpty()) return Preview("$author · ${hostOf(url)}", Card(url, author, "", date))
	val line = text.substringBefore('\n')
	val first = sentenceEnd.findAll(line).firstOrNull { it.range.first >= 20 }?.let { line.take(it.range.last + 1) } ?: line
	if (first.length <= longestTitle) return Preview(first, Card(url, author, text.removePrefix(first).trim().cut(1000), date))
	val short = first.cut(longestTitle - 1)
	return Preview(short.substringBeforeLast(' ', short) + "…", Card(url, author, text.cut(1000), date))
}
