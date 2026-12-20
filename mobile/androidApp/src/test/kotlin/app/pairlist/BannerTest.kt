package app.pairlist

import app.pairlist.ui.showsBanner
import org.junit.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BannerTest {
	@Test fun nothingPendingShowsNothing() {
		assertFalse(showsBanner(Status(), waited = true))
	}

	@Test fun aWriteOnItsWayOnlineWaitsFirst() {
		assertFalse(showsBanner(Status(pending = 1), waited = false))
		assertTrue(showsBanner(Status(pending = 1), waited = true))
	}

	@Test fun offlineAndConflictsShowAtOnce() {
		assertTrue(showsBanner(Status(offline = true), waited = false))
		assertTrue(showsBanner(Status(pending = 1, offline = true), waited = false))
		assertTrue(showsBanner(Status(pending = 1, conflict = "Changed elsewhere"), waited = false))
	}
}
