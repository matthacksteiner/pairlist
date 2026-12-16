package app.pairlist.ui

import androidx.compose.ui.platform.LocalConfiguration
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import android.net.Uri
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.content.MediaType
import androidx.compose.foundation.content.ReceiveContentListener
import androidx.compose.foundation.content.consume
import androidx.compose.foundation.content.contentReceiver
import androidx.compose.foundation.content.hasMediaType
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import app.pairlist.R
import app.pairlist.Repo
import app.pairlist.readDocument
import app.pairlist.readImage
import app.pairlist.safeDocumentName
import app.pairlist.saveDocument
import app.pairlist.shared.Details
import app.pairlist.shared.Task
import app.pairlist.shared.json
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*

// Takes the images the keyboard or the paste menu hands over. Text goes into the field as usual.
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun Modifier.pastesImages(paste: (Uri) -> Unit): Modifier {
	val current by rememberUpdatedState(paste)
	return contentReceiver(remember {
		ReceiveContentListener { content ->
			if (!content.hasMediaType(MediaType.Image)) content
			else content.consume { item -> item.uri?.let(current) != null }
		}
	})
}

// Comments and files below [above], with the field for a new comment fixed at the bottom like Todoist's.
@Composable
internal fun Discussion(modifier: Modifier, task: Task, user: Long, message: (String) -> Unit, above: @Composable () -> Unit) {
	val id = task.id
	val context = LocalContext.current
	val scope = rememberCoroutineScope()
	var details by remember { mutableStateOf<Details?>(null) }
	var offline by remember { mutableStateOf(false) }
	var busy by remember { mutableStateOf(false) }
	val draft = rememberTextFieldState()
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
	fun paste(image: Uri) = runAction {
		val file = unavailableIfInvalid { readImage(context, image) }
		request("upload") { put("data", file.data); put("name", file.name) }
		reload()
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
	val entries = details
	val remove = tr("Entfernen", "Remove")
	Column(modifier, Arrangement.SpaceBetween) {
		Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState())) {
			above()
			Column(Modifier.padding(horizontal = Tokens.s20)) {
				if (entries == null) {
					if (offline) Text(tr("Kommentare und Dateien benötigen eine Verbindung.", "Connect to view comments and attachments."),
						color = Tokens.muted, style = MaterialTheme.typography.bodySmall)
					else if (task.commentCount + task.fileCount > 0) LinearProgressIndicator()
				} else {
					if (entries.comments.isNotEmpty() || entries.files.isNotEmpty())
						Text(tr("Kommentare und Dateien", "Comments and files"), Modifier.padding(vertical = Tokens.s8), style = MaterialTheme.typography.titleMedium)
					for (comment in entries.comments) {
						Row {
							Column(Modifier.weight(1f)) {
								Text(comment.author + " · " + DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, LocalConfiguration.current.locales[0])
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
				}
				if (busy) LinearProgressIndicator()
			}
		}
		if (entries != null) Row(Modifier.padding(Tokens.s8).fillMaxWidth().clip(RoundedCornerShape(Tokens.s28))
			.background(Tokens.ink.copy(alpha = .1f)).heightIn(min = Tokens.s56).padding(start = Tokens.s20, end = Tokens.s4),
			verticalAlignment = Alignment.CenterVertically) {
			BasicTextField(draft, Modifier.weight(1f).pastesImages(::paste).padding(vertical = Tokens.s12), inputTransformation = InputTransformation.maxLength(4000),
				lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 5),
				textStyle = MaterialTheme.typography.bodyLarge.copy(color = Tokens.ink), cursorBrush = SolidColor(Tokens.ink), decorator = { field ->
					Box {
						if (draft.text.isEmpty()) Text(tr("Kommentar schreiben", "Write a comment"), color = Tokens.muted)
						field()
					}
				})
			IconButton({ runAction { open.launch(arrayOf("*/*")) } }, enabled = !busy) {
				Icon(painterResource(R.drawable.ic_paperclip), tr("Datei anhängen", "Attach file") + " · 5 MiB", Modifier.size(Tokens.s22))
			}
			if (draft.text.isNotBlank()) IconButton({
				val body = draft.text.toString()
				runAction {
					request("comment") { put("body", body.trim()) }
					if (draft.text.contentEquals(body)) draft.clearText()
					reload()
				}
			}, enabled = !busy) {
				Icon(painterResource(R.drawable.ic_arrow_up), tr("Kommentieren", "Comment"), Modifier.size(Tokens.s22))
			}
		}
	}
	removal?.let { (action, item) ->
		ConfirmEdit(tr("Wirklich entfernen?", "Remove this item?"), remove, { removal = null }) {
			removal = null
			runAction { request(action) { put("item", item) }; reload() }
		}
	}
}
