package app.pairlist.shared.local

// A row contains SQLite integers (Long), reals (Double), strings, byte arrays or null.
typealias Row = Map<String, Any?>

data class Changes(val changes: Int, val lastInsertRowid: Long)

interface Db {
	fun exec(sql: String)
	fun run(sql: String, vararg args: Any?): Changes
	fun one(sql: String, vararg args: Any?): Row?
	fun all(sql: String, vararg args: Any?): List<Row>

	// A nested call joins the outer transaction, which rolls back if an exception leaves its block.
	fun <T> transaction(block: () -> T): T
}
