package app.pairlist

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.pm.ShortcutManagerCompat
import app.pairlist.ui.theme
import app.pairlist.ui.themes
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

// The launcher entry of a theme, an activity-alias in the manifest with that theme's icon. Lemon's is enabled there.
internal fun iconAlias(id: String) = "app.pairlist." + if (id == "lemon") "MainActivity" else "Icon" + id.replaceFirstChar { it.uppercase() }

// Whether PairActivity is on screen. The icon only changes while it is not.
@Volatile internal var appVisible = false

// Two switches at once could each disable the entry the other just enabled, leaving the app without one.
private val iconLock = Any()

// Enables the launcher entry of the stored theme and disables the others. Called from a background thread.
// Only while the app is out of sight: some launchers close the app or drop its home screen icon when the entry changes.
// The theme is read under the lock, so a call that started earlier cannot put back an older icon.
internal fun setAppIcon(context: Context): Unit = synchronized(iconLock) {
	if (appVisible) return
	val pm = context.packageManager
	val chosen = iconAlias(theme(runBlocking { context.preferences.data.first().settings().theme }).id)
	fun enabled(name: String) = when (pm.getComponentEnabledSetting(ComponentName(context, name))) {
		PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
		PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> name == iconAlias("lemon")
		else -> false
	}
	fun set(name: String, state: Int) = pm.setComponentEnabledSetting(ComponentName(context, name), state, PackageManager.DONT_KILL_APP)
	val stale = themes.map { iconAlias(it.id) }.filter { it != chosen && enabled(it) }
	if (enabled(chosen) && stale.isEmpty()) return
	// Shortcuts belong to the launcher entry they were made for and go with it, so the voice shortcut moves to the new one.
	val speak = runCatching { ShortcutManagerCompat.getDynamicShortcuts(context).find { it.id == "speak" } }.getOrNull()
	// The new entry first, so the app is never without one.
	set(chosen, PackageManager.COMPONENT_ENABLED_STATE_ENABLED)
	for (name in stale) set(name, PackageManager.COMPONENT_ENABLED_STATE_DISABLED)
	if (speak != null) speakShortcut(context, true, speak.shortLabel.toString())
}
