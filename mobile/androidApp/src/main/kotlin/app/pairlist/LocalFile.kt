package app.pairlist

import app.pairlist.shared.ApiError
import app.pairlist.shared.local.Db
import app.pairlist.shared.local.localDatabase
import app.pairlist.shared.local.migrateLocal
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import kotlinx.coroutines.CancellationException

internal const val backupLimit = 25L * 1024 * 1024

internal fun needsExportHint(db: File) = db.length() > backupLimit

// A busy checkpoint can leave committed pages in the WAL.
internal fun checkpointLocal(db: Db) {
	if (db.one("PRAGMA wal_checkpoint(TRUNCATE)")?.get("busy") != 0L) {
		throw IOException("File unavailable")
	}
}

internal fun exportLocal(db: Db, file: File, out: OutputStream) {
	checkpointLocal(db)
	file.inputStream().use { it.copyTo(out) }
}

internal fun stageLocalImport(dir: File, input: () -> InputStream): File {
	Files.createDirectories(dir.toPath())
	// Repo serializes imports. Any staging directory already here is from an interrupted import.
	for (leftover in dir.listFiles().orEmpty()) {
		if (leftover.isDirectory && leftover.name.startsWith(".import-")) leftover.deleteRecursively()
	}
	val staging = Files.createTempDirectory(dir.toPath(), ".import-").toFile()
	try {
		input().use { stream ->
			File(staging, localDatabase).outputStream().use { stream.copyTo(it) }
		}
		return staging
	} catch (e: Throwable) {
		staging.deleteRecursively()
		throw e
	}
}

internal suspend fun <T> replaceLocal(staging: File, dir: File, open: (File) -> T, beforeReplace: suspend () -> Unit = {})
	where T : Db, T : AutoCloseable {
	val copy = File(staging, localDatabase)
	try {
		open(copy).use { db ->
			check(db.one("SELECT name FROM sqlite_master WHERE type='table' AND name='tasks'") != null)
			check(db.one("PRAGMA quick_check")?.get("quick_check") == "ok")
			migrateLocal(db)
			// A server snapshot uses the same task schema but can hold accounts and service keys.
			check(db.one("SELECT name FROM sqlite_master WHERE name IN ('sessions','keys')") == null)
			check(db.one("SELECT id FROM users WHERE id <> 1 OR name <> '' OR salt IS NOT NULL OR pw IS NOT NULL") == null)
			check(db.one("SELECT 1 FROM settings WHERE key='voiceKey'") == null)
			db.one("SELECT id,title,notes,p,u,due,done,assigned,parent FROM tasks LIMIT 0")
			checkpointLocal(db)
		}
	} catch (e: CancellationException) {
		throw e
	} catch (e: Exception) {
		if (e is ApiError && e.status == 409) throw e
		throw ApiError(400, "This is not a Pairlist export").also { it.initCause(e) }
	}
	RandomAccessFile(copy, "rw").use { it.fd.sync() }
	beforeReplace()
	Files.move(copy.toPath(), File(dir, localDatabase).toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
}
