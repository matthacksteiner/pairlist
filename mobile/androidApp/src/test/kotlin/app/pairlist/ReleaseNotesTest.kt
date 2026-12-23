package app.pairlist

import app.pairlist.shared.Note
import app.pairlist.shared.json
import org.junit.Test
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ReleaseNotesTest {
	// Read strictly, not with parseNotes, which takes an unreadable file for an empty one.
	private val notes = json.decodeFromString<List<Note>>(File("src/main/assets/release-notes.json").readText())

	@Test fun newestFirstAndNoIdTwice() {
		assertTrue(notes.isNotEmpty())
		assertEquals(notes.map { it.id }.distinct().sortedDescending(), notes.map { it.id })
	}

	@Test fun shortInBothLanguages() {
		for (note in notes) for (text in listOf(note.en, note.de)) {
			assertTrue(text.isNotBlank() && text == text.trim(), "Entry ${note.id}")
			assertTrue(text.length <= 120, "Entry ${note.id} is longer than 120 characters")
		}
	}
}
