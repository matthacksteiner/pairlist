package app.pairlist.shared

const val localOrigin = "local:"

private val httpsOrigin = Regex("https://[a-zA-Z0-9.-]+(:[0-9]+)?")
private val defaultPort = Regex("^(https://[^/]+):443$")

/** Same rules as the old WebView shell: canonical lowercase origin, HTTPS only, plus the local dev server. */
fun normalizeServer(input: String): String? {
	val s = input.trim().trimEnd('/').lowercase().replace(defaultPort, "$1")
	return if (httpsOrigin.matches(s) || s == "http://127.0.0.1:3847") s else null
}
