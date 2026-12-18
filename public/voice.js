// Voice input: record, let the server find the tasks, review them as
// quick-input lines and add them all.
import { tr, esc, projectPeople, isShared } from "./extras.js";
import { parseTask } from "./input.js";
import { lang, L } from "./language.js";

const LONGEST = 5 * 60 * 1000;
// The first container this browser records in, with the server's name for it.
const FORMATS = [
  ["audio/webm;codecs=opus", "webm"],
  ["audio/webm", "webm"],
  ["audio/ogg;codecs=opus", "ogg"],
  ["audio/mp4", "mp4"],
];

let asking = false;

export const canRecord = () =>
  !!window.MediaRecorder && !!navigator.mediaDevices?.getUserMedia;

/**
 * Holding the button for half a second calls `start` instead of its click.
 * @param {HTMLElement} button
 * @param {() => void} start
 */
export function holdToSpeak(button, start) {
  let timer = undefined,
    held = false;
  const stop = () => clearTimeout(timer);
  button.addEventListener("pointerdown", (e) => {
    if (e.button !== 0) return;
    held = false;
    timer = setTimeout(() => {
      // A redraw may have replaced the button meanwhile.
      if (!button.isConnected) return;
      held = true;
      navigator.vibrate?.(20);
      start();
    }, 500);
  });
  for (const type of ["pointerup", "pointerleave", "pointercancel"])
    button.addEventListener(type, stop);
  // The click after a hold must not open the task dialog as well.
  button.addEventListener("click", (e) => {
    if (!held) return;
    held = false;
    e.stopPropagation();
  });
  button.addEventListener("contextmenu", (e) => e.preventDefault());
}

const local = (d) =>
  new Date(d.getTime() - d.getTimezoneOffset() * 60000)
    .toISOString()
    .slice(0, 16);
const clock = (ms) => {
  const s = Math.floor(ms / 1000);
  return Math.floor(s / 60) + ":" + String(s % 60).padStart(2, "0");
};
const count = (n) =>
  n === 1
    ? tr("1 Aufgabe hinzufügen", "Add 1 task")
    : tr(n + " Aufgaben hinzufügen", "Add " + n + " tasks");
const encode = (blob) =>
  new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onload = () =>
      resolve(/** @type {string} */ (reader.result).split(",")[1]);
    reader.onerror = () => reject(reader.error);
    reader.readAsDataURL(blob);
  });

/**
 * @param {{ api: ApiRequest, listen: (data: object) => Promise<VoiceResult>,
 *   dialog: Function, modal: HTMLDialogElement, message: (s: string) => void,
 *   paintMarks: Function, state: State, p: number }} app
 */
export async function speak({
  api,
  listen,
  dialog,
  modal,
  message,
  paintMarks,
  state,
  p,
}) {
  const title = tr("Aufgaben sprechen", "Speak tasks");
  // A second click while the browser still asks for the microphone starts nothing.
  if (asking) return;
  let stream;
  asking = true;
  try {
    stream = await navigator.mediaDevices.getUserMedia({ audio: true });
  } catch {
    return message(
      tr(
        "Pairlist darf das Mikrofon nicht verwenden.",
        "Pairlist may not use the microphone.",
      ),
    );
  } finally {
    asking = false;
  }
  const [type, format] = FORMATS.find(([x]) =>
    MediaRecorder.isTypeSupported(x),
  ) ?? ["", "webm"];
  const recorder = new MediaRecorder(stream, {
    ...(type && { mimeType: type }),
    audioBitsPerSecond: 32000,
  });
  const chunks = [];
  recorder.ondataavailable = (e) => chunks.push(e.data);
  let session = {};
  const release = () => stream.getTracks().forEach((x) => x.stop());
  dialog(
    title,
    `<div class="voice-recording"><span class="voice-dot" aria-hidden="true"></span><output>0:00</output></div>
 <p class="voice-hint">${tr("Sprich einfach drauflos, zum Beispiel: „Morgen um 9 Zahnarzt anrufen, am Freitag Miete überweisen und Milch kaufen.“", "Just speak, for example: “Call the dentist tomorrow at 9, pay the rent on Friday and buy milk.”")}</p>`,
    null,
    `<button type="button" class="primary voice-stop"><i data-lucide="square"></i>${tr("Fertig", "Done")}</button>`,
  );
  const started = Date.now(),
    time = modal.querySelector("output"),
    ticker = setInterval(
      () => (time.textContent = clock(Date.now() - started)),
      500,
    ),
    limit = setTimeout(() => recorder.stop(), LONGEST);
  const current = session;
  // Closing the dialog while recording or waiting drops the recording.
  modal.addEventListener(
    "close",
    () => {
      if (session !== current) return;
      session = null;
      if (recorder.state !== "inactive") recorder.stop();
    },
    { once: true },
  );
  recorder.onstop = async () => {
    clearInterval(ticker);
    clearTimeout(limit);
    release();
    if (session !== current) return;
    modal.querySelector(".voice-recording").classList.add("waiting");
    modal.querySelector(".voice-hint").textContent = tr(
      "Aufgaben werden erkannt …",
      "Finding the tasks …",
    );
    modal.querySelector(".voice-stop").remove();
    try {
      const audio = await encode(new Blob(chunks, { type: recorder.mimeType }));
      const heard = await listen({
        audio,
        format,
        now: local(new Date()),
        lang: lang === "de" ? "de" : "en",
        p,
      });
      if (session !== current) return;
      session = null;
      review({ api, dialog, modal, paintMarks, state, p }, heard);
    } catch (e) {
      if (session !== current) return;
      session = null;
      modal.close();
      message(e.message);
    }
  };
  const stop = /** @type {HTMLButtonElement} */ (
    modal.querySelector(".voice-stop")
  );
  stop.onclick = () => recorder.stop();
  // Enter stops the recording. The dialog may have been open already, so autofocus would not apply.
  stop.focus();
  recorder.start();
}

