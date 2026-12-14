package app.pairlist.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import app.pairlist.Repo
import app.pairlist.readDocument
import app.pairlist.safeDocumentName
import app.pairlist.saveDocument
import app.pairlist.shared.Details
import app.pairlist.shared.json
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*

@Composable
internal fun Discussion(id: Long, user: Long, message: (String) -> Unit) {
	val context = LocalContext.current
	val scope = rememberCoroutineScope()
	var details by remember { mutableStateOf<Details?>(null) }
	var offline by remember { mutableStateOf(false) }
	var busy by remember { mutableStateOf(false) }
	var draft by rememberSaveable { mutableStateOf("") }
	var removal by remember { mutableStateOf<Pair<String, Long>?>(null) }
	var pending by remember { mutableStateOf<String?>(null) }
	val unavailable = tr("Datei nicht verfügbar oder größer als 5 MiB", "File unavailable or over 5 MiB")
	val invalid = tr("Datei leer oder größer als 5 MiB", "Empty file or larger than 5 MiB")

	suspend fun request(action: String, data: JsonObjectBuilder.() -> Unit = {}) =
		Repo.online(action, buildJsonObject { put("id", id); data() })

	// A bad content URI or payload surfaces as IllegalArgumentException; only these two calls map it, not JSON decoding.
	suspend fun <T> unavailableIfInvalid(block: suspend () -> T): T = try {
		block()
	} catch (e: IllegalArgumentException) {
		throw java.io.IOException("File unavailable", e)
	}

	suspend fun reload() {
		details = json.decodeFromJsonElement(request("details"))
		Repo.refresh()
	}

	fun runAction(block: suspend () -> Unit) {
		if (busy) return
		busy = true
		scope.launch {
			try {
				block()
			} catch (e: CancellationException) {
				throw e
			} catch (e: Exception) {
				message(when {
					e.message == "Empty file or larger than 5 MiB" -> invalid
					e is java.io.IOException || e is SecurityException -> unavailable
					else -> errorText(context, e.message ?: unavailable)
				})
			} finally {
				busy = false
			}
		}
	}

	val open = rememberLauncherForActivityResult(OpenDocument()) { uri ->
		if (uri != null) runAction {
			val file = unavailableIfInvalid { readDocument(context, uri) }
			request("upload") { put("data", file.data); put("name", file.name) }
			reload()
		}
	}
	val create = rememberLauncherForActivityResult(CreateDocument("application/octet-stream")) { uri ->
		val encoded = pending
		pending = null
		if (uri != null && encoded != null) runAction { unavailableIfInvalid { saveDocument(context, uri, encoded) } }
	}

	LaunchedEffect(id) {
		try {
			details = json.decodeFromJsonElement<Details>(request("details"))
		} catch (e: CancellationException) {
			throw e
		} catch (_: Exception) {
			offline = true
		}
	}
	HorizontalDivider()
	Text(tr("Kommentare und Dateien", "Comments and files"), style = MaterialTheme.typography.titleMedium)
	val entries = details
	if (entries == null) {
		if (offline) Text(tr("Kommentare und Dateien benötigen eine Verbindung.", "Connect to view comments and attachments."))
		else LinearProgressIndicator()
		return
	}
	val remove = tr("Entfernen", "Remove")
	for (comment in entries.comments) {
		Row {
			Column(Modifier.weight(1f)) {
				Text(comment.author + " · " + DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
					.format(Date(comment.created)), style = MaterialTheme.typography.labelSmall, color = Tokens.muted)
				Text(comment.body)
			}
			if (comment.u == user) TextButton({ removal = "removeComment" to comment.id }, enabled = !busy) {
				Text(remove, color = Tokens.danger)
			}
		}
	}
	for (file in entries.files) {
		Row {
			TextButton({
				runAction {
					val result = request("download") { put("item", file.id) }.jsonObject
					pending = result.getValue("data").jsonPrimitive.content
					try {
						create.launch(safeDocumentName(result["name"]?.jsonPrimitive?.content ?: file.name))
					} catch (e: Exception) {
						pending = null
						throw e
					}
				}
			}, Modifier.weight(1f), enabled = !busy && pending == null) {
				Text("↓ ${file.name} · ${(file.size + 1023) / 1024} KB")
			}
			if (file.u == user) TextButton({ removal = "removeFile" to file.id }, enabled = !busy) {
				Text(remove, color = Tokens.danger)
			}
		}
	}
	OutlinedTextField(draft, { draft = it.take(4000) }, Modifier.fillMaxWidth(),
		label = { Text(tr("Kommentar schreiben", "Write a comment")) })
	FlowRow {
		TextButton({
			val body = draft
			runAction {
				request("comment") { put("body", body.trim()) }
				if (body == draft) draft = ""
				reload()
			}
		}, enabled = !busy && draft.isNotBlank()) { Text(tr("Kommentieren", "Comment")) }
		TextButton({ runAction { open.launch(arrayOf("*/*")) } }, enabled = !busy) {
			Text(tr("Datei anhängen", "Attach file") + " · 5 MiB")
		}
	}
	if (busy) LinearProgressIndicator()
	removal?.let { (action, item) ->
		ConfirmEdit(tr("Wirklich entfernen?", "Remove this item?"), remove, { removal = null }) {
			removal = null
			runAction { request(action) { put("item", item) }; reload() }
		}
	}
}
