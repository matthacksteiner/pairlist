package app.pairlist

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.launch

class Boot : BroadcastReceiver() {
	override fun onReceive(context: Context, intent: Intent) {
		if (intent.action !in setOf(
			Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED,
			"android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED",
		)) return
		val pending = goAsync()
		background.launch {
			try {
				Repo.init(context)
				if (intent.action != "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED") forgetWatched(context)
				val restarted = intent.action == Intent.ACTION_BOOT_COMPLETED
				replan(context, restarted)
				if (restarted) restoreSnoozed(context)
				syncSoon(context)
			} finally {
				pending.finish()
			}
		}
	}
}