/**
 * @param {Omit<Parameters<typeof speak>[0], "message" | "listen">} app
 * @param {VoiceResult} heard
 */
function review({ api, dialog, modal, paintMarks, state, p }, heard) {
  const projects = [...state.projects, { id: 0, name: L("Inbox") }],
    people = state.projects.flatMap((x) =>
      isShared(x)
        ? projectPeople(x).map(({ id, name }) => ({ p: x.id, id, name }))
        : [],
    );
  const lines = () =>
    /** @type {HTMLInputElement[]} */ ([
      ...modal.querySelectorAll(".voice-lines input"),
    ]);
  const read = (input) =>
    parseTask(input.value, projects, new Date(), state.sections, p, people);
  const line = (text) =>
    `<li><div class="title-field"><div class="marks" aria-hidden="true"><span></span></div><input class="title" aria-label="${L("Task name")}" maxlength="300" autocomplete="off" value="${esc(text)}"></div><button type="button" class="only" aria-label="${tr("Entfernen", "Remove")}"><i data-lucide="x"></i></button></li>`;
  dialog(
    tr("Aufgaben prüfen", "Review tasks"),
    (heard.tasks.length
      ? `<ul class="voice-lines">${heard.tasks.map(line).join("")}</ul>`
      : `<p>${tr("Keine Aufgabe erkannt. Versuch es noch einmal.", "No task heard. Try again.")}</p>`) +
      (heard.transcript
        ? `<details class="voice-transcript"><summary>${tr("Transkript", "Transcript")}</summary><p>${esc(heard.transcript)}</p></details>`
        : ""),
    !heard.tasks.length
      ? null
      : async () => {
          const tasks = lines()
            .filter((x) => x.value.trim())
            .map((input) => ({ input, x: read(input) }));
          for (const { input, x } of tasks) {
            const alarm = x.alarm ? Date.parse(x.alarm) : 0;
            const problem = x.invalid
              ? L("Check date, time or interval")
              : !x.title
                ? L("Enter a task name")
                : alarm && alarm <= Date.now()
                  ? L("Choose a future reminder")
                  : "";
            if (problem) {
              input.focus();
              throw Error(problem);
            }
          }
          const zone = Intl.DateTimeFormat().resolvedOptions().timeZone;
          // A saved line leaves the review, so a failure halfway through
          // offers only the rest again.
          try {
            for (const { input, x } of tasks) {
              await api("save", {
                title: x.title,
                notes: "",
                p: x.project ? x.project.id : p,
                parent: 0,
                section: x.section || "",
                due: x.due || "",
                alarm: x.alarm ? Date.parse(x.alarm) : 0,
                priority: x.priority || 4,
                assigned: x.assigned || 0,
                labels: x.labels || "",
                repeat: x.repeat || "",
                interval: x.interval || 1,
                fromDone: +!!x.fromDone,
                until: x.until || "",
                zone,
              });
              input.closest("li").remove();
            }
          } finally {
            // Only now: the button stays off while the loop still runs.
            update();
          }
        },
  );
  const submit = /** @type {HTMLButtonElement | null} */ (
    modal.querySelector(".primary")
  );
  const update = () => {
    const n = lines().filter((x) => x.value.trim()).length;
    if (!submit) return;
    submit.textContent = count(n);
    submit.disabled = !n;
  };
  for (const input of lines()) {
    const paint = () => paintMarks(input, read(input).marks);
    input.oninput = () => {
      paint();
      update();
    };
    input.onscroll = paint;
    paint();
  }
  for (const button of modal.querySelectorAll(".voice-lines button"))
    button.onclick = () => {
      button.closest("li").remove();
      update();
    };
  update();
}

