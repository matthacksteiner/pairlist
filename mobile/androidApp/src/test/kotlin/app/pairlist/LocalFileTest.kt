package app.pairlist

import app.pairlist.shared.ApiError
import app.pairlist.shared.local.localDatabase
import app.pairlist.shared.local.localSchema
import app.pairlist.shared.local.migrateLocal
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LocalFileTest {
	@get:Rule val folder = TemporaryFolder()

	private fun importLocal(input: InputStream, dir: File) = runBlocking {
		val staging = stageLocalImport(dir) { input }
		try {
			replaceLocal(staging, dir, ::jdbcDb)
		} finally {
			staging.deleteRecursively()
		}
	}

	@Test fun `export and import round trip`() {
		val source = folder.newFile()
		val dir = folder.newFolder()
		File(dir, ".import-interrupted").apply { mkdir(); resolve(localDatabase).writeText("Partial copy") }
		val destination = File(dir, localDatabase)
		val bytes = byteArrayOf(0, -1, 42)
		jdbcDb(destination).use { db ->
			migrateLocal(db)
			db.run("INSERT INTO tasks(title) VALUES(?)", "Replace me")
		}
		jdbcDb(source).use { db ->
			db.one("PRAGMA journal_mode=WAL")
			migrateLocal(db)
			val task = db.run("INSERT INTO tasks(title) VALUES(?)", "Pack the camera").lastInsertRowid
			db.run("INSERT INTO attachments(task,name,data) VALUES(?,?,?)", task, "photo.jpg", bytes)
			assertTrue(File(source.path + "-wal").length() > 0)

			val exported = ByteArrayOutputStream().also { exportLocal(db, source, it) }.toByteArray()
			exported.inputStream().use { importLocal(it, dir) }
		}

		jdbcDb(destination).use { db ->
			assertEquals(listOf(mapOf("title" to "Pack the camera")), db.all("SELECT title FROM tasks"))
			val attachment = db.one("SELECT name,data FROM attachments")!!
			assertEquals("photo.jpg", attachment["name"])
			assertContentEquals(bytes, attachment["data"] as ByteArray)
		}
		assertEquals(listOf(localDatabase), dir.list()!!.toList())
	}

	@Test fun `an older export is migrated`() {
		val source = folder.newFile()
		jdbcDb(source).use { db ->
			migrateLocal(db)
			db.run("INSERT INTO tasks(title) VALUES(?)", "Keep me")
			db.exec("PRAGMA user_version=0")
		}
		val dir = folder.newFolder()

		source.inputStream().use { importLocal(it, dir) }

		jdbcDb(File(dir, localDatabase)).use { db ->
			assertEquals(localSchema.toLong(), db.one("PRAGMA user_version")?.get("user_version"))
			assertEquals("Keep me", db.one("SELECT title FROM tasks")?.get("title"))
		}
	}

	@Test fun `a newer export is refused and nothing changes`() {
		val source = folder.newFile()
		jdbcDb(source).use { db ->
			migrateLocal(db)
			db.exec("PRAGMA user_version = ${localSchema + 1}")
		}
		val dir = folder.newFolder()
		val destination = File(dir, localDatabase)
		jdbcDb(destination).use { db ->
			migrateLocal(db)
			db.run("INSERT INTO tasks(title) VALUES(?)", "Keep me")
		}
		val original = destination.readBytes()

		val failure = assertFailsWith<ApiError> { source.inputStream().use { importLocal(it, dir) } }

		assertEquals(409, failure.status)
		assertEquals("This data comes from a newer version of Pairlist", failure.message)
		assertContentEquals(original, destination.readBytes())
		assertEquals(listOf(localDatabase), dir.list()!!.toList())
	}

	@Test fun `a non-Pairlist file is refused`() {
		val dir = folder.newFolder()
		val unrelated = folder.newFile()
		jdbcDb(unrelated).use { it.exec("CREATE TABLE groceries (name TEXT)") }
		val incomplete = folder.newFile()
		jdbcDb(incomplete).use { it.exec("CREATE TABLE tasks (title TEXT)") }

		val server = folder.newFile()
		jdbcDb(server).use {
			migrateLocal(it)
			it.exec("CREATE TABLE sessions (key TEXT PRIMARY KEY, u INTEGER, expires INTEGER)")
		}

		for (bytes in listOf("not SQLite".encodeToByteArray(), unrelated.readBytes(), incomplete.readBytes(), server.readBytes())) {
			val failure = assertFailsWith<ApiError> { bytes.inputStream().use { importLocal(it, dir) } }
			assertEquals(400, failure.status)
			assertEquals("This is not a Pairlist export", failure.message)
		}
		assertTrue(dir.list()!!.isEmpty())
	}

	@Test fun `backup hint above the limit`() {
		val file = folder.newFile()
		RandomAccessFile(file, "rw").use {
			it.setLength(backupLimit)
			assertFalse(needsExportHint(file))
			it.setLength(backupLimit + 1)
			assertTrue(needsExportHint(file))
		}
	}
}
