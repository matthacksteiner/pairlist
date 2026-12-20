package app.pairlist

// What another app shared, as the title and notes of a new task.
data class Shared(val title: String, val notes: String)

// A subject, as a browser sends the page title, names the task, and the text goes to the notes.
// Without one, the first line names it. A title over the limit is cut, and the whole of it heads the notes.
fun shared(subject: String?, text: String?): Shared? {
	fun clean(value: String?) = value.orEmpty().replace(Regex("\r\n?"), "\n").trim()
	val about = clean(subject)
	val body = clean(text)
	if (about.isEmpty() && body.isEmpty()) return null
	val (raw, rest) = when {
		about.isNotEmpty() -> about to if (body == about) "" else body
		else -> body.substringBefore('\n') to body.substringAfter('\n', "").trim()
	}
	val whole = raw.replace(Regex("""\s+"""), " ")
	if (whole.length <= 300) return Shared(whole, rest.take(4000))
	return Shared(whole.take(300), (if (rest.isEmpty()) whole else whole + "\n\n" + rest).take(4000))
}
