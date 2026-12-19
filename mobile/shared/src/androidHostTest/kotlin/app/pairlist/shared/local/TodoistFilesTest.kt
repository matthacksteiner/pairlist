package app.pairlist.shared.local

import app.pairlist.shared.ApiError
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.io.encoding.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

class TodoistFilesTest {
	private val header = "TYPE,CONTENT,PRIORITY,INDENT,EXTRA\n"
	private val csv = header + "task,Pack,4,1,"

	private fun archive(vararg entries: Pair<String, ByteArray>): ByteArray {
		val bytes = ByteArrayOutputStream()
		ZipOutputStream(bytes, Charsets.ISO_8859_1).use { zip ->
			for ((name, data) in entries) {
				zip.putNextEntry(ZipEntry(name))
				zip.write(data)
				zip.closeEntry()
			}
		}
		return bytes.toByteArray()
	}

	private fun projectName(name: String, data: ByteArray) = parseExport(buildJsonArray {
		add(buildJsonObject { put("name", name); put("data", Base64.encode(data)) })
	}).single().jsonObject.getValue("name").jsonPrimitive.content

	@Test fun `ZIP ignores entries outside the CSV budget`() {
		val large = ByteArray(todoistUnpackedLimit + 1)
		val bytes = archive("attachment.bin" to large, "__MACOSX/sidecar.csv" to large, "Packing.csv" to csv.encodeToByteArray())
		assertEquals("Packing", projectName("archive.zip", bytes))
	}

	@Test fun `ZIP decodes unflagged names as Latin-1`() {
		val bytes = archive("Café.csv" to csv.encodeToByteArray())
		assertEquals("Café", projectName("archive.zip", bytes))
	}

	@Test fun `ZIP accepts trailing bytes after the end record`() {
		val bytes = archive("Packing.csv" to csv.encodeToByteArray()) + byteArrayOf(1, 2, 3)
		assertEquals("Packing", projectName("archive.zip", bytes))
	}

	@Test fun `CSV accepts 32001 characters of field data in one row`() {
		val atLimit = csv + "x".repeat(32001 - "taskPack41".length)
		assertEquals("Packing", projectName("Packing.csv", atLimit.encodeToByteArray()))
		assertFailsWith<ApiError> { projectName("Packing.csv", (atLimit + "x").encodeToByteArray()) }
	}
}
