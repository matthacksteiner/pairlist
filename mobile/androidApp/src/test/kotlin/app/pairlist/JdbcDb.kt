package app.pairlist

import app.pairlist.shared.local.Changes
import app.pairlist.shared.local.Db
import app.pairlist.shared.local.Row

import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.sql.PreparedStatement
import java.sql.ResultSet

internal fun jdbcDb(file: File) = JdbcDb(DriverManager.getConnection("jdbc:sqlite:${file.absolutePath}"))

internal class JdbcDb(private val connection: Connection) : Db, AutoCloseable {
	override fun close() = connection.close()

	@Synchronized
	override fun exec(sql: String) {
		connection.createStatement().use { it.execute(sql) }
	}

	@Synchronized
	override fun run(sql: String, vararg args: Any?): Changes {
		connection.prepareStatement(sql).use {
			it.bind(args)
			it.execute()
		}
		val result = checkNotNull(one("SELECT changes() AS changes, last_insert_rowid() AS id"))
		return Changes((result.getValue("changes") as Long).toInt(), result.getValue("id") as Long)
	}

	@Synchronized
	override fun one(sql: String, vararg args: Any?): Row? =
		query(sql, args) { if (next()) row() else null }

	@Synchronized
	override fun all(sql: String, vararg args: Any?): List<Row> =
		query(sql, args) { buildList { while (next()) add(row()) } }

	@Synchronized
	override fun <T> transaction(block: () -> T): T {
		if (!connection.autoCommit) return block()
		connection.autoCommit = false
		try {
			val result = block()
			connection.commit()
			return result
		} catch (failure: Throwable) {
			runCatching { connection.rollback() }.exceptionOrNull()?.let(failure::addSuppressed)
			throw failure
		} finally {
			connection.autoCommit = true
		}
	}

	private fun <T> query(sql: String, args: Array<out Any?>, read: ResultSet.() -> T): T =
		connection.prepareStatement(sql).use {
			it.bind(args)
			it.executeQuery().use(read)
		}

	private fun PreparedStatement.bind(args: Array<out Any?>) {
		args.forEachIndexed { index, value ->
			val parameter = index + 1
			when (value) {
				is Boolean -> setLong(parameter, if (value) 1L else 0L)
				is Int -> setLong(parameter, value.toLong())
				is Long -> setLong(parameter, value)
				is Double -> setDouble(parameter, value)
				is String -> setString(parameter, value)
				is ByteArray -> setBytes(parameter, value)
				null -> setObject(parameter, null)
				else -> error("Unsupported SQLite argument: ${value::class}")
			}
		}
	}

	private fun ResultSet.row(): Row {
		val columns = metaData
		return buildMap {
			for (index in 1..columns.columnCount) {
				val value = getObject(index)
				put(columns.getColumnLabel(index), if (value is Int) value.toLong() else value)
			}
		}
	}
}
