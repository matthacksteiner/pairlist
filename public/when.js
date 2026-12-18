// The date picker of a task and the short lists at its fields.
// app.js says what is chosen and what happens then, this file draws it.
//
// A value is { due, time, repeat, interval, fromDone, until }, with the days as
// "2026-12-17" and the time as "18:30".
import { day as iso, esc, tr } from "./extras.js";
import { parseTask } from "./input.js";
import { combo } from "./keys.js";
import { lang, L } from "./language.js";
import { onChoices, onText, presets, readRule, settle } from "./repeat.js";

const icon = (name) => '<i data-lucide="' + name + '"></i>';
const at = (due) => new Date(due + "T12:00");
const inDays = (days) => {
  const d = new Date();
  d.setDate(d.getDate() + days);
  return iso(d);
};
const nextWeekday = (n) => inDays((n + 7 - new Date().getDay()) % 7 || 7);
const weekdayName = (n, weekday) =>
  new Date(2024, 0, n, 12).toLocaleDateString(lang, { weekday });

// A press on the button of an open popup closes it. Its click must not open it
// again.
let pressed = null;
document.addEventListener(
  "pointerdown",
  (/** @type {Targeted<PointerEvent>} */ e) =>
    (pressed = e.target.closest?.('[aria-expanded="true"]') || null),
  true,
);

const edge = 8;
// Opens an empty popup at `from`, inside `host`: a modal dialog leaves
// everything outside of it inert. Null if the press was meant to close it.
function popup(host, from, className, label) {
  const again = pressed === from;
  pressed = null;
  if (again) return null;
  const el = document.createElement("div");
  el.className = className;
  el.popover = "auto";
  el.ariaLabel = label;
  host.append(el);
  // Below the button, above it, or as close as it gets. Phones show a sheet
  // instead, see when.css.
  function place() {
    const box = from.getBoundingClientRect(),
      { offsetWidth: w, offsetHeight: h } = el,
      y =
        box.bottom + 4 + h <= innerHeight - edge
          ? box.bottom + 4
          : box.top - 4 - h >= edge
            ? box.top - 4 - h
            : innerHeight - edge - h;
    const x = Math.min(box.left, innerWidth - edge - w);
    el.style.setProperty("--x", Math.max(edge, x) + "px");
    el.style.setProperty("--y", Math.max(edge, y) + "px");
  }
  const resized = new ResizeObserver(place);
  el.addEventListener("toggle", (e) => {
    // The event of a popup inside arrives here too.
    if (e.target !== el || e.newState !== "closed") return;
    resized.disconnect();
    window.removeEventListener("resize", place);
    from.ariaExpanded = "false";
    el.remove();
  });
  el.addEventListener("keydown", (e) => {
    // The shortcuts of the page and the dialog behind rest meanwhile.
    e.stopPropagation();
    if (e.key !== "Escape" || e.isComposing) return;
    e.preventDefault();
    el.hidePopover();
    // The browser only does this for the outer popup.
    from.focus();
  });
  el.showPopover();
  from.ariaExpanded = "true";
  resized.observe(el);
  window.addEventListener("resize", place);
  place();
  return el;
}

// One choice out of a few: { name, detail, icon, tone, on, run }.
export function openList(host, from, label, items) {
  const el = popup(host, from, "when-list", label);
  if (!el) return;
  el.role = "menu";
  el.innerHTML = items
    .map(
      (x, i) =>
        `<button type="button" role="menuitemradio" aria-checked="${!!x.on}" tabindex="-1" data-item="${i}" class="${x.tone || ""}">${x.icon ? icon(x.icon) : ""}<span>${esc(x.name)} <small>${esc(x.detail)}</small></span>${x.on ? icon("check") : ""}</button>`,
    )
    .join("");
  lucide.createIcons();
  const buttons = /** @type {HTMLElement[]} */ ([...el.children]);
  el.onclick = (/** @type {Targeted<PointerEvent>} */ e) => {
    const button = e.target.closest("button");
    if (!button) return;
    el.hidePopover();
    items[button.dataset.item].run();
  };
  el.addEventListener("keydown", (e) => {
    const i = buttons.indexOf(
        /** @type {HTMLElement} */ (document.activeElement),
      ),
      to = {
        ArrowDown: i + 1,
        ArrowUp: i < 0 ? -1 : i - 1,
        Home: 0,
        End: -1,
      }[e.key];
    if (e.key === "Tab") {
      el.hidePopover();
      from.focus();
    } else if (to === undefined) return;
    else buttons.at(to % buttons.length).focus();
    e.preventDefault();
  });
  (buttons.find((x) => x.ariaChecked === "true") || buttons[0]).focus();
}

