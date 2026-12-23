// Voice input: record, let the server find the tasks, review them as
// quick-input lines and add them all.
import { esc, projectPeople, isShared } from "./extras.js";
import { parseTask } from "./input.js";
import { lang, L, plural } from "./language.js";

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
const count = (n) => plural(n, "Add 1 task", "Add {n} tasks");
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
 *   reveal: (id: number) => void, paintMarks: Function, state: State, p: number }} app
 */
export async function speak({
  api,
  listen,
  dialog,
  modal,
  message,
  reveal,
  paintMarks,
  state,
  p,
}) {
  const title = L("Speak tasks");
  // A second click while the browser still asks for the microphone starts nothing.
  if (asking) return;
  let stream;
  asking = true;
  try {
    stream = await navigator.mediaDevices.getUserMedia({ audio: true });
  } catch {
    return message(L("Pairlist may not use the microphone."));
  } finally {
    asking = false;
  }
  const [type, format] = FORMATS.find(([x]) =>
    MediaRecorder.isTypeSupported(x),
  ) ?? ["", "webm"];
  const release = () => stream.getTracks().forEach((x) => x.stop());
  let recorder;
  try {
    recorder = new MediaRecorder(stream, {
      ...(type && { mimeType: type }),
      audioBitsPerSecond: 32000,
    });
    recorder.start();
  } catch (e) {
    // Without a recorder nothing else would turn the microphone off.
    release();
    throw e;
  }
  const chunks = [];
  recorder.ondataavailable = (e) => chunks.push(e.data);
  let session = {};
  dialog(
    title,
    `<div class="voice-recording"><span class="voice-dot" aria-hidden="true"></span><output>0:00</output></div>
 <p class="voice-hint">${L("Just speak, for example: “Call the dentist tomorrow at 9, pay the rent on Friday and buy milk.”")}</p>`,
    null,
    `<button type="button" class="primary voice-stop"><i data-lucide="square"></i>${L("Done")}</button>`,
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
    modal.querySelector(".voice-hint").textContent = L("Finding the tasks …");
    modal.querySelector(".voice-stop").remove();
    try {
      const audio = await encode(new Blob(chunks, { type: recorder.mimeType }));
      const heard = await listen({
        audio,
        format,
        now: local(new Date()),
        lang,
        p,
      });
      if (session !== current) return;
      session = null;
      review({ api, dialog, modal, reveal, paintMarks, state, p }, heard);
    } catch (e) {
      if (session !== current) return;
      session = null;
      modal.close();
      message(L(e.message));
    }
  };
  const stop = /** @type {HTMLButtonElement} */ (
    modal.querySelector(".voice-stop")
  );
  stop.onclick = () => recorder.stop();
  // Enter stops the recording. The dialog may have been open already, so autofocus would not apply.
  stop.focus();
}

/**
 * @param {Omit<Parameters<typeof speak>[0], "message" | "listen">} app
 * @param {VoiceResult} heard
 */
