package app.pairlist.shared.local

import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipInputStream

internal actual fun digest(value: String): String =
	MessageDigest.getInstance("SHA-256").digest(value.encodeToByteArray()).toHexString()

internal actual fun randomBatch(): String = UUID.randomUUID().toString()

internal actual fun unzip(bytes: ByteArray, remaining: Int): List<UnzippedCsv> {
	// ZipInputStream reads local headers and can otherwise accept a truncated archive.
	check(hasZipEnd(bytes))
	val entries = mutableListOf<UnzippedCsv>()
	val names = mutableSetOf<String>()
	val buffer = ByteArray(8192)
	var accepted = 0
	var ignored = 0
	ZipInputStream(bytes.inputStream()).use { zip ->
		while (true) {
			val entry = zip.nextEntry ?: break
			val csv = isTodoistCsv(entry.name)
			val output = if (csv) ByteArrayOutputStream() else null
			if (csv) checkRequest(
				entry.name.length <= 512 && names.size < todoistFileLimit && names.add(entry.name) &&
					maxOf(entry.size, entry.compressedSize) <= remaining - accepted,
				todoistFileError,
			)
			while (true) {
				val read = zip.read(buffer)
				if (read < 0) break
				if (output != null) {
					checkRequest(read <= remaining - accepted - output.size(), todoistFileError)
					output.write(buffer, 0, read)
				} else {
					// Limit inflation even for files that are only read to reach the next entry.
					ignored += read
					checkRequest(ignored <= todoistUnpackedLimit, todoistFileError)
				}
			}
			if (output != null) {
				val charged = maxOf(output.size().toLong(), entry.compressedSize)
				checkRequest(charged <= remaining - accepted, todoistFileError)
				accepted += charged.toInt()
				entries.add(UnzippedCsv(entry.name, output.toByteArray(), charged.toInt()))
			}
		}
	}
	return entries
}

private fun hasZipEnd(bytes: ByteArray): Boolean {
	// End of central directory has a 22-byte header and an optional 16-bit comment.
	for (index in bytes.size - 22 downTo (bytes.size - 22 - 65535).coerceAtLeast(0)) {
		if (bytes[index] == 0x50.toByte() && bytes[index + 1] == 0x4b.toByte() &&
			bytes[index + 2] == 5.toByte() && bytes[index + 3] == 6.toByte()
		) {
			val comment = (bytes[index + 20].toInt() and 255) + ((bytes[index + 21].toInt() and 255) shl 8)
			if (index + 22 + comment == bytes.size) return true
		}
	}
	return false
}
