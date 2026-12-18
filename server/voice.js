// Voice input. The first account sets up a speech service with an
// OpenAI-compatible API. The server sends it a recording and returns one
// quick-input line per task it heard, so the clients parse dates, projects
// and people exactly as if the line had been typed.

/** @typedef {{ name: string, sections: string[], people: string[] }} VoiceProject */
/** @typedef {{ now: string, lang: string, projects: VoiceProject[], current?: VoiceProject, labels: string[], spoken: boolean }} VoiceContext */

const TYPES = {
  webm: "audio/webm",
  ogg: "audio/ogg",
  m4a: "audio/mp4",
  mp4: "audio/mp4",
  mp3: "audio/mpeg",
  wav: "audio/wav",
  aac: "audio/aac",
  flac: "audio/flac",
};
// Decoded size of a recording: five minutes need far less in any of the formats.
const LARGEST = 5 * 1024 * 1024;
// The interface languages, named for the model, and the name each gives the
// inbox, so a task the model sends there reads as "#<name>" in the app.
// test/language.test.js checks the names against public/lang/ and Android.
export const LANGUAGES = {
  en: "English",
  de: "German",
  fr: "French",
  es: "Spanish",
  it: "Italian",
  nl: "Dutch",
};
// The language a client asks for, or English for anything else.
/** @param {unknown} lang */
export const languageOf = (lang) =>
  typeof lang === "string" && Object.hasOwn(LANGUAGES, lang) ? lang : "en";
export const INBOX = {
  en: "Inbox",
  de: "Eingang",
  fr: "Boîte de réception",
  es: "Bandeja de entrada",
  it: "Posta in arrivo",
  nl: "Inbox",
};
const MOST = 50;
const WEEKDAYS = [
  "Sunday",
  "Monday",
  "Tuesday",
  "Wednesday",
  "Thursday",
  "Friday",
  "Saturday",
];

// Suggestions for OpenRouter, tried with German speech in December 2026. Each
// model there has endpoints that keep no data. The first one is the default.
export const PRESETS = [
  {
    id: "best",
    transcribe: "mistralai/voxtral-mini-transcribe-3-0",
    model: "anthropic/claude-haiku-5.5",
  },
  {
    id: "cheap",
    transcribe: "nvidia/nemotron-3.5-transcribe",
    model: "xiaomi/mimo-v2.6-flash",
  },
  { id: "direct", transcribe: "", model: "xiaomi/mimo-v2.6-flash" },
];
const DEFAULT_URL = "https://openrouter.ai/api/v1";

const clean = (s, max) =>
  typeof s === "string" ? s.replace(/\s+/g, " ").trim().slice(0, max) : "";
const same = (list, name) => {
  const wanted = clean(name, 100).toLowerCase();
  return wanted ? list.find((x) => x.toLowerCase() === wanted) : undefined;
};

/** @param {VoiceContext} c */
export function voicePrompt(c) {
  const [day, time] = c.now.split("T");
  const weekday = WEEKDAYS[new Date(day + "T12:00Z").getUTCDay()];
  return `You turn a spoken note into tasks for a task list. Answer with one JSON object and nothing else:
{${c.spoken ? '"transcript": "", ' : ""}"tasks": [{"title": "", "when": "", "project": "", "section": "", "person": "", "priority": 4, "labels": []}]}

Rules:
- One task for each thing to do, in the order spoken. If there is nothing to do, "tasks" is [].${c.spoken ? '\n- "transcript": what was said, word for word, in the language spoken.' : ""}
- "title": short, in the language spoken, without the date, time, repetition, project or person.
- "when": only the date, time and repetition that was said, in the language spoken, written like one of these: "tomorrow 9am", "morgen um 9 Uhr", "Friday", "next Monday at 14:30", "24.12.", "in 3 days", "in zwei Wochen", "every Monday", "jeden 15. im Monat", "every weekday at 7:30", "alle 2 Wochen". Empty if none was said.
- When the speaker corrects themselves, keep only the correction. Leave out filler words such as "ähm" or "um".
- Write numbers in "when" as digits: "um 9 Uhr", not "um neun".
- "project", "section" and "person": only a name from the lists below, written exactly as listed, otherwise "". A section belongs to its project.
- "priority": 1 for urgent, 2 for important, 3 for a little important, otherwise 4.
- "labels": only names from the list below, otherwise [].

Now: ${weekday}, ${day}, ${time}. App language: ${LANGUAGES[c.lang]}.
Open project: ${JSON.stringify(c.current?.name ?? "Inbox")}
Projects with their sections and people: ${JSON.stringify(c.projects)}
Labels: ${JSON.stringify(c.labels)}`;
}

