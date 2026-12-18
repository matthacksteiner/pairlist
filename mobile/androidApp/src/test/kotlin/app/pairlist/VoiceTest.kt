package app.pairlist

import app.pairlist.shared.*
import kotlinx.datetime.LocalDateTime
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class VoiceTest {
	private val state = State(
		me = Me(1, "me"),
		projects = listOf(Project(1, "Home", owner = 1, creator = "me", members = listOf(Member(2, "anna"))), Project(2, "Work")),
		sections = listOf(Section(1, "Kitchen")),
	)
	private val now = LocalDateTime(2026, 12, 16, 12, 0)
	private fun task(line: String, open: Long = 0) = voiceTask(line, state, Task(0, p = open), "Inbox", now)

	@Test fun lineIsParsedLikeATypedOne() {
		val t = task("Buy milk tomorrow p2 #Home /Kitchen @shop")
		fun text(name: String) = t.getValue(name).jsonPrimitive.content
		assertEquals(listOf("Buy milk", "1", "Kitchen", "2026-12-17", "2", "@shop"),
			listOf(text("title"), text("p"), text("section"), text("due"), text("priority"), text("labels")))
	}

	@Test fun theOpenProjectIsTheDefault() {
		assertEquals("2", task("Call back", open = 2).getValue("p").jsonPrimitive.content)
		assertEquals("1", task("Call back #Home", open = 2).getValue("p").jsonPrimitive.content)
	}

	@Test fun aPersonOfASharedProjectIsAssigned() {
		val t = task("Take out the bins +Anna #Home")
		assertEquals(listOf("Take out the bins", "2"), listOf(t.getValue("title").jsonPrimitive.content, t.getValue("assigned").jsonPrimitive.content))
		// Not a member here, so it stays in the title.
		assertEquals("Call +anna", task("Call +anna", open = 2).getValue("title").jsonPrimitive.content)
	}

	@Test fun problemsBlockTheLine() {
		assertEquals("Check date, time or interval", assertThrows(ApiError::class.java) { task("Tea 31.02.2027") }.message)
		assertEquals("Enter a task name", assertThrows(ApiError::class.java) { task("tomorrow") }.message)
	}
}