// `text` puts a value in words. `apply` gets every change. `done` follows the
// choice of a day, which closes the picker.
export function openWhen(host, from, value, { repeats, text, apply, done }) {
  const el = popup(host, from, "when", L("Date"));
  if (!el) return;
  el.role = "dialog";
  const today = iso(new Date()),
    weekend = [0, 6].includes(new Date().getDay())
      ? tr("Nächstes Wochenende", "Next weekend")
      : tr("Dieses Wochenende", "This weekend"),
    days = [
      ["today", "calendar", L("Today"), today],
      ["tomorrow", "sun", L("Tomorrow"), inDays(1)],
      ["weekend", "sofa", weekend, nextWeekday(6)],
      ["next", "calendar-days", L("Next week"), nextWeekday(1)],
      ["", "ban", L("No date"), ""],
    ],
    hint = repeats
      ? tr("z. B. jeden Montag 8 Uhr", "e.g. every Monday 8am")
      : tr("z. B. morgen 8 Uhr", "e.g. tomorrow 8am");
  el.innerHTML = `<div class="pick">
 <input class="say" aria-label="${tr("Datum eintippen", "Type a date")}" placeholder="${hint}" maxlength="100" autocomplete="off" enterkeyhint="done">
 <button type="button" class="said" hidden>${icon("check")}<span role="status"></span></button>
 <div class="days">${days
   .map(
     ([tone, i, name, due]) =>
       `<button type="button" data-day="${due}" class="${tone}">${icon(i)}<span>${name}</span><small>${due && at(due).toLocaleDateString(lang, { weekday: "short" }).replace(".", "")}</small></button>`,
   )
   .join("")}</div>
 <div class="month"><header><strong aria-live="polite"></strong><button type="button" data-month="-1" aria-label="${tr("Voriger Monat", "Previous month")}">${icon("chevron-right")}</button><button type="button" data-month="1" aria-label="${tr("Nächster Monat", "Next month")}">${icon("chevron-right")}</button></header>
 <div class="names" aria-hidden="true">${[1, 2, 3, 4, 5, 6, 7].map((n) => "<small>" + weekdayName(n, "short").replace(".", "").slice(0, 2) + "</small>").join("")}</div>
 <div class="grid"></div></div>
 <div class="line">${icon("alarm-clock")}<label>${tr("Uhrzeit", "Time")}<input type="time"></label><button type="button" class="no-time" aria-label="${tr("Uhrzeit entfernen", "Remove time")}">${icon("x")}</button></div>
 ${repeats ? `<button type="button" class="line again" aria-haspopup="menu" aria-expanded="false">${icon("repeat")}<span></span>${icon("chevron-right")}</button>` : ""}
 </div>`;
  const $ = (selector) => el.querySelector(selector),
    pick = $(".pick"),
    say = $(".say"),
    said = $(".said"),
    time = $("[type=time]"),
    again = $(".again");
  // The day the arrow keys stand on. Its month is the one shown.
  let spot = value.due || today,
    typed = null;

  function draw() {
    const shown = at(spot),
      year = shown.getFullYear(),
      month = shown.getMonth(),
      first = 1 - ((new Date(year, month, 1, 12).getDay() + 6) % 7);
    $(".month strong").textContent = shown.toLocaleDateString(lang, {
      month: "long",
      year: "numeric",
    });
    // Always six weeks, so nothing below moves from month to month.
    $(".grid").innerHTML = Array.from({ length: 42 }, (_, i) => {
      const d = new Date(year, month, first + i, 12),
        key = iso(d);
      if (d.getMonth() !== month) return "<span></span>";
      return `<button type="button" data-day="${key}" tabindex="${key === spot ? 0 : -1}" aria-pressed="${key === value.due}" ${key === today ? 'aria-current="date"' : ""} class="${key < today ? "past" : ""}" aria-label="${d.toLocaleDateString(lang, { dateStyle: "full" })}">${d.getDate()}</button>`;
    }).join("");
    for (const button of $(".days").children)
      if (button.dataset.day)
        button.ariaPressed = button.dataset.day === value.due;
      else button.hidden = !value.due;
    if (document.activeElement !== time) time.value = value.time;
    $(".no-time").hidden = !value.time;
    if (!repeats) return;
    again.classList.toggle("set", !!value.repeat);
    again.querySelector("span").textContent = value.repeat
      ? text({ ...value, due: "", time: "" })
      : L("Repeat");
  }
  function change(next) {
    value = { ...value, ...next };
    // Without a day there is nothing to repeat.
    if (!value.due)
      value = {
        due: "",
        time: "",
        repeat: "",
        interval: 1,
        fromDone: 0,
        until: "",
      };
    spot = value.due || today;
    apply(value);
    draw();
  }
  function choose(next) {
    change(next);
    el.hidePopover();
    done();
  }
  const move = (months) => {
    const d = at(spot),
      to = new Date(d.getFullYear(), d.getMonth() + months, 1, 12),
      last = new Date(to.getFullYear(), to.getMonth() + 1, 0).getDate();
    to.setDate(Math.min(d.getDate(), last));
    spot = iso(to);
    draw();
  };
  const step = (days) => {
    const d = at(spot);
    d.setDate(d.getDate() + days);
    spot = iso(d);
    draw();
  };

  // What the text means, or null as long as a part of it is unclear.
  function read() {
    const t = parseTask(say.value, []);
    if (t.invalid || t.title || t.marks.some((m) => m.kind !== "when"))
      return null;
    if (t.noDate) return { due: "" };
    if (!t.due || (t.repeat && !repeats)) return null;
    return {
      due: t.due,
      time: t.alarm.slice(11) || value.time,
      ...(t.repeat && {
        repeat: t.repeat,
        interval: t.interval,
        fromDone: +t.fromDone,
        until: t.until,
      }),
    };
  }
  say.oninput = () => {
    typed = say.value.trim() ? read() : null;
    said.hidden = !say.value.trim();
    said.disabled = !typed;
    said.querySelector("span").textContent = !typed
      ? tr("Nicht erkannt", "Not recognized")
      : typed.due
        ? text({ ...value, ...typed })
        : L("No date");
  };
  say.onkeydown = (e) => {
    if (e.key !== "Enter" || e.isComposing) return;
    e.preventDefault();
    if (typed) choose(typed);
  };
  said.onclick = () => choose(typed);

  pick.onclick = (e) => {
    const button = e.target.closest("button");
    if (button?.dataset.day !== undefined) choose({ due: button.dataset.day });
    else if (button?.dataset.month) move(+button.dataset.month);
  };
  $(".grid").onkeydown = (e) => {
    const press = combo(e),
      by = { ArrowLeft: -1, ArrowRight: 1, ArrowUp: -7, ArrowDown: 7 }[press],
      months = { PageUp: -1, PageDown: 1 }[press];
    if (!by && !months) return;
    e.preventDefault();
    by ? step(by) : move(months);
    $(".grid [tabindex='0']").focus();
  };
  time.onchange = () => {
    if (time.value || value.time)
      change({ time: time.value, due: value.due || today });
  };
  time.onkeydown = (e) => {
    if (e.key !== "Enter") return;
    e.preventDefault();
    time.onchange();
    el.hidePopover();
    done();
  };
  $(".no-time").onclick = () => {
    change({ time: "" });
    time.value = "";
    time.focus();
  };

  if (repeats)
    again.onclick = () => {
      const due = value.due || today,
        simple =
          value.interval === 1 && !value.fromDone && !value.until
            ? value.repeat
            : "-",
        offers = presets(due, lang),
        set = (repeat) => () => {
          change({
            interval: 1,
            fromDone: 0,
            until: "",
            ...(repeat ? settle(readRule(repeat, 1, due), due) : { repeat }),
          });
          again.focus();
        };
      openList(el, again, L("Repeat"), [
        { name: tr("Keine", "Never"), on: !value.repeat, run: set("") },
        ...offers.map((x) => ({
          ...x,
          on: simple === x.repeat,
          run: set(x.repeat),
        })),
        {
          name: tr("Benutzerdefiniert …", "Custom…"),
          on: value.repeat && !offers.some((x) => x.repeat === simple),
          run: custom,
        },
      ]);
    };

  // Takes the place of the picker until it is saved or left.
  function custom() {
    const due = value.due || today,
      rule = readRule(value.repeat || "weekly", value.interval, due),
      radio = (name, v, label, on) =>
        `<label><input type="radio" name="${name}" value="${v}" ${on ? "checked" : ""}>${label}</label>`,
      unitNames = {
        hour: tr("Stunde Stunden", "hour hours"),
        day: tr("Tag Tage", "day days"),
        weekday: tr("Werktag Werktage", "weekday weekdays"),
        week: tr("Woche Wochen", "week weeks"),
        month: tr("Monat Monate", "month months"),
        year: tr("Jahr Jahre", "year years"),
      },
      form = document.createElement("form");
    form.className = "custom";
    form.innerHTML = `<h3>${tr("Eigene Wiederholung", "Custom repeat")}</h3>
 <fieldset><legend>${tr("Basiert auf", "Based on")}</legend>${radio("from", 0, tr("Fälligkeit", "Due date"), !value.fromDone) + radio("from", 1, tr("Erledigung", "Completion"), value.fromDone)}</fieldset>
 <fieldset class="every"><legend>${L("Every")}</legend><input type="number" name="interval" min="1" max="365" required aria-label="${L("Interval")}" value="${value.interval}"><select name="unit" aria-label="${tr("Einheit", "Unit")}">${Object.keys(
   unitNames,
 )
   .map((x) => `<option value="${x}" ${x === rule.unit ? "selected" : ""}>`)
   .join("")}</select></fieldset>
 <fieldset class="on"><legend>${tr("Am", "On")}</legend><div></div></fieldset>
 <fieldset><legend>${tr("Endet", "Ends")}</legend>${radio("ends", 0, tr("Nie", "Never"), !value.until)}<div class="end">${radio("ends", 1, tr("Am Datum", "On date"), value.until)}<input type="date" name="until" aria-label="${tr("Enddatum", "End date")}" min="${due}" value="${value.until}"></div></fieldset>
 <footer><button type="button">${tr("Abbrechen", "Cancel")}</button><button class="primary">${L("Save")}</button></footer>`;
    /** @type {HTMLFormControlsCollection & { interval: HTMLInputElement, unit: HTMLSelectElement, until: HTMLInputElement, ends: RadioNodeList, from: RadioNodeList, on?: { value: string } }} */
    const f = /** @type {any} */ (form.elements),
      on = form.querySelector(".on");
    function names() {
      for (const option of f.unit.options)
        option.textContent =
          unitNames[option.value].split(" ")[+f.interval.value === 1 ? 0 : 1];
    }
    function fields() {
      const unit = f.unit.value,
        rules =
          unit === "month" || unit === "year"
            ? onChoices(unit, due, unit === rule.unit ? rule.on : unit + "ly")
            : [],
        days = unit === rule.unit ? rule.days : readRule("weekly", 1, due).days;
      on.hidden = unit !== "week" && rules.length < 2;
      on.dataset.unit = unit;
      on.querySelector("div").innerHTML =
        unit === "week"
          ? [1, 2, 3, 4, 5, 6, 7]
              .map(
                (n) =>
                  `<label><input type="checkbox" name="days" value="${n}" aria-label="${weekdayName(n, "long")}" ${days.includes(n) ? "checked" : ""}>${weekdayName(n, "short").replace(".", "")}</label>`,
              )
              .join("")
          : rules
              .map((x) =>
                radio(
                  "on",
                  x,
                  // The heading already says "on".
                  onText(x, due, lang).replace(/^(am|on the) /, ""),
                  x === (unit === rule.unit ? rule.on : rules[0]),
                ),
              )
              .join("");
    }
    function leave() {
      form.remove();
      pick.hidden = false;
      again.focus();
    }
    names();
    fields();
    f.interval.oninput = names;
    f.unit.onchange = fields;
    f.until.oninput = () => (f.ends.value = f.until.value ? "1" : "0");
    form.onchange = () => {
      f.until.required = f.ends.value === "1";
      f.until.setCustomValidity("");
      for (const x of form.querySelectorAll(
        /** @type {"input"} */ ("[name=days]"),
      ))
        x.setCustomValidity("");
    };
    form.querySelector("footer button").onclick = leave;
    form.onkeydown = (e) => {
      if (e.key !== "Escape" || e.isComposing) return;
      e.preventDefault();
      e.stopPropagation();
      leave();
    };
    form.onsubmit = (e) => {
      e.preventDefault();
      const days = [
        ...form.querySelectorAll(
          /** @type {"input"} */ ("[name=days]:checked"),
        ),
      ].map((x) => +x.value);
      if (f.unit.value === "week" && !days.length) {
        const first = form.querySelector(
          /** @type {"input"} */ ("[name=days]"),
        );
        first.setCustomValidity(tr("Wochentag wählen", "Choose a weekday"));
        return first.reportValidity();
      }
      const interval = +f.interval.value,
        next = settle(
          {
            unit: f.unit.value,
            interval,
            days,
            on: f.on?.value || f.unit.value + "ly",
          },
          due,
        ),
        until = f.ends.value === "1" ? f.until.value : "";
      if (until && until < next.due) {
        f.until.setCustomValidity(
          tr("Liegt vor dem ersten Termin", "Is before the first date"),
        );
        return f.until.reportValidity();
      }
      change({ ...next, interval, fromDone: +f.from.value, until });
      leave();
    };
    pick.hidden = true;
    el.append(form);
    form.querySelector(":checked").focus();
  }

  draw();
  lucide.createIcons();
  // With a finger the field would open the keyboard over the calendar.
  (matchMedia("(pointer: fine)").matches
    ? say
    : $(".grid [tabindex='0']")
  ).focus();
}
