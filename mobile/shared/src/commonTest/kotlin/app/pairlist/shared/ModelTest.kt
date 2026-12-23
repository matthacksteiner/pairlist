package app.pairlist.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ModelTest {
	private val state = json.decodeFromString<State>(readResource("state.json"))

	@Test
	fun aServerWithoutAProtocolCountsAsTheFirst() {
		assertEquals(1, state.protocol)
		assertEquals(2, json.decodeFromString<State>("""{"me":{"id":1,"name":"a"},"protocol":2}""").protocol)
	}

	@Test
	fun decodesRealState() {
		assertEquals("bob", state.me.name)
		assertEquals(3, state.tasks.size)
		assertEquals(1, state.notices.size)
		assertEquals("alice", state.notices[0].actor)
		assertEquals(listOf("Kitchen"), state.sections.map { it.name })
		assertEquals(5, state.history.size)

		val project = state.projects.single()
		assertEquals("bob", project.guest)
		assertEquals(state.me.id, project.partner)
		assertNull(project.todoistKey)
		assertEquals(1, project.favorite)

		val weekly = state.tasks.single { it.title == "Water plants" }
		assertEquals("weekly", weekly.repeat)
		assertEquals("Europe/Vienna", weekly.zone)
		assertTrue(weekly.alarm > 0)
		assertEquals(state.me.id, weekly.assigned)
		assertNull(weekly.pos)

		val milk = state.tasks.single { it.title == "Buy milk" }
		assertEquals(1, milk.commentCount)
		assertEquals(1, milk.fileCount)
		assertEquals("Kitchen", milk.section)
		assertEquals(milk.id, state.tasks.single { it.title == "Oat milk" }.parent)
	}

	@Test
	fun peopleOfAProject() {
		// A snapshot from before projects had members names the one partner only.
		val old = state.projects.single()
		assertEquals(listOf(old.owner, state.me.id), old.people().map { it.id })
		assertTrue(old.shared)
		val trip = Project(10, "Trip", owner = 1, creator = "me", partner = 2, guest = "anna",
			members = listOf(Member(2, "anna"), Member(3, "ben")))
		assertEquals(listOf("me", "anna", "ben"), trip.people().map { it.name })
		assertFalse(Project(11, "Own", owner = 1).shared)
	}

	@Test
	fun roundTripTask() {
		for (task in state.tasks) assertEquals(task, task.toJson().toTask())
		val withPos = state.tasks[0].copy(pos = 3)
		assertEquals(withPos, withPos.toJson().toTask())
	}

	@Test
	fun newTaskDefaults() {
		val task = json.decodeFromString<Task>("""{"id":7}""")
		assertEquals(4, task.priority)
		assertEquals("UTC", task.zone)
		assertEquals(1, task.interval)
		assertEquals(1, task.anchor)
		assertEquals("", task.repeat)
	}

	@Test
	fun decodesDetails() {
		val details = json.decodeFromString<Details>(
			"""{"comments":[{"id":1,"task":1,"u":1,"body":"hi","created":5,"author":"alice"}],
			"files":[{"id":1,"u":1,"name":"a.txt","created":6,"size":5,"author":"alice"}]}""",
		)
		assertEquals("hi", details.comments.single().body)
		assertEquals(5L, details.files.single().size)
	}
}

class VoiceStateTest {
	@Test
	fun voiceDefaultsToOffForOldServers() {
		assertFalse(json.decodeFromString<State>("""{"me":{"id":1,"name":"a"}}""").voice)
		assertTrue(json.decodeFromString<State>("""{"me":{"id":1,"name":"a"},"voice":true}""").voice)
	}
}
