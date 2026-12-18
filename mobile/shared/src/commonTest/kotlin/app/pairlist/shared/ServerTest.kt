package app.pairlist.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ServerTest {
	@Test
	fun `local origin is not a server address`() {
		assertNull(normalizeServer(localOrigin))
		assertNull(normalizeServer("local"))
		assertNull(normalizeServer("file:///x"))
	}

	@Test
	fun normalizesOrigins() {
		assertEquals("https://tasks.example.org", normalizeServer("HTTPS://Tasks.Example.org/"))
		assertEquals("https://a.b", normalizeServer("https://a.b:443"))
		assertEquals("https://a.b:8443", normalizeServer("  https://a.b:8443//  "))
		assertNull(normalizeServer("https://a.b/path"))
		assertNull(normalizeServer("http://a.b"))
		assertNull(normalizeServer(""))
		assertEquals("http://127.0.0.1:3847", normalizeServer("http://127.0.0.1:3847"))
		assertNull(normalizeServer("http://127.0.0.1:3000"))
	}
}
