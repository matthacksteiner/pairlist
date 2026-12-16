package app.pairlist.shared

// Projects nest like in Todoist, over four levels.
private const val DEEPEST = 3

data class Branch(val project: Project, val depth: Int, val hidden: Boolean)

/** The projects in the order of the list, each one right before the projects below it. Those inside a [folded] one are hidden. */
fun projectTree(projects: List<Project>, folded: Set<Long> = emptySet()): List<Branch> {
	fun below(parent: Long, depth: Int, hidden: Boolean): List<Branch> = projects.filter { it.parent == parent }
		.flatMap { listOf(Branch(it, depth, hidden)) + below(it.id, depth + 1, hidden || it.id in folded) }
	return below(0, 0, false)
}

private fun height(projects: List<Project>, id: Long): Int =
	projects.filter { it.parent == id }.maxOfOrNull { 1 + height(projects, it.id) } ?: 0

/** How deep the project can go before the last one below it passes the limit. */
fun deepest(projects: List<Project>, id: Long): Int = DEEPEST - height(projects, id)

/** The projects that can take in [id], 0 for a new one: neither itself nor one below it. */
fun parentChoices(projects: List<Project>, id: Long): List<Branch> {
	val own = mutableSetOf(id)
	while (own.addAll(projects.filter { it.parent in own && it.parent != 0L }.map { it.id })) Unit
	return projectTree(projects).filter { it.project.id !in own && it.depth < deepest(projects, if (id == 0L) -1 else id) }
}

/** What moveProject on the server does: below [parent], before the project [above] or at the end. */
fun moveProject(projects: List<Project>, id: Long, parent: Long, above: Long?): List<Project> {
	val moved = projects.first { it.id == id }.copy(parent = parent)
	val rest = projects.filter { it.id != id }
	val at = rest.indexOfFirst { it.id == above }.takeIf { it >= 0 } ?: rest.size
	return projectTree(rest.take(at) + moved + rest.drop(at)).map { it.project }
}
