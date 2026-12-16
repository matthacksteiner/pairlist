package app.pairlist

import app.pairlist.shared.*
import app.pairlist.ui.previewTitle
import app.pairlist.ui.replaceChoice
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

	@Test fun newChoiceReplacesTheOldOne() {
		val title = "Tea #Home /Kitchen p1 #Wo"
		assertEquals("Tea p1 #Work " to 13, replaceChoice(title, parse(title).marks, 22, 25, listOf("#", "/"), "#Work "))
		// Also when the old one stands behind the cursor.
		val behind = "Tea #Wo milk #Home"
		assertEquals("Tea #Work milk " to 10, replaceChoice(behind, parse(behind).marks, 4, 7, listOf("#", "/"), "#Work "))
	}
}
