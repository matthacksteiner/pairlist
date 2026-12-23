package app.pairlist.shared

import app.pairlist.shared.local.nextOccurrence
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime

class RecurrenceTest {

	// Walking 2000 years day by day takes milliseconds each time, here far more than the limit.
	@Test fun anAncientDueDateCostsNoTime() {
		val task = mapOf("repeat" to "weekly:1", "due" to "0001-01-01", "zone" to "UTC", "interval" to 1L, "anchor" to 1L, "fromDone" to 0L, "alarm" to 0L)
		val time = measureTime {
			repeat(1500) { assertEquals("2026-01-12", nextOccurrence(task, 1767614400000)?.get("due")) }
		}
		assertTrue(time < 10.seconds, "$time")
	}
}
