package app.pairlist.shared

import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable

// Where a task reminds: on arrival, or with [leave] when going away. [radius] is in meters. Stored as JSON in Task.place.
@Serializable
data class Place(val name: String, val lat: Double, val lon: Double, val radius: Int, val leave: Boolean)

fun Place.encoded(): String = json.encodeToString(this)

// Null without a place, also for one this version cannot read.
fun placeOf(task: Task): Place? = if (task.place.isEmpty()) null else try {
	json.decodeFromString<Place>(task.place)
} catch (_: SerializationException) {
	null
}

// Who gets a timed reminder also gets this one. Android watches at most 100 places per app, the newest tasks go first.
fun watched(state: State): Map<Long, Place> = state.tasks
	.filter { it.done == 0 && (it.assigned == 0L || it.assigned == state.me.id) }
	.sortedByDescending { it.id }
	.mapNotNull { task -> placeOf(task)?.let { task.id to it } }
	.take(100).toMap()

// Places used before, once each.
fun knownPlaces(state: State): List<Place> = state.tasks.mapNotNull(::placeOf).map { it.copy(leave = false) }.distinctBy { Triple(it.name, it.lat, it.lon) }
