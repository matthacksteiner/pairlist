package app.pairlist.shared.local

import android.content.Context
import android.database.Cursor
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteCursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteProgram
import java.io.File

// Let SQLite report corruption while keeping the database and recovery files.
private val preserveCorruptDatabase = DatabaseErrorHandler { }

fun openAndroidDb(context: Context, name: String = localDatabase): AndroidDb {
	val database = context.openOrCreateDatabase(name, Context.MODE_ENABLE_WRITE_AHEAD_LOGGING, null, preserveCorruptDatabase)
	try {
		database.setForeignKeyConstraintsEnabled(true)
		return AndroidDb(database).also { db ->
			migrateLocal(db)
			pruneLocal(db, System.currentTimeMillis())
		}
	} catch (failure: Throwable) {
		runCatching { database.close() }.exceptionOrNull()?.let(failure::addSuppressed)
		throw failure
	}
}

// Imports validate the staged file before running the local migration.
fun openAndroidDb(file: File): AndroidDb = AndroidDb(SQLiteDatabase.openDatabase(
	file.absolutePath, null, SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.NO_LOCALIZED_COLLATORS,
	preserveCorruptDatabase,
))

class AndroidDb internal constructor(private val database: SQLiteDatabase) : Db, AutoCloseable {
	override fun close() = database.close()

	override fun exec(sql: String) = database.execSQL(sql)

	override fun run(sql: String, vararg args: Any?): Changes = transaction {
		// SQLite reports these two values per connection. The transaction pins the connection.
		database.compileStatement(sql).use {
			it.bind(args)
			it.execute()
		}
		val result = checkNotNull(one("SELECT changes() AS changes, last_insert_rowid() AS id"))
		Changes((result.getValue("changes") as Long).toInt(), result.getValue("id") as Long)
	}

	override fun one(sql: String, vararg args: Any?): Row? =
		query(sql, args).use { if (it.moveToFirst()) it.row() else null }

	override fun all(sql: String, vararg args: Any?): List<Row> =
		query(sql, args).use { cursor -> buildList { while (cursor.moveToNext()) add(cursor.row()) } }

	override fun <T> transaction(block: () -> T): T {
		if (database.inTransaction()) return block()
		database.beginTransactionNonExclusive()
		try {
			val result = block()
			database.setTransactionSuccessful()
			return result
		} finally {
			database.endTransaction()
		}
	}

	private fun query(sql: String, args: Array<out Any?>): Cursor =
		database.rawQueryWithFactory({ _, driver, table, query ->
			query.bind(args)
			SQLiteCursor(driver, table, query)
		}, sql, null, "")

	private fun SQLiteProgram.bind(args: Array<out Any?>) {
		args.forEachIndexed { index, value ->
			val parameter = index + 1
			when (value) {
				is Boolean -> bindLong(parameter, if (value) 1L else 0L)
				is Int -> bindLong(parameter, value.toLong())
				is Long -> bindLong(parameter, value)
				is Double -> bindDouble(parameter, value)
				is String -> bindString(parameter, value)
				is ByteArray -> bindBlob(parameter, value)
				null -> bindNull(parameter)
				else -> error("Unsupported SQLite argument: ${value::class}")
			}
		}
	}

	private fun Cursor.row(): Row = buildMap {
		for ((index, name) in columnNames.withIndex()) {
			put(name, when (getType(index)) {
				Cursor.FIELD_TYPE_NULL -> null
				Cursor.FIELD_TYPE_INTEGER -> getLong(index)
				Cursor.FIELD_TYPE_FLOAT -> getDouble(index)
				Cursor.FIELD_TYPE_STRING -> getString(index)
				Cursor.FIELD_TYPE_BLOB -> getBlob(index)
				else -> error("Unknown SQLite type for column $name")
			})
		}
	}
}
