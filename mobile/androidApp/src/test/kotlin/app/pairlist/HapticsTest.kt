package app.pairlist

import app.pairlist.ui.rampTicks
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HapticsTest {
	@Test fun theRampRisesWithinItsTime() {
		for (length in listOf(0, 12, 20)) {
			val ticks = rampTicks(300, length)
			assertTrue(ticks.size > 2, "$length")
			assertEquals(0, ticks.first().delay)
			// The ticks play for their own length too, and all of it ends by the long press.
			assertTrue(ticks.sumOf { it.delay + length } <= 300, "$length")
			assertTrue(ticks.zipWithNext().all { (a, b) -> b.scale > a.scale })
			assertTrue(ticks.last().scale <= 1f)
			assertTrue(ticks.drop(1).zipWithNext().all { (a, b) -> b.delay <= a.delay })
		}
	}

	@Test fun noTimeNoRamp() {
		assertTrue(rampTicks(0, 0).isEmpty())
		assertTrue(rampTicks(-50, 20).isEmpty())
		assertTrue(rampTicks(10, 20).isEmpty())
	}
}
