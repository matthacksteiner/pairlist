package app.pairlist.shared.local

import app.pairlist.shared.ApiError
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull

// Port of server/index.js. The JS is the source of truth.
const val localUser = 1L

data class LocalEnv(val db: Db, val now: () -> Long)

suspend fun localCall(env: LocalEnv, action: String, body: JsonObject): JsonElement {
	when (action) {
		"state", "save", "delete", "toggle", "section", "project", "moveProject", "favoriteProject", "deleteProject", "order",
		"details", "comment", "upload", "download", "removeFile", "removeComment",
		"activity", "projectActivity", "widget", "alarms", "read", "theme",
		"todoistPreview", "todoistImport", "todoistUndo" -> Unit
		else -> throw ApiError(400, "Request failed")
	}
	if ("accountId" in body) checkRequest(body["accountId"].integer() == localUser, "Sign in again", 409)
	return env.db.transaction {
		when (action) {
			"state" -> state(env.db)
			"save", "delete", "toggle" -> mutateTask(env, action, body)
			"order" -> order(env.db, body)
			"details", "comment", "upload", "download", "removeFile", "removeComment" -> handleDetails(env, action, body)
			"activity" -> report(env.db, body)
			"projectActivity" -> projectActivity(env.db, body)
			"widget" -> widget(env.db)
			"alarms" -> alarms(env)
			"read" -> read(body)
			"theme" -> theme(env.db, body)
			"todoistPreview", "todoistImport", "todoistUndo" -> todoist(env, action, body)
			else -> mutateProject(env.db, action, body)
		}
	}
}

internal fun checkRequest(ok: Boolean, message: String = "Invalid request", status: Int = 400) {
	if (!ok) throw ApiError(status, message)
}

internal fun JsonElement?.string(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.content

internal fun JsonElement?.number(): Double? = (this as? JsonPrimitive)?.takeUnless { it.isString }?.doubleOrNull

internal fun JsonElement?.integer(): Long? = number()?.let { number ->
	number.toLong().takeIf { number == it.toDouble() && it in -9007199254740991L..9007199254740991L }
}

internal fun Row.toJsonObject(): JsonObject = JsonObject(mapValues { (_, value) ->
	when (value) {
		null -> JsonNull
		is Number -> JsonPrimitive(value)
		is String -> JsonPrimitive(value)
		else -> error("A JSON row must contain strings, numbers or null")
	}
})
