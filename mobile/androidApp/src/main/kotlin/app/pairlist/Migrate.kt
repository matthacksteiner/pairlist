package app.pairlist

import android.content.Context
import android.content.SharedPreferences
import android.webkit.CookieManager
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import app.pairlist.shared.normalizeServer
import kotlinx.coroutines.flow.first
import java.io.File
import java.security.MessageDigest
import java.util.Base64

internal fun legacyToken(cookies: String?, revoked: String?): String? {
	val pair = cookies?.split(';')?.map { it.trim() }?.find { it.matches(Regex("pair=[a-f0-9]+")) } ?: return null
	val hash = MessageDigest.getInstance("SHA-256").digest(pair.encodeToByteArray())
	if (Base64.getEncoder().encodeToString(hash) == revoked) return null
	return pair.substringAfter('=')
}

// Everything is in DataStore after the commit. Keep only "tasks": replan reads it once for the old alarm ids.
internal fun legacyKeysToRemove(keys: Set<String>): Set<String> = keys - "tasks"

private val cleanedKey = booleanPreferencesKey("legacyCleaned")

// Idempotent: also runs when the app died between the commit and this cleanup. The flag keeps later
// starts from touching WebView/Chromium again; without legacy data there is nothing to clean at all.
private suspend fun cleanupLegacy(context: Context, old: SharedPreferences) {
	if (context.preferences.data.first()[cleanedKey] == true) return
	val stale = legacyKeysToRemove(old.all.keys)
	if (stale.isNotEmpty() || File(context.applicationInfo.dataDir, "app_webview").exists()) {
		runCatching { CookieManager.getInstance().removeAllCookies(null) }
		if (stale.isNotEmpty()) old.edit().apply { stale.forEach { remove(it) } }.apply()
	}
	context.preferences.edit { it[cleanedKey] = true }
}

suspend fun migrateFromWebView(context: Context) {
	val old = context.getSharedPreferences("pair", Context.MODE_PRIVATE)
	if (context.preferences.data.first()[migratedKey] == true) return cleanupLegacy(context, old)
	val server = normalizeServer(old.getString("server", "").orEmpty()).orEmpty()
	var cookieFailed = false
	val cookie = if (server.isEmpty()) null else legacyToken(
		runCatching { CookieManager.getInstance().getCookie("$server/") }.onFailure { cookieFailed = true }.getOrNull(),
		old.getString("revokedCookie:$server", null),
	)
	// A failed cookie read is not "signed out": leave migratedKey unset so the next start retries.
	context.preferences.edit { prefs ->
		if (prefs[migratedKey] == true) return@edit
		prefs[serverKey] = server
		prefs[languageKey] = old.getString("language", "").orEmpty()
		prefs[liveKey] = cookie != null && old.getBoolean("live", false)
		// Reminder.java honored per-notice booleans while "seenIds" did not exist yet.
		prefs[seenKey] = old.getStringSet("seenIds", null)
			?: old.all.filter { (key, value) -> key.startsWith("notice:") && value == true }.keys
		if (cookie != null) prefs[cookieKey(server)] = cookie
		if (!cookieFailed) prefs[migratedKey] = true
	}
	if (!cookieFailed) cleanupLegacy(context, old)
}
