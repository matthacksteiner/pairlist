# Voice input: speak, review, add

## Intent

Speak freely, for example "call the dentist tomorrow at nine, pay the rent on Friday and buy milk for home", and get several ready tasks with date, project and priority. It works the same in the browser and in the Android app. Pairlist is self-hosted and public, so the speech service is a setting: whoever runs a server picks the provider and the models. Any service with an OpenAI-compatible API works (OpenRouter, OpenAI, Groq, Mistral, Gemini, a local Ollama or LM Studio, LiteLLM).

## Goals

- Record, upload once, get a list of task lines, review and edit them, add them all.
- The server owner sets base URL, API key, a transcription model and a task model in the app. The key never leaves the server.
- Dates, repetitions, projects, sections, people, labels and priority go through the existing quick-input parser, so a spoken task behaves exactly like a typed one.

## Non-goals

- Live streaming, editing tasks by voice, speech output.
- Per-user providers or keys, usage quotas beyond a rate limit.
- Speech recognition on the device.

## Anti-goals

- The API key reaching a client, a log or an error message.
- Tasks created without the user seeing them first.
- A dependency on one provider's private API.

## Approaches considered

1. **Record, upload, review** (chosen). One request after recording. The server calls the provider and returns quick-input lines. Simple, works with every OpenAI-compatible provider, reuses the parser and the normal save path, including the offline queue for the save itself.
2. Live streaming over a WebSocket with tool calls. Best feel, but much more code, and no common realtime API across providers.
3. Speech recognition on the device, text to the server. Cheap, but no Firefox support, Chrome sends the audio to Google anyway, and long German dictation is weaker.

## Design

### Settings (server)

New table `settings(key TEXT PRIMARY KEY, value TEXT)` with `voiceUrl`, `voiceKey`, `voiceTranscribe`, `voiceModel`.

Action `voiceSettings`, first account only (`u === 1`, like invitations):

- Without `save`: returns `{ url, transcribe, model, keySet }`.
- With `save: true`: takes `url` (empty, or an `http:`/`https:` URL, at most 200 characters), `transcribe` and `model` (at most 200 characters each), `key` (at most 500 characters; empty or missing keeps the stored key) and `clearKey` (removes it). Returns the read shape.

`state` gets `voice: boolean`, true when URL and task model are set.

### Recognition (server, `voice.js`)

Action `voice`, sent with `X-Attachment: 1`, so the body may be large:

```
{ audio: base64, format: "webm"|"ogg"|"m4a"|"mp4"|"mp3"|"wav"|"aac"|"flac",
  now: "YYYY-MM-DDTHH:MM" (device local time), lang: "de"|"en", p: project id or 0 }
→ { transcript: string, tasks: string[] }
```

- At most 6 requests per minute per account. Audio at most 5 MiB decoded.
- With a transcription model: `POST {url}/audio/transcriptions` as multipart (`file`, `model`), then `POST {url}/chat/completions` with the transcript.
- Without one: `POST {url}/chat/completions` with the audio as an `input_audio` content part, for models that understand audio directly.
- The chat prompt holds the local date and weekday, the language, and the account's projects, sections, people and labels. The model answers JSON: `{"transcript"?, "tasks":[{title, when, project, section, person, priority, labels}]}`. The reply is read tolerantly (code fences and surrounding text are ignored).
- The server turns each task into one quick-input line: `title when pN #Project /Section +person @label`. Names the account does not have are dropped. At most 50 lines.
- Timeouts of 60 seconds per call. Provider failures answer 424 with a short message that names the HTTP status, never the key or the provider's body.
- Not configured: 409 "Voice input is not set up".

### Browser

- A microphone button next to "Add task" (sidebar and floating button) when `state.voice` and `MediaRecorder` exist.
- A dialog: recording with a timer and Stop (at most 5 minutes), then "Listening…" while the server works, then the review: one editable line per task with its recognized parts highlighted, a remove button per line, the transcript in a fold, and "Add N tasks".
- Saving parses each line with `parseTask` against projects, sections and people, defaulting to the open project, and sends it through `api("save")` like the quick add of subtasks.
- Account menu, first account only: "Voice input" with the four settings.

### Android

- A microphone action in the add-task sheet when `state.voice`. Records with `MediaRecorder` (AAC in MPEG-4, mono, 16 kHz, 32 kbit/s, `m4a`), asks for `RECORD_AUDIO` when needed, stops at 5 minutes.
- The same review: editable lines parsed with the shared Kotlin parser, remove per line, add all through the existing write path.
- Account screen, first account only: the same four settings.

### Docs

User guide (how to use it), configuration (setting it up, provider examples), security (what leaves the server, where the key is), README feature list, architecture code map, `types/data.d.ts`.

## Left to the builder

Icons, exact copy, layout details within the existing styles.

## Plan

1. Server: `settings` table, `voice.js` with settings, prompt, provider calls, reply parsing and line building; wire actions and the upload allowance into `server.js`; `state.voice`. Tests with a stubbed `fetch` in `voice.test.js`.
2. Web: `public/voice.js` for recording, review and settings; hooks in `app.js` (button, account menu item, upload header); styles in a co-located `public/voice.css`; strings.
3. Android: recording, review sheet, settings, strings (de/en), permission in the manifest.
4. Types and docs.
5. `pnpm run check`, the Android unit tests and lint, then the code review.
