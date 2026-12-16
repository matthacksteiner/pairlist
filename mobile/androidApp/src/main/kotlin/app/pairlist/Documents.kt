package app.pairlist

import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import android.webkit.MimeTypeMap
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val limitBytes = 5 * 1024 * 1024
data class Document(val name: String, val data: String, val size: Int)

fun safeDocumentName(name: String): String =
	name.replace(Regex("""[/\\\p{C}]"""), "_").trim()
		.takeIf { it.isNotEmpty() && !it.startsWith('.') && it.length <= 160 } ?: "Pairlist.bin"

suspend fun readDocument(context: Context, uri: Uri, limit: Int = limitBytes, allowEmpty: Boolean = false): Document = withContext(Dispatchers.IO) {
	require(uri.scheme == "content")
	val resolver = context.contentResolver
	val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
		if (it.moveToFirst()) it.getString(0) else null
	}
	// A provider may omit the length or report a stale size. Bound the stream itself.
	val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
	val out = ByteArrayOutputStream()
	val maximum = minOf(limit, limitBytes)
	val invalid = "Empty file or larger than 5 MiB"
	resolver.openInputStream(uri)?.use { source ->
		while (true) {
			val count = source.read(buffer)
			if (count < 0) break
			if (out.size() + count > maximum) throw IOException(invalid)
			out.write(buffer, 0, count)
		}
	} ?: throw IOException("File unavailable")
	if (out.size() == 0 && !allowEmpty) throw IOException(invalid)
	Document(safeDocumentName(name.orEmpty()), Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP), out.size())
}

// Looks at the description only. Reading the clipboard itself makes Android show a notice.
fun clipboardHasImage(context: Context): Boolean =
	context.getSystemService(ClipboardManager::class.java).primaryClipDescription?.hasMimeType("image/*") == true

fun clipboardImage(context: Context): Uri? = context.getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.uri

// What browsers and keyboards call a copied image: image.png, a number or a hash.
private val unnamed = Regex("""image|[\da-f_-]{12,}""", RegexOption.IGNORE_CASE)

// A screenshot keeps its own name.
suspend fun readImage(context: Context, uri: Uri): Document {
	val image = readDocument(context, uri)
	if (image.name.substringAfterLast('.').lowercase() in setOf("png", "jpg", "jpeg", "gif", "webp", "heic") && !unnamed.matches(image.name.substringBeforeLast('.'))) return image
	val type = MimeTypeMap.getSingleton().getExtensionFromMimeType(context.contentResolver.getType(uri)) ?: "png"
	val time = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH-mm-ss"))
	return image.copy(name = context.getString(R.string.image) + " $time.$type")
}

suspend fun saveDocument(context: Context, uri: Uri, encoded: String) = withContext(Dispatchers.IO) {
	require(uri.scheme == "content" && encoded.length <= 4 * ((limitBytes + 2) / 3))
	val bytes = Base64.decode(encoded, Base64.NO_WRAP)
	require(bytes.size in 1..limitBytes)
	context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes) }
		?: throw IOException("File unavailable")
}
