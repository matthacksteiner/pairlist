package app.pairlist

import androidx.core.content.ContextCompat
import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Address
import android.location.Geocoder
import android.location.LocationManager
import android.os.Build
import android.util.Log
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import app.pairlist.shared.*
import app.pairlist.shared.State
import com.google.android.gms.location.*
import com.google.android.gms.tasks.Task as Pending
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first

private suspend fun <T> Pending<T>.await(): T = suspendCancellableCoroutine { next ->
	addOnSuccessListener { next.resume(it) }
	addOnFailureListener { next.resumeWithException(it) }
	addOnCanceledListener { next.cancel() }
}

private fun Context.allowed(permission: String) = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

internal fun canLocate(context: Context) = context.allowed(Manifest.permission.ACCESS_FINE_LOCATION)

// Arriving somewhere is only noticed with precise location that is also allowed in the background.
internal fun canWatchPlaces(context: Context) =
	canLocate(context) && (Build.VERSION.SDK_INT < 29 || context.allowed(Manifest.permission.ACCESS_BACKGROUND_LOCATION))

// Play services refuses places while the location or its accuracy from Wi-Fi and mobile networks is switched off.
internal fun locationReady(context: Context): Boolean {
	val manager = context.getSystemService(LocationManager::class.java)
	return runCatching { manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER) }.getOrDefault(false)
}

// What Google Play services currently watches, as "task id:place".
private val watchedKey = stringSetPreferencesKey("geofences")

internal data class PlacePlan(val remove: List<String>, val add: Map<Long, Place>)

internal fun placeDiff(old: Set<String>, next: Map<Long, Place>): PlacePlan {
	val wanted = next.mapKeys { (id, place) -> "$id:${place.encoded()}" }
	return PlacePlan(
		// A changed place is replaced by adding it again under the same id.
		(old - wanted.keys).map { it.substringBefore(':') }.filter { it.toLong() !in next },
		next.filter { (id, place) -> "$id:${place.encoded()}" !in old },
	)
}

private fun placeIntent(context: Context, flag: Int): PendingIntent? = PendingIntent.getBroadcast(
	context, 0, Intent(context, PlaceReminder::class.java),
	// Play services adds the event to the intent.
	flag or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0,
)

// After a restart, an update or with location switched off the registered places are gone.
internal suspend fun forgetWatched(context: Context) { context.preferences.edit { it.remove(watchedKey) } }

// Part of replan(), so every change of the tasks ends up here. Whatever fails is tried again with the next one.
@SuppressLint("MissingPermission")
internal suspend fun watchPlaces(context: Context, state: State?) {
	// A forced stop drops the intent and with it every registered place.
	val alive = placeIntent(context, PendingIntent.FLAG_NO_CREATE) != null
	val old = if (alive) context.preferences.data.first()[watchedKey].orEmpty() else emptySet()
	val next = if (state == null || !canWatchPlaces(context)) emptyMap() else watched(state)
	val plan = placeDiff(old, next)
	if (plan.remove.isEmpty() && plan.add.isEmpty()) return
	try {
		val client = LocationServices.getGeofencingClient(context)
		if (plan.remove.isNotEmpty()) client.removeGeofences(plan.remove).await()
		if (plan.add.isNotEmpty()) client.addGeofences(GeofencingRequest.Builder()
			// Standing there while adding the task is not an arrival.
			.setInitialTrigger(0)
			.addGeofences(plan.add.map { (id, place) ->
				Geofence.Builder().setRequestId(id.toString()).setCircularRegion(place.lat, place.lon, place.radius.toFloat())
					.setTransitionTypes(if (place.leave) Geofence.GEOFENCE_TRANSITION_EXIT else Geofence.GEOFENCE_TRANSITION_ENTER)
					.setExpirationDuration(Geofence.NEVER_EXPIRE).setNotificationResponsiveness(30_000).build()
			}).build(), requireNotNull(placeIntent(context, PendingIntent.FLAG_UPDATE_CURRENT))).await()
		context.preferences.edit { it[watchedKey] = next.map { (id, place) -> "$id:${place.encoded()}" }.toSet() }
	} catch (e: CancellationException) {
		throw e
	} catch (e: Exception) {
		// No Play services, or location is switched off.
		Log.w("Pairlist", "Places not watched: " + e.message)
		forgetWatched(context)
	}
}

class PlaceReminder : BroadcastReceiver() {
	override fun onReceive(context: Context, intent: Intent) {
		val event = GeofencingEvent.fromIntent(intent) ?: return
		val pending = goAsync()
		background.launch {
			try {
				Repo.init(context)
				if (event.hasError()) {
					if (event.errorCode == GeofenceStatusCodes.GEOFENCE_NOT_AVAILABLE) forgetWatched(context)
					return@launch
				}
				// The task may have changed since the place was registered.
				val state = Repo.state.value ?: return@launch
				val places = watched(state)
				for (id in event.triggeringGeofences.orEmpty().mapNotNull { it.requestId.toLongOrNull() }) {
					val place = places[id] ?: continue
					if (place.leave != (event.geofenceTransition == Geofence.GEOFENCE_TRANSITION_EXIT)) continue
					val task = state.tasks.find { it.id == id } ?: continue
					remind(context, state, task, ContextCompat.getContextForLanguage(context).getString(if (place.leave) R.string.place_leave else R.string.place_arrive, place.name))
				}
			} finally {
				pending.finish()
			}
		}
	}
}

private fun Address.label(): String {
	val line = getAddressLine(0).orEmpty()
	val name = featureName.orEmpty()
	// A bare house number says nothing.
	return (if (name.any(Char::isLetter) && !line.startsWith(name)) "$name, $line" else line.ifEmpty { name }).take(120)
}

// Named spots for what was typed. Empty when nothing fits.
@Suppress("DEPRECATION")
internal suspend fun findPlaces(context: Context, query: String, locale: Locale): List<Place> = withContext(Dispatchers.IO) {
	Geocoder(context, locale).getFromLocationName(query, 5).orEmpty().map { Place(it.label(), it.latitude, it.longitude, 250, false) }
}

@Suppress("DEPRECATION")
@SuppressLint("MissingPermission")
internal suspend fun currentPlace(context: Context, locale: Locale): Place? {
	val spot = LocationServices.getFusedLocationProviderClient(context)
		.getCurrentLocation(CurrentLocationRequest.Builder().setPriority(Priority.PRIORITY_HIGH_ACCURACY).setDurationMillis(15_000).build(), null).await() ?: return null
	val name = withContext(Dispatchers.IO) {
		runCatching { Geocoder(context, locale).getFromLocation(spot.latitude, spot.longitude, 1) }.getOrNull()?.firstOrNull()?.label()
	}
	return Place(name.orEmpty(), spot.latitude, spot.longitude, 250, false)
}
