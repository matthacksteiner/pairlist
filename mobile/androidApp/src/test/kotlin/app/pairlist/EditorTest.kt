package app.pairlist

import app.pairlist.shared.*
import app.pairlist.ui.previewTitle
import app.pairlist.ui.replaceChoice
import app.pairlist.ui.typedAt
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import kotlinx.datetime.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

class EditorTest {
	private val projects = listOf(Project(0, "Inbox"), Project(1, "Home"), Project(2, "Work"))
	private val sections = listOf(Section(1, "Kitchen"), Section(2, "Desk"))
	private val start = Task(0, p = 1, section = "Kitchen")
	private fun parse(title: String) = parseTask(title, projects, LocalDateTime(2026, 12, 16, 12, 0), sections, start.p)

	@Test fun anotherProjectLeavesTheSectionBehind() {
		val typed = parse("Tea #Work")
		val moved = start.previewTitle(typed, null, start)
		assertEquals(2L to "", moved.p to moved.section)
		// Taking the project out of the title again brings both back.
		val back = moved.previewTitle(parse("Tea"), typed, start)
		assertEquals(1L to "Kitchen", back.p to back.section)
		val named = moved.previewTitle(parse("Tea #Work /Desk"), typed, start)
		assertEquals(2L to "Desk", named.p to named.section)
		assertEquals("Kitchen", start.previewTitle(parse("Tea #Home"), null, start).section)
	}

	@Test fun onlyATypedLetterRises() {
		fun at(old: String, next: String, cursor: Int = next.length) = typedAt(old, TextFieldValue(next, TextRange(cursor)))
		assertEquals(0, at("", "T"))
		assertEquals(2, at("Te", "Tea"))
		assertEquals(1, at("Ta", "Tea", 2))
		// The second of two equal letters.
		assertEquals(2, at("Al", "All"))
		assertEquals(-1, at("Tea", "Tea "))
		assertEquals(-1, at("Tea", "Te"))
		assertEquals(-1, at("Teh", "The "))
		assertEquals(-1, at("", "Make tea"))
	}

	@Test fun repetitionBringsItsEnd() {
		val typed = parse("Tea every 3rd monday until 31 Dec 2027")
		val repeating = start.previewTitle(typed, null, start)
		assertEquals("monthly:3#1" to "2027-12-31", repeating.repeat to repeating.until)
		// Without the end in the title it repeats forever, without the repetition the old one is back.
		val open = parse("Tea every 3rd monday")
		assertEquals("", repeating.previewTitle(open, typed, start).until)
		val before = start.copy(due = "2026-12-20", repeat = "daily", until = "2026-12-24")
		val back = before.previewTitle(open, null, before).previewTitle(parse("Tea"), open, before)
		assertEquals("daily" to "2026-12-24", back.repeat to back.until)
	}

	@Test fun noDateInTheTitleClearsTheDate() {
		val before = start.copy(due = "2026-12-20", alarm = 5, repeat = "daily", until = "2026-12-24")
		val typed = parse("Tea no date")
		val none = before.previewTitle(typed, null, before)
		assertEquals(listOf("", 0L, "", ""), listOf(none.due, none.alarm, none.repeat, none.until))
		assertEquals(before, none.previewTitle(parse("Tea"), typed, before))
		// A completed series would otherwise ask for a due date and could not be saved.
		val done = before.copy(done = 1).previewTitle(typed, null, before)
		assertEquals("" to "", done.repeat to done.until)
		assertEquals("daily" to "2026-12-24", done.previewTitle(parse("Tea"), typed, before).let { it.repeat to it.until })
	}

	@Test fun newChoiceReplacesTheOldOne() {
		val title = "Tea #Home /Kitchen p1 #Wo"
		assertEquals("Tea p1 #Work " to 13, replaceChoice(title, parse(title).marks, 22, 25, listOf("#", "/"), "#Work "))
		// Also when the old one stands behind the cursor.
		val behind = "Tea #Wo milk #Home"
		assertEquals("Tea #Work milk " to 10, replaceChoice(behind, parse(behind).marks, 4, 7, listOf("#", "/"), "#Work "))
	}
}
