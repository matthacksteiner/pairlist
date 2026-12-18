package app.pairlist

import android.app.*
import android.content.*
import android.os.SystemClock
import kotlinx.coroutines.*

fun setLiveService(context: Context, enabled: Boolean) {
	val service = Intent(context, Live::class.java)
	if (enabled && !Repo.settings.value.local) context.startForegroundService(service) else context.stopService(service)
}

class Live : Service() {
	private var listener: Job? = null
	override fun onBind(intent: Intent?) = null

	override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
		if (Repo.settings.value.local) {
			stopSelf()
			return START_NOT_STICKY
		}
		val title = "Pairlist " + getString(R.string.live)
		getSystemService(NotificationManager::class.java).createNotificationChannel(
			NotificationChannel("live", title, NotificationManager.IMPORTANCE_LOW),
		)
		val stop = PendingIntent.getBroadcast(this, 0, Intent(this, Stop::class.java), PendingIntent.FLAG_IMMUTABLE)
		val notification = Notification.Builder(this, "live")
			.setSmallIcon(R.drawable.ic_notification)
			.setContentTitle(title)
			.setContentText(getString(R.string.live_background_notifications))
			.setContentIntent(openApp(this))
			.setOngoing(true)
			.addAction(Notification.Action.Builder(null, getString(R.string.stop), stop).build())
			.build()
		try {
			startForeground(1, notification)
		} catch (_: IllegalStateException) {
			stopSelf()
			return START_NOT_STICKY
		} catch (_: SecurityException) {
			stopSelf()
			return START_NOT_STICKY
		}
		if (listener?.isActive != true) listener = background.launch {
			try {
				Repo.init(applicationContext)
				var cursor = ""
				var backoff = 1000L
				while (isActive && !Repo.settings.value.local && Repo.settings.value.live && Repo.status.value.signedIn) {
					try {
						val start = SystemClock.elapsedRealtime()
						val next = Repo.waitForChange(cursor)
						// Also retry a queue left from an offline phase, like PairModel.watch.
						if (next != cursor || Repo.status.value.pending > 0) {
							Repo.refresh()
							if (Repo.status.value.offline) error("Server unreachable")
						}
						cursor = next
						backoff = 1000L
						delay((start + 1000 - SystemClock.elapsedRealtime()).coerceAtLeast(0))
					} catch (e: CancellationException) {
						throw e
					} catch (_: Exception) {
						if (Repo.settings.value.local || !Repo.status.value.signedIn) break
						delay(backoff)
						backoff = (backoff * 2).coerceAtMost(60_000L)
					}
				}
			} finally {
				if (isActive) stopSelf()
			}
		}
		return START_STICKY
	}

	override fun onDestroy() {
		listener?.cancel()
		super.onDestroy()
	}

	class Stop : BroadcastReceiver() {
		override fun onReceive(context: Context, intent: Intent) {
			val pending = goAsync()
			setLiveService(context, false)
			background.launch {
				try {
					Repo.init(context)
					Repo.setLive(false)
				} finally {
					pending.finish()
				}
			}
		}
	}
}