// Models often wrap JSON in a code fence or a sentence.
export function readReply(text) {
  const start = text.indexOf("{"),
    end = text.lastIndexOf("}");
  if (start < 0 || end < start) return null;
  try {
    const reply = JSON.parse(text.slice(start, end + 1));
    if (Array.isArray(reply?.tasks)) return reply;
  } catch {}
  return null;
}

/** @param {any[]} tasks @param {VoiceContext} c */
export function taskLines(tasks, c) {
  const names = c.projects.map((x) => x.name);
  const lines = [];
  for (const t of tasks.slice(0, MOST)) {
    if (typeof t !== "object" || !t) continue;
    // A word such as "#1" or "@home" in the title would be read as a marker.
    const title = clean(t.title, 300).replace(/(^|\s)[#/+@]+(?=\S)/g, "$1");
    if (!title) continue;
    const named = same(names, t.project),
      project = named ? c.projects[names.indexOf(named)] : undefined,
      target = project ?? c.current,
      section = target && same(target.sections, t.section),
      person = target && same(target.people, t.person),
      labels = (Array.isArray(t.labels) ? t.labels : [])
        .map((x) => same(c.labels, clean(x, 50).replace(/^@+/, "")))
        .filter(Boolean);
    lines.push(
      [
        title,
        clean(t.when, 100),
        [1, 2, 3].includes(t.priority) && "p" + t.priority,
        project && "#" + project.name,
        section && "/" + section,
        person && "+" + person,
        ...new Set(labels.map((x) => "@" + x)),
      ]
        .filter(Boolean)
        .join(" "),
    );
  }
  return lines;
}

export function voiceSetup({ db, run, all, check }) {
  db.exec(
    "CREATE TABLE IF NOT EXISTS settings(key TEXT PRIMARY KEY,value TEXT)",
  );
  const read = () => {
    const s = Object.fromEntries(
      all("SELECT key,value FROM settings WHERE key LIKE 'voice%'").map((x) => [
        x.key,
        x.value,
      ]),
    );
    return {
      url: s.voiceUrl || "",
      key: s.voiceKey || "",
      transcribe: s.voiceTranscribe || "",
      model: s.voiceModel || "",
    };
  };
  const store = (key, value) =>
    value
      ? run("INSERT OR REPLACE INTO settings VALUES(?,?)", key, value)
      : run("DELETE FROM settings WHERE key=?", key);
  // Until the first save, the form starts with OpenRouter and the first suggestion.
  const shown = ({ url, key, transcribe, model }) => ({
    ...(url || model
      ? { url, transcribe, model }
      : {
          url: DEFAULT_URL,
          transcribe: PRESETS[0].transcribe,
          model: PRESETS[0].model,
        }),
    keySet: !!key,
    presets: PRESETS,
  });
  const fail = (message) => check(false, message, 424);

  // Calls the speech service. The key never goes back to a client.
  async function call(s, path, init, until) {
    /** @type {Response} */
    let r;
    try {
      r = await fetch(s.url.replace(/\/+$/, "") + path, {
        ...init,
        headers: {
          ...(s.key && { Authorization: "Bearer " + s.key }),
          ...init.headers,
        },
        signal: AbortSignal.timeout(Math.max(1, until - Date.now())),
      });
    } catch (e) {
      fail(
        e?.name === "TimeoutError"
          ? "The speech service took too long"
          : "The speech service is unreachable",
      );
    }
    // Only the status: the service's own message may quote the key.
    if (!r.ok) fail("The speech service answered " + r.status);
    const body = await r.json().catch(() => null);
    if (!body) fail("The speech service sent no JSON");
    return body;
  }

  return {
    ready: () => {
      const s = read();
      return !!(s.url && s.model);
    },

    /** @param {number} u @param {any} b */
    settings(u, b) {
      check(u === 1, "Only the first account can set up voice input", 403);
      if (!b.save) return shown(read());
      for (const name of ["url", "transcribe", "model"])
        check(typeof b[name] === "string" && b[name].length <= 200);
      check(
        b.key === undefined ||
          (typeof b.key === "string" && b.key.length <= 500),
      );
      const url = b.url.trim();
      check(
        !url ||
          (URL.canParse(url) &&
            ["http:", "https:"].includes(new URL(url).protocol)),
        "Enter an http or https address",
      );
      // A key belongs to its service: a new address without a new key drops it.
      const before = read().url;
      const moved =
        !!before && (!url || new URL(before).origin !== new URL(url).origin);
      store("voiceUrl", url);
      store("voiceTranscribe", b.transcribe.trim());
      store("voiceModel", b.model.trim());
      if (b.clearKey || (moved && !b.key?.trim())) store("voiceKey", "");
      else if (b.key?.trim()) store("voiceKey", b.key.trim());
      return shown(read());
    },

    /** @param {any} b @param {Omit<VoiceContext, "now" | "lang" | "spoken">} known */
    async recognize(b, known) {
      const s = read();
      check(s.url && s.model, "Voice input is not set up", 409);
      // Both calls together stay below the 60 second timeout of common proxies.
      const until = Date.now() + 55000;
      check(Object.hasOwn(TYPES, b.format), "Unsupported recording");
      check(typeof b.audio === "string" && b.audio.length > 0);
      const audio = Buffer.from(b.audio, "base64");
      check(audio.length > 0 && audio.length <= LARGEST, "Recording too long");
      check(
        typeof b.now === "string" &&
          /^\d{4}-\d\d-\d\dT\d\d:\d\d$/.test(b.now) &&
          Number.isFinite(Date.parse(b.now + ":00Z")),
      );
      /** @type {VoiceContext} */
      const c = {
        ...known,
        now: b.now,
        lang: languageOf(b.lang),
        spoken: !s.transcribe,
      };
      let transcript = "";
      if (s.transcribe) {
        const form = new FormData();
        form.append(
          "file",
          new Blob([audio], { type: TYPES[b.format] }),
          "recording." + b.format,
        );
        form.append("model", s.transcribe);
        const heard = await call(
          s,
          "/audio/transcriptions",
          {
            method: "POST",
            body: form,
          },
          until,
        );
        transcript = clean(heard.text, 20000);
        if (!transcript) return { transcript, tasks: [] };
      }
      const reply = await call(
        s,
        "/chat/completions",
        {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({
            model: s.model,
            temperature: 0,
            messages: [
              { role: "system", content: voicePrompt(c) },
              {
                role: "user",
                content: transcript
                  ? "Spoken note:\n" + transcript
                  : [
                      { type: "text", text: "The spoken note is attached." },
                      {
                        type: "input_audio",
                        input_audio: { data: b.audio, format: b.format },
                      },
                    ],
              },
            ],
          }),
        },
        until,
      );
      const content = reply.choices?.[0]?.message?.content;
      // Some services send the answer as a list of parts.
      const text = Array.isArray(content)
        ? content.map((x) => x?.text ?? "").join("")
        : String(content ?? "");
      const parsed = readReply(text);
      if (!parsed) fail("The speech service sent no tasks");
      return {
        transcript: transcript || clean(parsed.transcript, 20000),
        tasks: taskLines(parsed.tasks, c),
      };
    },
  };
}
