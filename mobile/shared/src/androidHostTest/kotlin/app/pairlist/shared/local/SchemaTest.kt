package app.pairlist.shared.local

import app.pairlist.shared.ApiError
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class SchemaTest {
	@Test fun `local cleanup keeps entries at each retention cutoff`() {
		val db = jdbcDb()
		val day = 86400000L
		val now = 200 * day
		for (age in listOf(180 * day + 1, 180 * day)) {
			db.run("INSERT INTO history(created) VALUES(?)", now - age)
		}
		for (age in listOf(90 * day + 1, 90 * day)) {
			db.run("INSERT INTO operations VALUES(?,?,?,?)", localUser, "op-$age", "{}", now - age)
		}

		pruneLocal(db, now)

		assertEquals(listOf(mapOf("created" to now - 180 * day)), db.all("SELECT created FROM history"))
		assertEquals(listOf(mapOf("created" to now - 90 * day)), db.all("SELECT created FROM operations"))
	}

	@Test fun `migration creates the server tables`() {
		val db = jdbcDb()
		val tables = db.all("SELECT name FROM sqlite_master WHERE type='table'").map { it["name"] }
		assertEquals(setOf(
			"tasks", "projects", "sections", "positions", "projectPositions", "projectParents",
			"projectFavorites", "comments", "attachments", "history", "operations", "notices",
			"todoistUndo", "members", "settings", "users", "sqlite_sequence",
		), tables.toSet())
		val columns = db.all("PRAGMA table_info(tasks)").map { it["name"] }
		assertTrue(columns.containsAll(listOf(
			"repeat", "zone", "anchor", "interval", "fromDone", "until", "parent", "section",
			"labels", "place", "card", "doneAt", "past",
		)))
		val namedObjects = db.all("SELECT name FROM sqlite_master WHERE type IN ('index','trigger') AND sql IS NOT NULL")
		assertEquals(setOf(
			"member_projects", "history_project", "task_comments", "task_files", "project_children",
			"remove_notice", "project_children_up", "member_removed", "project_cleanup",
		), namedObjects.map { it["name"] }.toSet())
	}

	@Test fun `migration runs twice`() {
		val db = jdbcDb()
		db.run("UPDATE users SET theme=? WHERE id=1", "lemon")
		db.run("INSERT INTO tasks(title) VALUES(?)", "Milk")
		val schema = db.all("SELECT * FROM sqlite_master ORDER BY name")
		val sequence = db.all("SELECT * FROM sqlite_sequence ORDER BY name")

		migrateLocal(db)

		assertEquals(schema, db.all("SELECT * FROM sqlite_master ORDER BY name"))
		assertEquals(sequence, db.all("SELECT * FROM sqlite_sequence ORDER BY name"))
		assertEquals(listOf(mapOf("theme" to "lemon")), db.all("SELECT theme FROM users"))
		assertEquals(listOf(mapOf("title" to "Milk")), db.all("SELECT title FROM tasks"))
		assertEquals(mapOf("user_version" to localSchema.toLong()), db.one("PRAGMA user_version"))
	}

	@Test fun `a database from before cards gets the column`() {
		val db = jdbcDb()
		db.run("INSERT INTO tasks(title) VALUES(?)", "Milk")
		db.exec("ALTER TABLE tasks DROP COLUMN card")
		db.exec("PRAGMA user_version=1")

		migrateLocal(db)

		assertEquals(mapOf("title" to "Milk", "card" to ""), db.one("SELECT title,card FROM tasks"))
	}

	@Test fun `the local user exists`() {
		val db = jdbcDb()
		assertEquals(mapOf("id" to 1L, "name" to ""), db.one("SELECT id,name FROM users"))
	}

	@Test fun `transaction rolls back`() {
		val db = jdbcDb()
		val failure = IllegalStateException("stop")
		assertSame(failure, assertFailsWith<IllegalStateException> {
			db.transaction {
				db.run("INSERT INTO tasks(title) VALUES(?)", "Milk")
				throw failure
			}
		})
		assertEquals(mapOf("count" to 0L), db.one("SELECT count(*) AS count FROM tasks"))
	}

	@Test fun `nested transaction joins the outer one`() {
		val db = jdbcDb()
		assertFailsWith<IllegalStateException> {
			db.transaction {
				db.transaction { db.run("INSERT INTO tasks(title) VALUES(?)", "Milk") }
				assertEquals(mapOf("title" to "Milk"), db.one("SELECT title FROM tasks"))
				error("stop the outer transaction")
			}
		}
		assertNull(db.one("SELECT title FROM tasks"))
	}

	@Test fun `blob comes back as bytes`() {
		val db = jdbcDb()
		val task = db.run("INSERT INTO tasks(title) VALUES(?)", "Milk").lastInsertRowid
		val blob = byteArrayOf(0, -1, 42)
		db.run("INSERT INTO attachments(task,data) VALUES(?,?)", task, blob)
		assertContentEquals(blob, db.one("SELECT data FROM attachments WHERE task=?", task)?.get("data") as ByteArray)
		assertEquals(mapOf("matches" to 1L), db.one("SELECT count(*) AS matches FROM attachments WHERE data=?", blob))
	}

	@Test fun `a newer database is refused`() {
		val db = jdbcDb()
		db.exec("PRAGMA user_version=99")
		val failure = assertFailsWith<ApiError> { migrateLocal(db) }
		assertEquals(409, failure.status)
		assertEquals("This data comes from a newer version of Pairlist", failure.message)
		assertEquals(mapOf("user_version" to 99L), db.one("PRAGMA user_version"))
	}

	@Test fun `query bindings keep SQLite types`() {
		val db = jdbcDb()
		val row = db.one(
			"SELECT ? AS flag, ? AS count, ? AS fraction, ? AS phrase, ? AS missing",
			true, 7, 0.5, "O'Malley", null,
		)
		assertEquals(mapOf("flag" to 1L, "count" to 7L, "fraction" to 0.5, "phrase" to "O'Malley", "missing" to null), row)
	}

	@Test fun `write results exclude trigger and cascade changes`() {
		val db = jdbcDb()
		val first = db.run("INSERT INTO tasks(title) VALUES(?)", "Milk")
		assertEquals(1, first.changes)
		db.run("INSERT INTO notices(task) VALUES(?)", first.lastInsertRowid)
		db.run("INSERT INTO comments(task,body) VALUES(?,?)", first.lastInsertRowid, "Ready")
		db.run("INSERT INTO attachments(task,data) VALUES(?,?)", first.lastInsertRowid, byteArrayOf(42))
		val other = db.run("INSERT INTO tasks(title) VALUES(?)", "Bread")
		val position = db.run("INSERT INTO positions(rowid,u,task,pos) VALUES(?,?,?,?)", 99, 1, first.lastInsertRowid, 1)
		assertEquals(99L, position.lastInsertRowid)

		val deleted = db.run("DELETE FROM tasks WHERE id=?", first.lastInsertRowid)

		assertEquals(1, deleted.changes)
		assertEquals(position.lastInsertRowid, deleted.lastInsertRowid)
		assertEquals(mapOf("id" to other.lastInsertRowid), db.one("SELECT id FROM tasks"))
		assertNull(db.one("SELECT * FROM notices"))
		assertNull(db.one("SELECT * FROM positions"))
		assertNull(db.one("SELECT * FROM comments"))
		assertNull(db.one("SELECT * FROM attachments"))
	}
}
