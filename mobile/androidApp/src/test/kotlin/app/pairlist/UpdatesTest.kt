package app.pairlist

import android.content.pm.PackageInstaller
import app.pairlist.shared.Installed
import app.pairlist.shared.Update
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandler
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UpdatesTest {
	private val url = "https://example.test/latest/update.json"
	private val file = """{"build":11,"apk":"https://example.test/a.apk","size":3,"sha256":"cd","certificate":"ab","minSdk":26,"protocol":1}"""
	// SHA-256 of "abc".
	private val update = Update(build = 11, apk = "https://example.test/a.apk", size = 3, certificate = "ab", minSdk = 26, protocol = 1,
		sha256 = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")

	private fun client(answer: MockRequestHandler) = HttpClient(MockEngine(answer)) { expectSuccess = false }

	@Test fun followsTheRedirectToTheFile() = runBlocking {
		val moved = client {
			if (it.url.encodedPath == "/latest/update.json") respond("", HttpStatusCode.Found, headersOf(HttpHeaders.Location, "https://files.example.test/1"))
			else respond(file)
		}
		assertEquals(file, fetchUpdate(moved, url))
	}

	@Test fun aMissingReleaseIsNoUpdate() = runBlocking {
		// Taken back, so an earlier offer goes too.
		assertEquals("", fetchUpdate(client { respondError(HttpStatusCode.NotFound) }, url))
		// Nothing is known, so an earlier offer stays.
		assertNull(fetchUpdate(client { respond(file, HttpStatusCode.ServiceUnavailable) }, url))
		assertNull(fetchUpdate(client { throw IOException("offline") }, url))
	}

	@Test fun aPageInsteadOfTheFileIsNoUpdate() = runBlocking {
		assertNull(fetchUpdate(client { respond("<!doctype html>") }, url))
		assertNull(fetchUpdate(client { respond(file + " ".repeat(300 * 1024)) }, url))
	}

	@Test fun aCheckByHandAlwaysHasAnAnswer() {
		val old = Installed(build = 10, certificate = "ab", sdk = 30, notes = emptyList())
		// It can be installed, so the sheet opens instead.
		assertNull(withoutUpdate(file, old))
		assertEquals(R.string.ui_update_none, withoutUpdate(file, old.copy(build = 11)))
		assertEquals(R.string.ui_update_none, withoutUpdate("", old))
		assertEquals(R.string.ui_update_no_check, withoutUpdate(null, old))
	}

	@Test fun aReleaseSignedByOthersDoesNotLook() {
		val own = Installed(build = 10, certificate = "ab", sdk = 30, notes = emptyList())
		assertTrue(signedFor("AB", own))
		assertFalse(signedFor("ff", own))
		// Built with -PupdateUrl.
		assertTrue(signedFor("", own))
	}

	@Test fun writesTheWholeFile() = runBlocking {
		val out = ByteArrayOutputStream()
		var part = 0f
		download(client { respond("abc") }, update.copy(sha256 = update.sha256.uppercase()), out) { part = it }
		assertContentEquals("abc".encodeToByteArray(), out.toByteArray())
		assertEquals(1f, part)
	}

	@Test fun refusesAnotherChecksum() = runBlocking {
		assertFailsWith<BadFile> { download(client { respond("abd") }, update, ByteArrayOutputStream()) {} }
		Unit
	}

	@Test fun refusesALongerFile() = runBlocking {
		val out = ByteArrayOutputStream()
		assertFailsWith<BadFile> { download(client { respond("abcd") }, update, out) {} }
		assertTrue(out.size() <= 3)
	}

	@Test fun refusesAShorterFile() = runBlocking {
		assertFailsWith<BadFile> { download(client { respond("ab") }, update, ByteArrayOutputStream()) {} }
		Unit
	}

	@Test fun aFailedDownloadIsNotABadFile() = runBlocking {
		assertFailsWith<IOException> { download(client { respondError(HttpStatusCode.NotFound) }, update, ByteArrayOutputStream()) {} }
		Unit
	}

	@Test fun cancellingInTheDialogIsNoError() {
		assertEquals(UpdateStep.Idle, afterStatus(PackageInstaller.STATUS_FAILURE_ABORTED, asked = true))
		// Nobody was asked, so something else stopped it.
		assertEquals(UpdateStep.Failed(R.string.ui_update_failed), afterStatus(PackageInstaller.STATUS_FAILURE_ABORTED, asked = false))
	}

	@Test fun tooLittleSpaceIsNamed() =
		assertEquals(UpdateStep.Failed(R.string.ui_update_no_space), afterStatus(PackageInstaller.STATUS_FAILURE_STORAGE, asked = false))

	@Test fun aCancelledDownloadReportsNothingMore() {
		val attempt = Updates.begin()
		Updates.report(attempt, UpdateStep.Loading(.4f))
		assertEquals(UpdateStep.Loading(.4f), Updates.step.value)
		Updates.stop()
		Updates.report(attempt, UpdateStep.Loading(.5f))
		assertEquals(UpdateStep.Idle, Updates.step.value)
	}

	@Test fun aResultOfAnEarlierSessionIsIgnored() {
		Updates.stop()
		Updates.session = 2
		Updates.result(1, PackageInstaller.STATUS_FAILURE, null)
		assertEquals(UpdateStep.Idle, Updates.step.value)
		Updates.result(2, PackageInstaller.STATUS_FAILURE, null)
		assertEquals(UpdateStep.Failed(R.string.ui_update_failed), Updates.step.value)
	}
}
