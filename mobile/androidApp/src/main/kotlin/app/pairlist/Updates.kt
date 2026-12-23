package app.pairlist

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.content.IntentCompat
import app.pairlist.shared.*
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpStatusCode
import io.ktor.utils.io.readAvailable
import io.ktor.utils.io.readRemaining
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.io.readByteArray
import java.io.IOException
import java.io.OutputStream
import java.security.MessageDigest

// Apart from the client in Repo, which refuses redirects and belongs to the server of the account: GitHub always redirects,
// and no cookie goes there. A download may take long, so only silence ends it.
private val client by lazy {
	HttpClient(OkHttp) {
		expectSuccess = false
		install(HttpTimeout) {
			connectTimeoutMillis = 12_000
			socketTimeoutMillis = 30_000
		}
	}
}

private const val maxFile = 256L * 1024

private fun MessageDigest.hex() = digest().joinToString("") { "%02x".format(it) }

// Only the published app can install a published release: dev and debug builds have another package, a release that
// someone signed on their own has another certificate.
internal fun looksForUpdates(context: Context) = context.packageName == "app.pairlist.release" &&
	signedFor(context.getString(R.string.update_certificate), installed(context))

internal fun signedFor(certificate: String, installed: Installed) =
	certificate.isEmpty() || certificate.equals(installed.certificate, ignoreCase = true)

@Volatile private var own: Installed? = null

internal fun installed(context: Context): Installed = own ?: run {
	val manager = context.packageManager
	@Suppress("DEPRECATION")
	val info = manager.getPackageInfo(context.packageName,
		if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES)
	@Suppress("DEPRECATION")
	val signature = (if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners else info.signatures)?.firstOrNull()
	val certificate = signature?.let { MessageDigest.getInstance("SHA-256").apply { update(it.toByteArray()) }.hex() }.orEmpty()
	@Suppress("DEPRECATION")
	val build = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
	val notes = context.assets.open("release-notes.json").use { parseNotes(it.readBytes().decodeToString()) }
	Installed(build, certificate, Build.VERSION.SDK_INT, notes).also { own = it }
}

// The file as it was read. Empty when nothing is published, null when that is not known: offline, or something else in its place.
internal suspend fun fetchUpdate(client: HttpClient, url: String): String? = try {
	withTimeoutOrNull(20_000) {
		client.prepareGet(url).execute { response ->
			if (response.status == HttpStatusCode.NotFound) return@execute ""
			if (response.status != HttpStatusCode.OK) return@execute null
			val bytes = response.bodyAsChannel().readRemaining(maxFile + 1).readByteArray()
			if (bytes.size > maxFile) null else bytes.decodeToString().takeIf { parseUpdate(it) != null }
		}
	}
} catch (e: CancellationException) {
	throw e
} catch (_: Exception) {
	null
}

// What to say after the user asked for a check, or null when [found] can be installed.
internal fun withoutUpdate(found: String?, installed: Installed): Int? = when {
	found == null -> R.string.ui_update_no_check
	parseUpdate(found)?.fits(installed) == true -> null
	else -> R.string.ui_update_none
}

internal class BadFile : Exception()

internal suspend fun download(client: HttpClient, update: Update, out: OutputStream, progress: (Float) -> Unit) {
	val digest = MessageDigest.getInstance("SHA-256")
	var got = 0L
	client.prepareGet(update.apk).execute { response ->
		if (response.status != HttpStatusCode.OK) throw IOException("HTTP " + response.status.value)
		val body = response.bodyAsChannel()
		val buffer = ByteArray(64 * 1024)
		while (true) {
			val n = body.readAvailable(buffer)
			if (n < 0) break
			got += n
			if (got > update.size) throw BadFile()
			out.write(buffer, 0, n)
			digest.update(buffer, 0, n)
			progress(got.toFloat() / update.size)
		}
	}
	if (got != update.size || !digest.hex().equals(update.sha256, ignoreCase = true)) throw BadFile()
}

internal sealed interface UpdateStep {
	data object Idle : UpdateStep
	data class Loading(val part: Float) : UpdateStep
	// Android wants to ask. The open sheet starts [intent], because only an app in front may.
	data class Confirm(val intent: Intent) : UpdateStep
	data object Installing : UpdateStep
	data class Failed(val text: Int) : UpdateStep
}

// Declining in Android's dialog is an answer, not an error.
internal fun afterStatus(status: Int, asked: Boolean): UpdateStep = when {
	status == PackageInstaller.STATUS_SUCCESS -> UpdateStep.Idle
	status == PackageInstaller.STATUS_FAILURE_ABORTED && asked -> UpdateStep.Idle
	status == PackageInstaller.STATUS_FAILURE_STORAGE -> UpdateStep.Failed(R.string.ui_update_no_space)
	else -> UpdateStep.Failed(R.string.ui_update_failed)
}