function review({ api, dialog, modal, reveal, paintMarks, state, p }, heard) {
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
    `<li><div class="title-field"><div class="marks" aria-hidden="true"><span></span></div><input class="title" aria-label="${L("Task name")}" maxlength="300" autocomplete="off" value="${esc(text)}"></div><button type="button" class="only" aria-label="${L("Remove")}"><i data-lucide="x"></i></button></li>`;
  dialog(
    L("Review tasks"),
    (heard.tasks.length
      ? `<ul class="voice-lines">${heard.tasks.map(line).join("")}</ul>`
      : `<p>${L("No task heard. Try again.")}</p>`) +
      (heard.transcript
        ? `<details class="voice-transcript"><summary>${L("Transcript")}</summary><p>${esc(heard.transcript)}</p></details>`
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
          let last = 0;
          // A saved line leaves the review, so a failure halfway through
          // offers only the rest again.
          try {
            for (const { input, x } of tasks) {
              const { id } = await api("save", {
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
              last = id;
              input.closest("li").remove();
            }
          } finally {
            // Only now: the button stays off while the loop still runs.
            update();
          }
          return () => reveal(last);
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

// Names for the suggested model pairs the server sends along: the choice and the models behind it.
const PRESET_NAMES = {
  best: () => [L("Recommended"), "Voxtral + Claude Haiku"],
  cheap: () => [L("Cheapest"), "Nemotron + MiMo"],
  direct: () => [L("One step"), L("MiMo listens itself")],
};

// The suggestions are OpenRouter's model ids, so they are offered only for its address.
/** @param {string} url */
export function isOpenRouter(url) {
  try {
    const host = new URL(url.trim()).hostname.toLowerCase();
    return host === "openrouter.ai" || host.endsWith(".openrouter.ai");
  } catch {
    return false;
  }
}

/** @param {{ api: ApiRequest, dialog: Function, modal: HTMLDialogElement }} app */
export async function voiceSettings({ api, dialog, modal }) {
  /** @type {VoiceSettings} */
  const s = await api("voiceSettings");
  // A saved key is kept, replaced by a new one, or removed on save.
  /** @type {"keep" | "replace" | "remove"} */
  let keyMode = s.keySet ? "keep" : "replace";
  const field = (name, label, value, extra = "") =>
    `<label>${label}<input name="${name}" value="${esc(value)}" autocomplete="off" spellcheck="false" ${extra}></label>`;
  const chosen = s.presets.find(
    (x) => x.transcribe === s.transcribe && x.model === s.model,
  );
  /** @param {string} value @param {string[]} names @param {boolean} checked */
  const choice = (value, [name, detail], checked) =>
    `<label><input type="radio" name="preset" value="${esc(value)}" ${checked ? "checked" : ""}><span>${esc(name)}<small>${esc(detail)}</small></span></label>`;
  const choices = [
    ...s.presets.map((x) =>
      choice(x.id, PRESET_NAMES[x.id]?.() ?? [x.id, ""], x === chosen),
    ),
    choice("", [L("Own models"), L("Enter the model ids yourself")], !chosen),
  ].join("");
  dialog(
    L("Voice input"),
    `<p>${L("Pairlist sends recordings to a speech service with an OpenAI-compatible API. OpenRouter is set by default, but OpenAI, Groq or a local Ollama work too. The setting applies to every account on this server.")}</p>
 ${field("url", L("Base URL"), s.url, 'type="url" maxlength="200" placeholder="https://openrouter.ai/api/v1"')}
 ${
   s.keySet
     ? `<fieldset class="voice-key"><legend>${L("API key")}</legend>
 <div class="voice-key-saved"><span><i data-lucide="key-round"></i><i data-lucide="trash-2"></i><span></span></span><div><button type="button" data-key="replace"></button><button type="button" data-key="remove">${L("Remove")}</button></div></div>
 <div class="voice-key-new"><input name="key" type="password" maxlength="500" autocomplete="off" spellcheck="false" aria-label="${L("New API key")}" placeholder="${L("New API key")}"><button type="button" class="only" data-key="keep" aria-label="${L("Keep the saved key")}" title="${L("Keep the saved key")}"><i data-lucide="x"></i></button></div>
 </fieldset>`
     : field("key", L("API key"), "", 'type="password" maxlength="500"')
 }
 <fieldset class="voice-models"><legend>${L("Models")}</legend>${choices}</fieldset>
 <div class="voice-own">
 ${field("transcribe", L("Transcription model (optional)"), s.transcribe, 'maxlength="200" placeholder="mistralai/voxtral-mini-transcribe-3-0"')}
 <small>${L("Leave empty if the task model understands audio itself.")}</small>
 ${field("model", L("Task model"), s.model, 'maxlength="200" placeholder="anthropic/claude-haiku-5.5"')}
 </div>`,
    (d) => {
      // A suggestion counts only where it is shown; otherwise the fields say what is used.
      const x = isOpenRouter(d.url)
        ? s.presets.find((x) => x.id === d.preset)
        : undefined;
      return api("voiceSettings", {
        save: true,
        url: d.url,
        key: keyMode === "replace" ? d.key : "",
        clearKey: keyMode === "remove",
        transcribe: x ? x.transcribe : d.transcribe,
        model: x ? x.model : d.model,
      });
    },
  );
  const form = modal.querySelector("form");
  const input = (name) =>
    /** @type {HTMLInputElement} */ (form.elements.namedItem(name));
  const models = /** @type {HTMLFieldSetElement} */ (
    form.querySelector(".voice-models")
  );
  const own = /** @type {HTMLElement} */ (form.querySelector(".voice-own"));
  const picked = () =>
    /** @type {HTMLInputElement | null} */ (models.querySelector(":checked"))
      ?.value;
  // The model fields show for own models, and always when the suggestions do not apply to the address.
  const sync = () => {
    const suggested = isOpenRouter(input("url").value) && s.presets.length > 0;
    models.hidden = !suggested;
    own.hidden = suggested && !!picked();
  };
  // Choosing a suggestion fills both fields, so own models start from it.
  models.onchange = () => {
    const x = s.presets.find((x) => x.id === picked());
    if (x) {
      input("transcribe").value = x.transcribe;
      input("model").value = x.model;
    }
    sync();
  };
  // Typing makes them own models, also while the suggestions are hidden for another address.
  for (const name of ["transcribe", "model"])
    input(name).oninput = () => {
      /** @type {HTMLInputElement} */ (
        models.querySelector('[value=""]')
      ).checked = true;
    };
  input("url").addEventListener("input", sync);
  sync();
  const box = /** @type {HTMLFieldSetElement | null} */ (
    form.querySelector(".voice-key")
  );
  if (!box) return;
  const saved = /** @type {HTMLElement} */ (
    box.querySelector(".voice-key-saved")
  );
  const fresh = /** @type {HTMLElement} */ (
    box.querySelector(".voice-key-new")
  );
  const status = /** @type {HTMLElement} */ (saved.querySelector("span span"));
  const replace = /** @type {HTMLButtonElement} */ (
    saved.querySelector('[data-key="replace"]')
  );
  const remove = /** @type {HTMLButtonElement} */ (
    saved.querySelector('[data-key="remove"]')
  );
  // The server drops the saved key when the address moves to another service.
  const paintKey = () => {
    const moved = keyMode === "keep" && !sameService(s.url, input("url").value);
    const gone = keyMode === "remove" || moved;
    saved.hidden = keyMode === "replace";
    fresh.hidden = keyMode !== "replace";
    saved.classList.toggle("gone", gone);
    status.textContent = moved
      ? L("Removed with the new address")
      : gone
        ? L("Removed when you save")
        : L("Saved");
    replace.textContent =
      keyMode === "remove" ? L("Undo") : moved ? L("New key") : L("Replace");
    remove.hidden = gone;
  };
  box.onclick = (e) => {
    const button = /** @type {HTMLElement} */ (e.target).closest("[data-key]");
    if (!button) return;
    const asked = /** @type {HTMLElement} */ (button).dataset.key;
    const back = keyMode === "remove" && asked === "replace";
    keyMode = back ? "keep" : /** @type {typeof keyMode} */ (asked);
    if (keyMode !== "replace") input("key").value = "";
    paintKey();
    (keyMode === "replace" ? input("key") : replace).focus();
  };
  input("url").addEventListener("input", paintKey);
  paintKey();
}

// Whether two addresses reach the same service, as the server decides whether a saved key stays.
/** @param {string} before @param {string} after */
export function sameService(before, after) {
  try {
    return new URL(before).origin === new URL(after.trim()).origin;
  } catch {
    // An unreadable address is refused on save; an empty one drops the key.
    return !!after.trim();
  }
}
