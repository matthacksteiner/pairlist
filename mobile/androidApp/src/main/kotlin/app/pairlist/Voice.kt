package app.pairlist

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import app.pairlist.shared.*
import app.pairlist.ui.appLanguage
import app.pairlist.ui.previewTitle
import java.io.File
import java.time.ZoneId
import kotlinx.datetime.LocalDateTime
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

// Speech needs little: mono at 16 kHz and 32 kbit/s keep five minutes at about 1.2 MB.
fun startRecorder(context: Context, file: File): MediaRecorder {
	@Suppress("DEPRECATION")
	val recorder = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else MediaRecorder()
	try {
		recorder.setAudioSource(MediaRecorder.AudioSource.MIC)
		recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
		recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
		recorder.setAudioChannels(1)
		recorder.setAudioSamplingRate(16_000)
		recorder.setAudioEncodingBitRate(32_000)
		recorder.setOutputFile(file.absolutePath)
		recorder.prepare()
		recorder.start()
	} catch (e: Exception) {
		recorder.release()
		throw e
	}
	return recorder
}

// A line from the review as the save request for a new task, parsed like a typed one. [initial] is the task the sheet opened with:
// the open project and its date. Throws the message the sheet shows when the line cannot be saved.
fun voiceTask(line: String, state: State, initial: Task, inbox: String, now: LocalDateTime): JsonObject {
	val parsed = parseTask(line, state.projects + Project(0, inbox), now, state.sections, initial.p, lang = appLanguage())
	val task = initial.previewTitle(parsed, null, initial)
	// The Kotlin parser does not read "+name" yet, so a person of a shared project is picked here.
	val people = state.projects.find { it.id == task.p }?.takeIf { it.shared }?.people().orEmpty()
	var assigned = 0L
	val named = Regex("""(?:^|\s)\+([A-Za-z0-9._-]+)(?=\s|$)""").replace(parsed.title) { m ->
		val person = people.find { it.name.equals(m.groupValues[1], ignoreCase = true) }
		if (person == null || assigned != 0L) m.value else { assigned = person.id; " " }
	}
	// A symbol without a choice is left over from typing.
	val name = named.replace(Regex("""(?:^|\s)[#/]$"""), "").replace(Regex("""\s+"""), " ").trim()
	if (!parsed.section.isNullOrBlank() && task.p == 0L) throw ApiError(400, "Select a project for this section")
	if (parsed.invalid || (task.repeat.isNotEmpty() && task.interval !in 1..365)) throw ApiError(400, "Check date, time or interval")
	if (name.isEmpty()) throw ApiError(400, "Enter a task name")
	if (task.repeat.isNotBlank() && task.due.isEmpty()) throw ApiError(400, "Choose a due date for repetition")
	return buildJsonObject {
		put("title", name)
		put("notes", "")
		put("labels", task.labels.split(Regex("""[\s,]+""")).filter(String::isNotBlank).map { "@" + it.trimStart('@') }.distinct().joinToString(" "))
		put("p", task.p)
		put("section", if (task.p == 0L) "" else task.section)
		put("parent", 0)
		put("assigned", assigned)
		put("priority", task.priority)
		put("due", task.due)
		put("alarm", task.alarm)
		put("repeat", task.repeat)
		put("place", "")
		put("interval", if (task.repeat.isBlank()) 1 else task.interval)
		put("fromDone", task.fromDone)
		put("until", if (task.repeat.isBlank()) "" else task.until)
		put("zone", ZoneId.systemDefault().id)
	}
}