internal object Updates {
	private val current = MutableStateFlow<UpdateStep>(UpdateStep.Idle)
	val step = current.asStateFlow()
	private var job: Job? = null
	// Counts the attempts, so nothing that a cancelled one still reports shows.
	private var attempt = 0
	// The session handed to Android, whose result counts. 0 without one.
	@Volatile internal var session = 0
	private var asked = false

	@Synchronized internal fun begin(): Int {
		stop()
		current.value = UpdateStep.Loading(0f)
		return attempt
	}

	@Synchronized internal fun report(from: Int, step: UpdateStep) { if (from == attempt) current.value = step }

	// False once the attempt was cancelled: then nothing may be installed any more.
	@Synchronized private fun handOver(from: Int, id: Int): Boolean {
		if (from != attempt) return false
		session = id
		asked = false
		current.value = UpdateStep.Installing
		return true
	}

	// Returns the session that Android still has, or 0.
	@Synchronized internal fun stop(): Int {
		attempt++
		current.value = UpdateStep.Idle
		return session.also { session = 0 }
	}

	suspend fun check(context: Context) {
		val settings = Repo.settings.value
		val now = System.currentTimeMillis()
		if (!looksForUpdates(context) || !settings.updates || !checkDue(now, settings.nextCheck)) return
		look(context)
	}

	// Asks at once, also when the daily check is off or not due. Returns what [fetchUpdate] read.
	suspend fun look(context: Context): String? {
		val found = fetchUpdate(client, context.getString(R.string.update_url))
		Repo.setPublished(found, System.currentTimeMillis() + if (found.isNullOrEmpty()) checkRetry else checkAgain)
		return found
	}

	fun install(context: Context, update: Update) {
		if (current.value is UpdateStep.Loading || current.value is UpdateStep.Installing) return
		val app = context.applicationContext
		val before = job
		val mine = begin()
		job = background.launch {
			before?.cancelAndJoin()
			val installer = app.packageManager.packageInstaller
			var id = 0
			var committed = false
			try {
				for (old in installer.mySessions) runCatching { installer.abandonSession(old.sessionId) }
				id = try {
					installer.createSession(params(app, update))
				} catch (_: IOException) {
					// Android sets the size aside here.
					report(mine, UpdateStep.Failed(R.string.ui_update_no_space))
					return@launch
				}
				installer.openSession(id).use { open ->
					open.openWrite("pairlist.apk", 0, update.size).use { out ->
						download(client, update, out) { report(mine, UpdateStep.Loading(it)) }
						open.fsync(out)
					}
					if (!handOver(mine, id)) return@launch
					open.commit(result(app, id))
					committed = true
				}
			} catch (e: CancellationException) {
				throw e
			} catch (e: Exception) {
				Log.w("Pairlist", "Update failed: " + e.javaClass.simpleName)
				report(mine, UpdateStep.Failed(when (e) {
					is BadFile -> R.string.ui_update_bad_file
					is IOException -> R.string.ui_update_no_download
					else -> R.string.ui_update_failed
				}))
			} finally {
				if (id != 0 && !committed) runCatching { installer.abandonSession(id) }
			}
		}
	}

	private fun params(context: Context, update: Update) = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
		// Ties the session to this app: Android then refuses an APK with another package or certificate.
		setAppPackageName(context.packageName)
		setSize(update.size)
		// The user has just asked for it, so Android need not ask again where it allows that.
		if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
	}

	// Android adds the outcome to the intent, so it has to be mutable. It names the receiver, so nobody else gets it.
	private fun result(context: Context, id: Int) = PendingIntent.getBroadcast(context, id, Intent(context, UpdateResult::class.java),
		PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0).intentSender

	@Synchronized internal fun result(id: Int, status: Int, ask: Intent?) {
		if (id == 0 || id != session) return
		if (status == PackageInstaller.STATUS_PENDING_USER_ACTION && ask != null) {
			asked = true
			current.value = UpdateStep.Confirm(ask)
		} else {
			session = 0
			current.value = afterStatus(status, asked)
		}
	}

	// The sheet has opened Android's question.
	@Synchronized fun confirmed() { if (current.value is UpdateStep.Confirm) current.value = UpdateStep.Installing }

	fun cancel(context: Context) {
		job?.cancel()
		val id = stop()
		if (id != 0) runCatching { context.packageManager.packageInstaller.abandonSession(id) }
	}
}

class UpdateResult : BroadcastReceiver() {
	override fun onReceive(context: Context, intent: Intent) = Updates.result(
		intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, 0),
		intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE),
		IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java),
	)
}
