package app.pairlist.shared

actual fun readResource(name: String): String =
	checkNotNull(object {}.javaClass.classLoader?.getResourceAsStream(name)) { "Missing $name" }
		.bufferedReader().use { it.readText() }
