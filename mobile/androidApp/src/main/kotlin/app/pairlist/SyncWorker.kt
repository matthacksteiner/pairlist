package app.pairlist

import android.app.Application
import android.content.Context
import android.util.Log
import androidx.work.*
import app.pairlist.shared.ApiError
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import java.util.concurrent.TimeUnit

internal val background = CoroutineScope(SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, error ->
	Log.w("Pairlist", "Background update failed: " + error.javaClass.simpleName)
})

private val connected = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

internal fun syncSoon(context: Context) {
	WorkManager.getInstance(context).enqueueUniqueWork(
		"pairlist-write", ExistingWorkPolicy.KEEP,
		OneTimeWorkRequestBuilder<SyncWorker>().setConstraints(connected).build(),
	)
}

class PairApplication : Application() {
	override fun onCreate() {
		super.onCreate()
		val changes = Channel<Unit>(Channel.CONFLATED)
		Repo.onChanged = {
			if (it == null && !Repo.status.value.signedIn) setLiveService(this, false)
			changes.trySend(Unit)
		}
		Repo.onWrite = { syncSoon(this) }
		background.launch {
			for (change in changes) {
				try {
					replan(this@PairApplication)
					updateWidget(this@PairApplication)
				} catch (e: CancellationException) {
					throw e
				} catch (e: Exception) {
					Log.w("Pairlist", "Refresh failed: " + e.javaClass.simpleName)
				}
			}
		}
		// Picked here or on another device of the account.
		background.launch {
			Repo.settings.map { it.theme }.distinctUntilChanged().drop(1).collect { updateWidgetTheme(this@PairApplication) }
		}
		// A theme that arrives while the app is out of sight, from another device or saved just after leaving.
		background.launch {
			Repo.settings.map { it.theme }.distinctUntilChanged().drop(1).collect { setAppIcon(this@PairApplication) }
		}
		WorkManager.getInstance(this).enqueueUniquePeriodicWork(
			"pairlist-periodic", ExistingPeriodicWorkPolicy.KEEP,
			PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES).setConstraints(connected).build(),
		)
	}
}

class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
	override suspend fun doWork(): Result = try {
		Repo.init(applicationContext)
		Repo.refresh()
		replan(applicationContext)
		// Redraw inside the worker; the app-scope refresh may be frozen once this returns.
		updateWidget(applicationContext)
		if (Repo.status.value.offline) Result.retry() else Result.success()
	} catch (e: CancellationException) {
		throw e
	} catch (e: ApiError) {
		if (e.status == 401) Result.success() else Result.retry()
	} catch (_: Exception) {
		Result.retry()
	}
}
