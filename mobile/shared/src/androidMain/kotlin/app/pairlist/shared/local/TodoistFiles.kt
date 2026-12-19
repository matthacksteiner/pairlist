package app.pairlist.shared.local

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream

internal actual fun digest(value: String): String =
	MessageDigest.getInstance("SHA-256").digest(value.encodeToByteArray()).toHexString()

internal actual fun randomBatch(): String = UUID.randomUUID().toString()

// Like fflate, read the central directory first so ignored entries are never inflated.
internal actual fun unzip(bytes: ByteArray, remaining: Int): List<UnzippedCsv> {
	val zip = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
	val end = (bytes.size - 22 downTo (bytes.size - 65558).coerceAtLeast(0))
		.firstOrNull { zip.getInt(it) == 0x06054b50 } ?: error("Missing ZIP directory")
	val zip64 = if (end >= 20 && zip.getInt(end - 20) == 0x07064b50) {
		zip.getLong(end - 12).zipOffset(bytes.size - 56).takeIf { zip.getInt(it) == 0x06064b50 }
	} else null
	val count = zip64?.let { zip.getLong(it + 32).zipOffset(bytes.size / 46) } ?: zip.u16(end + 8)
	var offset = (zip64?.let { zip.getLong(it + 48) } ?: zip.u32(end + 16)).zipOffset(end)
	val entries = mutableListOf<UnzippedCsv>()
	val names = mutableSetOf<String>()
	var accepted = 0
	repeat(count) {
		check(offset <= end - 46 && zip.getInt(offset) == 0x02014b50)
		val flags = zip.u16(offset + 8)
		val method = zip.u16(offset + 10)
		val nameStart = offset + 46
		val extraStart = nameStart + zip.u16(offset + 28)
		val extraEnd = extraStart + zip.u16(offset + 30)
		val next = extraEnd + zip.u16(offset + 32)
		check(next <= end)
		val name = if ((flags and 0x800) != 0) {
			bytes.decodeToString(nameStart, extraStart, throwOnInvalidSequence = true)
		} else String(bytes, nameStart, extraStart - nameStart, Charsets.ISO_8859_1)
		if (isTodoistCsv(name)) {
			val (size, compressed, header) = zip.entrySizes(offset, extraStart, extraEnd)
			checkRequest(
				name.length <= 512 && names.size < todoistFileLimit && names.add(name) &&
					size in 0..(remaining - accepted).toLong() && compressed in 0..(remaining - accepted).toLong(),
				todoistFileError,
			)
			val local = header.zipOffset(offset - 30)
			check(zip.getInt(local) == 0x04034b50)
			val start = local + 30 + zip.u16(local + 26) + zip.u16(local + 28)
			check(start + compressed <= offset && (flags and 1) == 0)
			val charged = maxOf(size, compressed).toInt()
			val data = when (method) {
				0 -> bytes.copyOfRange(start, start + compressed.toInt())
				8 -> inflate(bytes, start, compressed.toInt(), size.toInt())
				else -> error("Unsupported ZIP compression")
			}
			accepted += charged
			entries.add(UnzippedCsv(name, data, charged))
		}
		offset = next
	}
	return entries
}

private fun ByteBuffer.u16(offset: Int) = getShort(offset).toInt() and 0xffff
private fun ByteBuffer.u32(offset: Int) = getInt(offset).toLong() and 0xffffffffL

private fun Long.zipOffset(limit: Int): Int {
	check(this in 0..limit.toLong())
	return toInt()
}

private fun ByteBuffer.entrySizes(header: Int, extraStart: Int, extraEnd: Int): Triple<Long, Long, Long> {
	val size = u32(header + 24)
	val compressed = u32(header + 20)
	val offset = u32(header + 42)
	val missing = 0xffffffffL
	if (size != missing && compressed != missing && offset != missing) return Triple(size, compressed, offset)
	var extra = extraStart
	while (extra + 4 <= extraEnd) {
		val end = extra + 4 + u16(extra + 2)
		check(end <= extraEnd)
		if (u16(extra) == 1) {
			var value = extra + 4
			fun read(field: Long): Long {
				if (field != missing) return field
				check(value + 8 <= end)
				return getLong(value).also { value += 8 }
			}
			return Triple(read(size), read(compressed), read(offset))
		}
		extra = end
	}
	error("Missing ZIP64 entry sizes")
}

private fun inflate(bytes: ByteArray, start: Int, compressed: Int, size: Int): ByteArray {
	val inflater = Inflater(true)
	try {
		val output = ByteArrayOutputStream()
		val buffer = ByteArray(8192)
		InflaterInputStream(bytes.inputStream(start, compressed), inflater).use { input ->
			while (true) {
				val read = input.read(buffer)
				if (read < 0) break
				checkRequest(read <= size - output.size(), todoistFileError)
				output.write(buffer, 0, read)
			}
		}
		check(output.size() == size)
		return output.toByteArray()
	} finally {
		inflater.end()
	}
}
