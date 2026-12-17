package app.pairlist.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

// The cases of repeat.test.js.
class RepeatTest {
	// A Thursday, the third one of its month.
	private val day = "2026-12-17"
	private fun again(repeat: String, interval: Int = 1, due: String = day) = settle(readRule(repeat, interval, due)!!, due)

	@Test fun aRuleComesBackAsItWas() {
		for (repeat in listOf("hourly", "daily", "weekdays", "weekly", "weekly:1,4", "monthly", "last", "monthly:3#4", "monthly:-1", "monthly:15,-1",
			"monthly:-1#w", "yearly", "yearly:5/3#1")) for (interval in 1..2) assertEquals(repeat, again(repeat, interval).first)
		assertNull(readRule("fortnightly", 1, day))
	}

	@Test fun weekdaysBecomeTheShortestRule() {
		fun week(vararg days: Int, interval: Int = 1) = settle(Every("week", interval, days.toList()), day).first
		assertEquals("weekly:1,3", week(3, 1))
		assertEquals("weekly", week(1))
		assertEquals("weekdays", week(1, 2, 3, 4, 5))
		// Every second week from Monday to Friday is not every second weekday.
		assertEquals("weekly:1,2,3,4,5", week(1, 2, 3, 4, 5, interval = 2))
	}

	@Test fun theDayMovesToTheFirstOneThatFits() {
		fun due(repeat: String, from: String = day) = again(repeat, 1, from).second
		assertEquals(day, due("daily"))
		assertEquals(day, due("weekly"))
		assertEquals("2026-12-21", due("weekly:1,3"))
		assertEquals("2026-12-21", settle(Every("week", 1, listOf(1)), day).second)
		// A Saturday is no weekday.
		assertEquals("2026-12-21", due("weekdays", "2026-12-19"))
		assertEquals("2026-12-31", due("last"))
		assertEquals(day, due("monthly:3#4"))
		assertEquals("2026-12-31", due("monthly:-1"))
		assertEquals("2027-05-17", due("yearly:5/3#1"))
	}

	@Test fun theEndOfAMonthStaysThePlainRule() {
		assertEquals("monthly" to "2026-12-31", again("monthly", 1, "2026-12-31"))
	}

	@Test fun aMonthOffersItsDays() {
		assertEquals(listOf("monthly", "monthly:3#4", "last", "monthly:-1"), onChoices("month", day, "monthly"))
		// There is no fifth Thursday in most months.
		assertEquals(listOf("monthly", "last", "monthly:-1"), onChoices("month", "2026-12-31", "monthly"))
		assertEquals("monthly:15,-1#w", onChoices("month", day, "monthly:15,-1#w").last())
		assertEquals(listOf("yearly"), onChoices("year", day, "yearly"))
		assertEquals(listOf("yearly", "yearly:5/3#1"), onChoices("year", day, "yearly:5/3#1"))
	}

	@Test fun aPlainRuleCanNameItsDay() {
		assertEquals(listOf("weekly:4", "monthly:17", "yearly:12/17", "monthly:-1#4", ""),
			listOf("weekly", "monthly", "yearly", "last", "daily").map { named(it, day) })
	}
}
