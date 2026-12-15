export const days = [
  "sonntag",
  "montag",
  "dienstag",
  "mittwoch",
  "donnerstag",
  "freitag",
  "samstag",
  "sunday",
  "monday",
  "tuesday",
  "wednesday",
  "thursday",
  "friday",
  "saturday",
];
export function parseTask(
  raw,
  projects,
  now = new Date(),
  sections = [],
  selectedProject = 0,
  people = [],
) {
  let text = raw.trim(),
    project,
    unknown,
    repeat = "",
    due = "",
    alarm = "",
    interval = 1,
    section = "",
    priority,
    invalid = false;
  const labels = [];
  // Recognized parts as positions in `raw`. `at` holds where each character
  // still in `text` came from, because every match is cut out of `text`.
  const marks = [];
  const offset = raw.length - raw.trimStart().length;
  const at = Array.from({ length: text.length }, (_, i) => i + offset);
  function cut(start, length, kind) {
    const lead = /\s/.test(text[start]) ? 1 : 0;
    marks.push({
      start: at[start + lead],
      end: at[start + length - 1] + 1,
      kind,
    });
    text = text.slice(0, start) + " " + text.slice(start + length);
    at.splice(start, length, at[start]);
  }
  const pad = (n) => String(n).padStart(2, "0");
  const date = (d) =>
    [d.getFullYear(), pad(d.getMonth() + 1), pad(d.getDate())].join("-");
  const day = new Date(now);
  day.setHours(12, 0, 0, 0);
  function take(pattern, kind = "when") {
    const m = pattern.exec(text);
    if (m) cut(m.index, m[0].length, kind);
    return m;
  }
  function marker(symbol, options) {
    for (const token of text.matchAll(/(?:^|\s)([#/+])([^\s]*)/gu)) {
      if (token[1] !== symbol) continue;
      const start = token.index + token[0].indexOf(symbol);
      const tail = text.slice(start + 1);
      const match = options
        .slice()
        .sort((a, b) => b.name.length - a.name.length)
        .find(
          (x) =>
            tail.slice(0, x.name.length).toLowerCase() ===
              x.name.toLowerCase() &&
            (!tail[x.name.length] || /\s/.test(tail[x.name.length])),
        );
      if (!match) {
        if (symbol === "#") unknown ??= token[2];
        continue;
      }
      cut(start, match.name.length + 1, symbol);
      return match;
    }
  }
  project = marker("#", projects);
  section =
    marker(
      "/",
      sections.filter((x) => x.p === (project?.id ?? selectedProject)),
    )?.name || "";
  const person = marker(
    "+",
    people.filter((x) => x.p === (project?.id ?? selectedProject)),
  );
  for (let m; (m = take(/(?:^|\s)@([\p{L}\p{M}\d_-]+)/u, "@"));)
    labels.push("@" + m[1]);
  priority = Number(take(/(?:^|\s)p([1-4])(?=\s|$)/i, "p")?.[1]) || undefined;
  const bang = /(?:^|\s)(?:jeden|jede|jedes|alle|every)!\s/i.exec(text);
  const fromDone = !!bang;
  if (bang) {
    const end = bang.index + bang[0].length;
    text = text.slice(0, end - 2) + " " + text.slice(end);
    at.splice(end - 2, 1);
  }
  const cycle = take(
    /(?:^|\s)(?:alle|every|jeden)\s+(\d{1,3})\s+(werktage?|tage?|wochen?|monate?|jahre?|weekdays?|days?|weeks?|months?|years?)(?=\s|$)/i,
  );
  const last = take(
    new RegExp(
      "(?:^|\\s)(?:jeden letzten|every last) (" +
        days.join("|") +
        ")(?: im monat| of (?:the |every )?month)?(?=\\s|$)",
      "i",
    ),
  );
  if (cycle) {
    interval = Number(cycle[1]);
    repeat = /^(werktag|weekday)/i.test(cycle[2])
      ? "weekdays"
      : {
          t: "daily",
          d: "daily",
          w: "weekly",
          m: "monthly",
          j: "yearly",
          y: "yearly",
        }[cycle[2][0].toLowerCase()];
    invalid = interval < 1 || interval > 365;
  } else if (last) repeat = "last";
  else {
    const rules = [
      [
        "weekdays",
        /(?:^|\s)(?:jeden werktag|werktags|wochentags|every weekday|weekdays)(?=\s|$)/i,
      ],
      [
        "daily",
        /(?:^|\s)(?:täglich|taeglich|jeden tag|daily|every day)(?=\s|$)/i,
      ],
      [
        "weekly",
        /(?:^|\s)(?:wöchentlich|jede woche|weekly|every week)(?=\s|$)/i,
      ],
      [
        "monthly",
        /(?:^|\s)(?:monatlich|jeden monat|monthly|every month)(?=\s|$)/i,
      ],
      ["yearly", /(?:^|\s)(?:jährlich|jedes jahr|yearly|every year)(?=\s|$)/i],
    ];
    for (const [key, re] of rules)
      if (take(re)) {
        repeat = key;
        break;
      }
  }
  const calendar = take(
    /(?:^|\s)(?:am |on )?(?:(\d{1,2})\.(\d{1,2})\.(\d{4})?|(\d{4})-(\d{2})-(\d{2}))(?=\s|$)/i,
  );
  const rel =
    !calendar &&
    take(
      /(?:^|\s)(heute|morgen|übermorgen|today|tomorrow|day after tomorrow)(?=\s|$)/i,
    );
  const weekday =
    !rel &&
    !calendar &&
    take(
      new RegExp(
        "(?:^|\\s)(?:(jeden|every|am|on)\\s+)?(" +
          days.join("|") +
          ")(?=\\s|$)",
        "i",
      ),
    );
  if (calendar) {
    const d = +(calendar[1] || calendar[6]),
      m = +(calendar[2] || calendar[5]) - 1,
      y = calendar[3] || calendar[4];
    day.setFullYear(y || now.getFullYear(), m, d);
    if (!y && date(day) < date(now)) day.setFullYear(day.getFullYear() + 1);
    invalid ||= day.getMonth() !== m || day.getDate() !== d;
  }
  if (rel)
    day.setDate(
      day.getDate() +
        (["heute", "today"].includes(rel[1].toLowerCase())
          ? 0
          : /^(morgen|tomorrow)$/i.test(rel[1])
            ? 1
            : 2),
    );
  if (weekday) {
    day.setDate(
      day.getDate() +
        (((days.indexOf(weekday[2].toLowerCase()) % 7) - day.getDay() + 7) % 7),
    );
    if (/^(jeden|every)$/i.test(weekday[1])) repeat = "weekly";
  }
  const time =
    take(
      /(?:^|\s)(?:(?:um|at)\s+)?([01]?\d|2[0-3])(?::([0-5]\d)(?:\s*(am|pm|uhr))?|\s*(uhr|am|pm))(?=\s|$)/i,
    ) || take(/(?:^|\s)(?:um|at)\s+([01]?\d|2[0-3])(?=\s|$)/i);
  if (time) {
    let h = Number(time[1]);
    const suffix = (time[3] || time[4] || "").toLowerCase();
    if (suffix === "am" || suffix === "pm") {
      invalid ||= h > 12 || !h;
      h = (h % 12) + (suffix === "pm" ? 12 : 0);
    }
    day.setHours(h, Number(time[2] || 0), 0, 0);
    if (!rel && !calendar && day <= now)
      day.setDate(day.getDate() + (weekday ? 7 : 1));
    alarm = "T" + pad(h) + ":" + pad(day.getMinutes());
  }
  if (last) {
    const start = date(day),
      wd = days.indexOf(last[1].toLowerCase()) % 7;
    do {
      day.setMonth(day.getMonth() + 1, 0);
      day.setDate(day.getDate() - ((day.getDay() - wd + 7) % 7));
      if (date(day) >= start) break;
      day.setMonth(day.getMonth() + 1, 1);
    } while (true);
  }
  if (repeat === "weekdays")
    while ([0, 6].includes(day.getDay())) day.setDate(day.getDate() + 1);
  if (time || rel || repeat || weekday || calendar) due = date(day);
  // "morgen 8uhr" is found as a day and a time, but reads as one thing.
  marks.sort((a, b) => a.start - b.start);
  for (let i = marks.length - 1; i > 0; i--) {
    const [a, b] = [marks[i - 1], marks[i]];
    if (
      a.kind === "when" &&
      b.kind === "when" &&
      !raw.slice(a.end, b.start).trim()
    ) {
      a.end = b.end;
      marks.splice(i, 1);
    }
  }
  return {
    marks,
    title: text.trim().replace(/\s+/g, " "),
    project,
    unknown,
    due,
    alarm: alarm ? due + alarm : "",
    repeat,
    interval,
    fromDone,
    priority,
    assigned: person?.id,
    section,
    labels: [...new Set(labels)].join(" "),
    invalid,
  };
}
