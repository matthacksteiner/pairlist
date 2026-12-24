package app.pairlist

import app.pairlist.shared.Card
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandler
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PreviewTest {
	// Android's own reader of HTML is missing in unit tests.
	private fun plain(html: String) = html.replace("<br>", "\n").replace(Regex("<[^>]*>"), "").replace("&amp;", "&").replace("&quot;", "\"")

	private fun client(answer: MockRequestHandler) = HttpClient(MockEngine(answer)) { expectSuccess = false }
	private fun type(value: String) = headersOf(HttpHeaders.ContentType, value)
	private fun post(text: String) = """{"author_name":"Ann","html":"<blockquote><p lang=\"en\">$text</p>&mdash; Ann (@ann) <a href=\"https://x.com/ann/status/1\">December 23, 2026</a></blockquote>"}"""
	private val address = "https://x.com/ann/status/1"

	@Test fun pageGivesTitleSiteAndText() {
		val html = """<title>Other</title><meta content='Tea &amp; "cake" > all' property="og:title"><meta property=og:site_name content=Example>
			<meta name="description" content="How to
			make it">"""
		assertEquals(Preview("Tea & \"cake\" > all", Card("https://www.example.com/a", "Example", "How to make it", "")), readPage("https://www.example.com/a", html, ::plain))
	}

	@Test fun pageWithoutMetaUsesItsTitleAndHost() {
		assertEquals(Preview("Tea", Card("https://www.example.com/a", "example.com", "", "")), readPage("https://www.example.com/a", "<title>\n Tea </title>", ::plain))
		assertNull(readPage("https://example.com/a", "<p>Tea</p>", ::plain))
	}

	@Test fun loginPageThatOnlyNamesTheSiteIsNoPreview() {
		assertNull(readPage("https://www.example.com/p/1", "<title>Example</title>", ::plain))
		assertEquals("Example", readPage("https://www.example.com/", "<title>Example</title>", ::plain)?.title)
	}

	@Test fun firstSentenceNamesThePost() {
		assertEquals(Preview("Which public APIs are there?", Card(address, "Ann", "I made a list.\nHave a look.", "2026-12-23")),
			readPost(address, post("Which public APIs are there?<br><br>I made a list.<br>Have a look. <a href=\\\"#\\\">https://t.co/abc</a>"), ::plain))
	}

	@Test fun longSentenceIsCutAndStaysWhole() {
		val text = "word ".repeat(60).trim()
		val page = readPost(address, post(text), ::plain)!!
		assertEquals(text, page.card.text)
		assertEquals("word…", page.title.takeLast(5))
		assertEquals(true, page.title.length <= 140)
	}

	@Test fun postWithOnlyAPictureIsNamedAfterItsAuthor() {
		assertEquals(Preview("Ann · x.com", Card(address, "Ann", "", "2026-12-23")), readPost(address, post("https://t.co/abc"), ::plain))
	}

	@Test fun postIsReadFromTheEmbedService() = runBlocking {
		val web = client {
			assertEquals("publish.twitter.com", it.url.host)
			assertEquals(address, it.url.parameters["url"])
			respond(post("Hello"), headers = type("application/json; charset=utf-8"))
		}
		assertEquals(address, look(web, "$address?s=20&t=abc", ::plain)?.card?.url)
	}

	@Test fun pageKeepsItsOwnLetters() = runBlocking {
		val latin = "<title>Tür</title>".toByteArray(Charsets.ISO_8859_1)
		assertEquals("Tür", look(client { respond(latin, headers = type("text/html; charset=iso-8859-1")) }, "https://a.b/c", ::plain)?.title)
		val named = "<meta charset=\"iso-8859-1\"><title>Tür</title>".toByteArray(Charsets.ISO_8859_1)
		assertEquals("Tür", look(client { respond(named, headers = type("text/html")) }, "https://a.b/c", ::plain)?.title)
	}

	@Test fun nothingToShowIsNull() = runBlocking {
		val html = type("text/html")
		assertNull(look(client { throw IOException("offline") }, "https://a.b/c", ::plain))
		assertNull(look(client { respond("<title>Gone</title>", HttpStatusCode.NotFound, html) }, "https://a.b/c", ::plain))
		assertNull(look(client { respond("%PDF", headers = type("application/pdf")) }, "https://a.b/c", ::plain))
	}
}