// Names for the suggested model pairs the server sends along.
const PRESET_NAMES = {
  best: () =>
    tr(
      "Empfohlen: Voxtral + Claude Haiku",
      "Recommended: Voxtral + Claude Haiku",
    ),
  cheap: () => tr("Günstig: Nemotron + MiMo", "Cheapest: Nemotron + MiMo"),
  direct: () =>
    tr("Ein Schritt: MiMo hört selbst zu", "One step: MiMo listens itself"),
};

/** @param {{ api: ApiRequest, dialog: Function, modal: HTMLDialogElement }} app */
export async function voiceSettings({ api, dialog, modal }) {
  /** @type {VoiceSettings} */
  const s = await api("voiceSettings");
  const field = (name, label, value, extra = "") =>
    `<label>${label}<input name="${name}" value="${esc(value)}" autocomplete="off" spellcheck="false" ${extra}></label>`;
  const chosen = s.presets.find(
    (x) => x.transcribe === s.transcribe && x.model === s.model,
  );
  const options = [
    `<option value="">${tr("Eigene Modelle", "Own models")}</option>`,
    ...s.presets.map(
      (x) =>
        `<option value="${x.id}" ${x === chosen ? "selected" : ""}>${esc(PRESET_NAMES[x.id]?.() ?? x.id)}</option>`,
    ),
  ].join("");
  dialog(
    tr("Spracheingabe", "Voice input"),
    `<p>${tr("Pairlist schickt Aufnahmen an einen Sprachdienst mit OpenAI-kompatibler Schnittstelle. Voreingestellt ist OpenRouter, es gehen aber auch OpenAI, Groq oder ein lokales Ollama. Die Einstellung gilt für alle Konten auf diesem Server.", "Pairlist sends recordings to a speech service with an OpenAI-compatible API. OpenRouter is set by default, but OpenAI, Groq or a local Ollama work too. The setting applies to every account on this server.")}</p>
 ${field("url", tr("Basis-URL", "Base URL"), s.url, 'type="url" maxlength="200" placeholder="https://openrouter.ai/api/v1"')}
 ${field("key", tr("API-Schlüssel", "API key"), "", `type="password" maxlength="500" placeholder="${s.keySet ? tr("Gespeichert. Leer lassen, um ihn zu behalten.", "Saved. Leave empty to keep it.") : ""}"`)}
 ${s.keySet ? `<label class="literal"><input type="checkbox" name="clearKey">${tr("Gespeicherten Schlüssel entfernen", "Remove the saved key")}</label>` : ""}
 <label>${tr("Vorschlag für OpenRouter", "Suggestion for OpenRouter")}<select name="preset">${options}</select></label>
 ${field("transcribe", tr("Transkriptionsmodell (optional)", "Transcription model (optional)"), s.transcribe, 'maxlength="200" placeholder="mistralai/voxtral-mini-transcribe-3-0"')}
 <small>${tr("Leer lassen, wenn das Aufgabenmodell Audio selbst versteht.", "Leave empty if the task model understands audio itself.")}</small>
 ${field("model", tr("Aufgabenmodell", "Task model"), s.model, 'maxlength="200" placeholder="anthropic/claude-haiku-5.5"')}`,
    (d) =>
      api("voiceSettings", {
        save: true,
        url: d.url,
        key: d.key,
        clearKey: !!d.clearKey,
        transcribe: d.transcribe,
        model: d.model,
      }),
  );
  const form = modal.querySelector("form");
  const input = (name) =>
    /** @type {HTMLInputElement} */ (form.elements.namedItem(name));
  const preset = /** @type {HTMLSelectElement} */ (
    form.elements.namedItem("preset")
  );
  // A suggestion fills both model fields; typing into one makes them your own.
  preset.onchange = () => {
    const x = s.presets.find((x) => x.id === preset.value);
    if (!x) return;
    input("transcribe").value = x.transcribe;
    input("model").value = x.model;
  };
  for (const name of ["transcribe", "model"])
    input(name).oninput = () => {
      preset.value = "";
    };
}
