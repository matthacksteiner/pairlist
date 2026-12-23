package app.pairlist.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UpdateTest {
	private fun note(id: Int) = Note(id, "New $id", "Neu $id")
	private val installed = Installed(build = 10, certificate = "ab", sdk = 30, notes = listOf(note(2), note(1)))
	private val update = Update(build = 11, apk = "https://example.test/a.apk", size = 1, sha256 = "cd", certificate = "ab", minSdk = 26, protocol = 1,
		notes = listOf(note(3), note(2), note(1)))
	private val state = State(Me(1, "a"))

	@Test fun aNewerBuildWithNewNotesHints() = assertTrue(update.hints(installed, seen = 0))

	@Test fun noHintWithoutNewNotes() {
		val quiet = update.copy(notes = installed.notes)
		assertFalse(quiet.hints(installed, seen = 0))
		assertTrue(quiet.fits(installed))
	}

	@Test fun sameOrOlderBuildDoesNotFit() {
		assertFalse(update.copy(build = 10).fits(installed))
		assertFalse(update.copy(build = 9).hints(installed, seen = 0))
	}

	@Test fun foreignCertificateDoesNotFit() {
		assertFalse(update.copy(certificate = "ff").fits(installed))
		assertTrue(update.copy(certificate = "AB").fits(installed))
	}

	@Test fun tooNewAndroidDoesNotFit() {
		assertFalse(update.copy(minSdk = 31).fits(installed))
		assertTrue(update.copy(minSdk = 30).fits(installed))
	}

	@Test fun severalSkippedVersionsListAllMissingNotes() =
		assertEquals(listOf(5, 4, 3), update.copy(notes = listOf(note(5), note(4)) + update.notes).missing(installed).map { it.id })

	@Test fun dismissedNotesStayAwayUntilANewerEntry() {
		assertFalse(update.hints(installed, seen = 3))
		assertTrue(update.copy(notes = listOf(note(4)) + update.notes).hints(installed, seen = 3))
	}

	@Test fun dismissedNotesDoNotHideALaterEntryAfterADowngrade() {
		val older = installed.copy(build = 5, notes = emptyList())
		assertFalse(update.hints(older, seen = 3))
		assertTrue(update.copy(notes = listOf(note(4)) + update.notes).hints(older, seen = 3))
	}

	@Test fun olderServerIsNotEnough() {
		assertFalse(update.needsServer(state, local = false))
		assertTrue(update.copy(protocol = 2).needsServer(state, local = false))
		assertFalse(update.copy(protocol = 2).needsServer(state.copy(protocol = 2), local = false))
		assertFalse(update.copy(protocol = 2).needsServer(state, local = true))
	}

	@Test fun unreadableFilesMeanNoUpdate() {
		for (text in listOf("", "<!doctype html>", "{}", "[]", "null")) assertNull(parseUpdate(text), text)
		for (text in listOf("", "{}", "null")) assertEquals(emptyList(), parseNotes(text), text)
		val file = """{"build":11,"apk":"https://example.test/a.apk","size":1,"sha256":"cd","certificate":"ab","minSdk":26,"protocol":1,"later":true,
			"notes":[{"id":3,"en":"New 3","de":"Neu 3","fr":"Nouveau 3"}]}"""
		assertEquals(update.copy(notes = listOf(note(3))), parseUpdate(file))
		// Without it nobody knows whether the server is new enough.
		assertNull(parseUpdate(file.replace("\"protocol\":1,", "")))
	}

	@Test fun checksAreDue() {
		val now = 1_000_000_000_000
		assertFalse(checkDue(now, now + 1))
		assertTrue(checkDue(now, now))
		assertTrue(checkDue(now, 0))
		assertFalse(checkDue(now, now + checkAgain))
		// The clock was ahead at the last check.
		assertTrue(checkDue(now, now + 2 * checkAgain))
	}

	@Test fun germanOnlyForGerman() {
		assertEquals("Neu 1", note(1).text("de"))
		for (language in listOf("en", "fr", "")) assertEquals("New 1", note(1).text(language))
	}
}
