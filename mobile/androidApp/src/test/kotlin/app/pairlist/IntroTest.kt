package app.pairlist

import app.pairlist.shared.localOrigin
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IntroTest {
	// An update from a version without the introduction skips it; a fresh install shows it.
	@Test fun introDefault() {
		assertTrue(introDefault("https://tasks.example.org"))
		assertTrue(introDefault(localOrigin))
		assertFalse(introDefault(""))
	}
}
