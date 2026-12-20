package app.pairlist.shared

import kotlin.test.Test
import kotlin.test.assertEquals

class ProjectsTest {
	private fun project(id: Long, parent: Long = 0) = Project(id, "P$id", owner = 1, parent = parent)

	// 1 > 2 > 3, 4, 5
	private val projects = listOf(project(1), project(2, 1), project(3, 2), project(4, 1), project(5))
	private fun List<Project>.places() = map { it.id to it.parent }

	@Test fun foldedProjectsHideEverythingBelow() {
		assertEquals(listOf(0, 1, 2, 1, 0), projectTree(projects).map { it.depth })
		assertEquals(listOf(1L, 5L), projectTree(projects, setOf(1)).filter { !it.hidden }.map { it.project.id })
		assertEquals(listOf(1L, 2L, 4L, 5L), projectTree(projects, setOf(2)).filter { !it.hidden }.map { it.project.id })
	}

	@Test fun noProjectGoesBelowItselfOrPastTheFourthLevel() {
		assertEquals(listOf(5L), parentChoices(projects, 1).map { it.project.id })
		assertEquals(listOf(1L, 4L, 5L), parentChoices(projects, 2).map { it.project.id })
		val deep = projects + project(6, 3)
		assertEquals(listOf(1L, 2L, 3L, 4L, 5L), parentChoices(deep, 0).map { it.project.id })
		assertEquals(emptyList(), parentChoices(deep, 1))
		assertEquals(1, deepest(deep, 2))
	}

	@Test fun aProjectMovesWithThoseBelowIt() {
		assertEquals(listOf(1L to 0L, 4L to 1L, 5L to 0L, 2L to 5L, 3L to 2L), moveProject(projects, 2, 5, null).places())
		assertEquals(listOf(5L to 0L, 1L to 0L, 2L to 1L, 3L to 2L, 4L to 1L), moveProject(projects, 5, 0, 1).places())
		assertEquals(listOf(1L to 0L, 2L to 1L, 3L to 2L, 5L to 1L, 4L to 1L), moveProject(projects, 5, 1, 4).places())
	}

	@Test fun theShareFieldOffersPeopleFromTheOtherProjects() {
		val known = listOf(
			Project(1, "A", owner = 1, creator = "me", members = listOf(Member(2, "Karin"), Member(3, "anna"))),
			Project(2, "B", owner = 4, creator = "Markus", members = listOf(Member(1, "me"))),
			// Saved before projects had members.
			Project(3, "C", owner = 1, creator = "me", partner = 5, guest = "Arin"),
		)
		fun offer(typed: String) = memberSuggestions(known, 1, typed)
		assertEquals(listOf("anna", "Arin", "Karin", "Markus"), offer(""))
		assertEquals(listOf("Arin", "Karin", "Markus"), offer("ar"))
		assertEquals(listOf("Karin"), offer("KAR"))
		assertEquals(emptyList(), offer("karin"))
		assertEquals(listOf("anna"), offer("Karin, an"))
		assertEquals(emptyList(), offer("me"))
		assertEquals("Karin, anna", pickMember("Karin, an", "anna"))
		assertEquals("Karin", pickMember(" ,kar", "Karin"))
	}
}
