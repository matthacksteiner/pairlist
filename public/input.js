// Reads dates, times and repetitions in German and English from a task title.
// mobile/shared/.../Parse.kt is a port of this file. Both are checked against
// phrases.txt, so a new phrase goes there first.

// ---- Repetition rules
//
// A rule is one of the plain words below, or a unit with the days it falls on:
//   weekly:1,3        Monday and Wednesday
//   monthly:15,-1     the 15th and the last day
//   monthly:3#1,-1#w  the third Monday and the last working day
//   yearly:5/3#1      the third Monday of May
const MONTHDAY =
  "(?:-1|[1-9]|[12]\\d|3[01]|(?:-1|[1-4])#[1-7]|(?:-1|1?[1-9]|10|2[0-3])#w)";
const MONTH_NUMBER = "(?:[1-9]|1[0-2])";
const list = (item) => item + "(?:," + item + ")*";
export const validRule = new RegExp(
  "^(?:|hourly|daily|weekdays|weekly|monthly|yearly|last" +
    `|weekly:${list("[1-7]")}|monthly:${list(MONTHDAY)}` +
    `|yearly:${list(MONTH_NUMBER + "/" + MONTHDAY)})$`,
);

const isoDay = (y, m, d) => new Date(Date.UTC(y, m - 1, d)).getUTCDay() || 7;
const monthLength = (y, m) => new Date(Date.UTC(y, m, 0)).getUTCDate();
function workdays(y, m, until) {
  let count = 0;
  for (let d = 1; d <= until; d++) if (isoDay(y, m, d) < 6) count++;
  return count;
}
function fitsMonth(item, y, m, d) {
  const [n, kind] = item.split("#"),
    length = monthLength(y, m),
    last = n === "-1";
  // A month without a 31st uses its last day.
  if (!kind) return d === (last ? length : Math.min(+n, length));
  if (kind === "w") {
    if (isoDay(y, m, d) > 5) return false;
    const all = workdays(y, m, length);
    return workdays(y, m, d) === (last ? all : Math.min(+n, all));
  }
  if (isoDay(y, m, d) !== +kind) return false;
  return last ? d + 7 > length : Math.ceil(d / 7) === +n;
}
// Whether a rule with named days falls on this date.
export function fits(rule, y, m, d) {
  const [unit, on] = rule.split(":");
  return on.split(",").some((item) => {
    if (unit === "weekly") return isoDay(y, m, d) === +item;
    if (unit === "monthly") return fitsMonth(item, y, m, d);
    const [month, day] = item.split("/");
    return +month === m && fitsMonth(day, y, m, d);
  });
}

// The named days of a rule in words.
export function ruleText(rule, lang) {
  const de = lang === "de",
    [unit, on] = rule.split(":");
  // 2024-01-01 was a Monday.
  const weekday = (n, style) =>
    new Date(2024, 0, n, 12).toLocaleDateString(lang, { weekday: style });
  const nth = (n) => {
    if (de) return n + ".";
    const end = n > 3 && n < 21 ? "th" : { 1: "st", 2: "nd", 3: "rd" }[n % 10];
    return n + (end || "th");
  };
  const monthday = (item) => {
    const [n, kind] = item.split("#");
    const noun = !kind
      ? de
        ? "Tag"
        : "day"
      : kind === "w"
        ? de
          ? "Werktag"
          : "weekday"
        : weekday(+kind, "long");
    if (n === "-1") return (de ? "letzter " : "last ") + noun;
    return nth(+n) + (kind ? " " + noun : "");
  };
  return on
    .split(",")
    .map((item) => {
      if (unit === "weekly") return weekday(+item, "short").replace(".", "");
      if (unit === "monthly") return monthday(item);
      const [month, day] = item.split("/");
      const name = new Date(2024, month - 1, 1, 12).toLocaleDateString(lang, {
        month: "long",
      });
      const plain = /^\d+$/.test(day);
      return monthday(day) + (de ? (plain ? " " : " im ") : " of ") + name;
    })
    .join(", ");
}

// ---- Vocabulary

const WEEKDAY =
  "(?:(?:montag|dienstag|mittwoch|donnerstag|freitag|samstag|sonnabend|sonntag|" +
  "monday|tuesday|wednesday|thursday|friday|saturday|sunday)(?:['’]?s)?|" +
  "(?:mon?|di|mi|do|fri?|sat?|so|tues?|wed|thu|thurs?|sun)\\.?)";
const FULL_MONTH =
  "(?:januar|january|jänner|februar|february|märz|maerz|march|april|mai|may|juni|june|" +
  "juli|july|august|september|oktober|october|november|dezember|december)";
const MONTH = `(?:${FULL_MONTH}|(?:jan|jän|febr?|mär|mar|mrz|apr|jun|jul|aug|sept?|okt|oct|nov|dez|dec)\\.?)`;
const YEAR = "(?:19|20|21)\\d\\d";
const COUNT =
  "(?:\\d{1,4}|ein(?:e[mnrs]?)?|zwei|drei|vierzehn|vier|fünf|sechs|sieben|acht|neun|zehn|elf|zwölf|" +
  "an?|one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve)";
const ORDINAL_WORD =
  "(?:(?:erste|zweite|dritte|vierte|fünfte|sechste|siebte|achte|neunte|zehnte|elfte|zwölfte)[mnrs]?|" +
  "(?:twenty[- ]|thirty[- ])?(?:first|second|third|fourth|fifth|sixth|seventh|eighth|ninth)|" +
  "tenth|eleventh|twelfth|thirteenth|fourteenth|fifteenth|sixteenth|seventeenth|eighteenth|" +
  "nineteenth|twentieth|thirtieth)";
const TEEN = "(?:thir|four|fif|six|seven|eigh|nine)teen";
const ORDINAL = `(?:\\d{1,2}(?:\\.|st|nd|rd|th)|${ORDINAL_WORD})`;
const DAY_NUMBER = `(?:${ORDINAL}|${TEEN}|\\d{1,2})`;
const LAST = "(?:letzte[mnrs]?|last)";
const NEXT = "(?:nächste[mnrs]?|folgende[mnrs]?|next)";
const WORKDAY =
  "(?:werktag(?:e[ns]?|s)?|work\\s?days?|week\\s?days?|(?:business|biz)\\s+days?)";
const DAY = "(?:tag(?:e[ns]?|s)?|days?)";
const THIS_MONTH = "(?:monats?|month)";
const UNIT =
  `(?:min(?:uten?|utes?|s)?\\.?|stunden?|std\\.?|hours?|hrs?|${DAY}|${WORKDAY}|wochen?|weeks?|wks?|` +
  "monat(?:e[ns]?|s)?|months?|jahr(?:e[ns]?|s)?|years?|(?:quartal|vierteljahr)(?:e[ns]?|s)?|quarters?)";
const EVERY =
  "(?:(?:(?:repeats?|wiederholen|an|on)\\s+)?(?:jede[mnrs]?|alle|immer(?:\\s+am)?|every|each|evr?)|repeats?)";
const AND =
  "(?:\\s*,\\s*(?:(?:und|and)\\s+)?|\\s*[&+]\\s*|\\s+(?:und|and)\\s+)";
const PART =
  "(?:morgens|früh|vormittags?|mittags?|nachmittags?|abends?|nachts?|vorm\\.|nachm\\.|" +
  "morning|early|noon|midday|afternoon|evening|night)";
const START = "(?:^|\\s)";
const END = "[,;.]?(?=\\s|$)";
const rx = (pattern) => new RegExp(pattern, "i");
// Finds every place, not only the first.
const all = (pattern) => new RegExp(pattern, "gi");
const several = (item) => `${item}(?:${AND}${item})*`;

const numbers = [
  ["thirteen", 13],
  ["fourteen", 14],
  ["fifteen", 15],
  ["sixteen", 16],
  ["seventeen", 17],
  ["eighteen", 18],
  ["nineteen", 19],
  ["twentieth", 20],
  ["thirtieth", 30],
  ["vierzehn", 14],
  ["zwölf", 12],
  ["twel", 12],
  ["elf", 11],
  ["eleven", 11],
  ["zehn", 10],
  ["ten", 10],
  ["neun", 9],
  ["nin", 9],
  ["acht", 8],
  ["eight", 8],
  ["sieb", 7],
  ["seven", 7],
  ["sech", 6],
  ["six", 6],
  ["fünf", 5],
  ["fif", 5],
  ["five", 5],
  ["vier", 4],
  ["four", 4],
  ["dri", 3],
  ["drei", 3],
  ["thi", 3],
  ["three", 3],
  ["zwei", 2],
  ["two", 2],
  ["second", 2],
];
function number(word) {
  const digits = /^\d+/.exec(word);
  if (digits) return +digits[0];
  const w = word.toLowerCase();
  if (/^(?:twenty|thirty)/.test(w))
    return (w[1] === "w" ? 20 : 30) + number(w.slice(7));
  return numbers.find(([start]) => w.startsWith(start))?.[1] ?? 1;
}
const weekdayStarts = ["mo", "di", "mi", "do", "fr", "sa", "so"];
const weekdayStartsEn = ["mo", "tu", "we", "th", "fr", "sa", "su"];
function weekday(word) {
  const w = word.toLowerCase(),
    start = w.slice(0, 2);
  if (w.startsWith("sonna")) return 6;
  return weekdayStarts.indexOf(start) + 1 || weekdayStartsEn.indexOf(start) + 1;
}
const monthStarts =
  "jan feb mar apr mai jun jul aug sep okt nov dez jän - mär - may - - - - oct - dec - - mrz - - - - - - - - - - mae".split(
    " ",
  );
const month = (word) =>
  (monthStarts.indexOf(word.toLowerCase().slice(0, 3)) % 12) + 1;
function unit(word) {
  const w = word.toLowerCase();
  if (w.startsWith("min")) return "minute";
  if (/^[sh]/.test(w)) return "hour";
  if (/^(?:wer|wor|week\s?d|b)/.test(w)) return "workday";
  if (/^[td]/.test(w)) return "day";
  if (w.startsWith("w")) return "week";
  if (w.startsWith("m")) return "month";
  return /^[qv]/.test(w) ? "quarter" : "year";
}

// ---- Dates

const at = (y, m, d) => new Date(y, m - 1, d, 12);
const plus = (day, n) =>
  at(day.getFullYear(), day.getMonth() + 1, day.getDate() + n);
const iso = (day) => day.getDay() || 7;
// A month later, the 31st becomes the last day of a shorter month.
function plusMonths(day, n) {
  const first = at(day.getFullYear(), day.getMonth() + 1 + n, 1);
  const length = monthLength(first.getFullYear(), first.getMonth() + 1);
  return plus(first, Math.min(day.getDate(), length) - 1);
}
function shift(day, n, what) {
  if (what === "day") return plus(day, n);
  if (what === "week") return plus(day, 7 * n);
  if (what === "month") return plusMonths(day, n);
  if (what === "quarter") return plusMonths(day, 3 * n);
  if (what === "year") return plusMonths(day, 12 * n);
  for (let left = Math.abs(n); left;) {
    day = plus(day, Math.sign(n));
    if (iso(day) < 6) left--;
  }
  return day;
}
// The first day from `day` on that the rule names.
function first(rule, day) {
  while (!fits(rule, day.getFullYear(), day.getMonth() + 1, day.getDate()))
    day = plus(day, 1);
  return day;
}
const nextWeekday = (day, n) => plus(day, (n - iso(day) + 7) % 7);
function monthStart(m, day) {
  const start = at(day.getFullYear(), m, 1);
  return start < day ? at(day.getFullYear() + 1, m, 1) : start;
}
// Names a date. Without a year it is the next one. `invalid` marks the 31.02.
function exact(d, m, y, day) {
  let found = at(y || day.getFullYear(), m, d);
  const invalid = found.getMonth() !== m - 1 || found.getDate() !== d;
  if (!y && found < day)
    found = at(found.getFullYear() + 1, found.getMonth() + 1, found.getDate());
  return { day: found, invalid };
}
const fullYear = (y) => (y ? (y.length === 2 ? 2000 + +y : +y) : 0);
// Reads 5/3 as 5 March, but 12/24 as 24 December.
function slash(a, b, y, day) {
  let [d, m] = [+a, +b];
  if (m > 12) [d, m] = [m, d];
  return m > 12 || !m || !d || d > 31 ? null : exact(d, m, fullYear(y), day);
}
const when = (day) => ({ day });
const loose = (c) => c.strong || c.tail;
const fixed = (m, d) => (_, day) => exact(d, m, 0, day);

// "Do", "So" and "sun" are also plain words, so they need a hint.
function isWeekday(word, c) {
  // "Fr. Müller" is a person.
  if (/^fr\.$/i.test(word) && /^\s+\p{Lu}/u.test(c.after)) return false;
  if (!/^(?:do|so|sun)\.?$/i.test(word) || c.strong || c.whole) return true;
  if (c.beside) return true;
  return (
    /^[A-Z]/.test(word) &&
    (word.endsWith(".") || (c.tail && !/(?:^|\s)to\s*$/i.test(c.before)))
  );
}

const WITH_WEEKDAY = `(?:${WEEKDAY}\\s*,?\\s+(?:(?:der|den|dem|the)\\s+)?)?`;
const OF = "(?:im|in|of|des)";

// [pattern, what it means]. The second gets the groups, today and the place
// of the match: `strong` after a word like "on", `tail` at the end of the
// title, `whole` as the only text, `beside` next to a time, `before` and
// `after` as the text around it. It returns null when the words mean something else.
/** @type {[body: string, read: (g: string[], day: any, place?: any) => any][]} */
const dateRules = [
  [
    "(heute|heu|today|tod|toay|tdoay)",
    // "Tod" and "Tom" are names and nouns, "tod" and "tom" short forms.
    (g, day) => (/^(?:Heu|HEU|Tod|TOD)$/.test(g[0]) ? null : when(day)),
  ],
  [
    "(morgen|mor|tomorrow|tom|tmrw|tmr)",
    (g, day) =>
      /^(?:M|T)(?:or|om|OR|OM)$/.test(g[0]) ? null : when(plus(day, 1)),
  ],
  [
    "(?:übermorgen|uebermorgen|day\\s+after\\s+tomorrow)",
    (g, day) => when(plus(day, 2)),
  ],
  [
    "(?:nächsten\\s+tag|(?:next|other)\\s+day)",
    (g, day, c) => (loose(c) ? when(plus(day, 1)) : null),
  ],
  ["(?:gestern|yesterday)", (g, day) => when(plus(day, -1))],
  [
    `(?:${NEXT}|kommende|coming)\\s+(?:woche|week)(?:\\s+(${WEEKDAY}))?`,
    (g, day) => when(plus(day, 8 - iso(day) + (g[0] ? weekday(g[0]) - 1 : 0))),
  ],
  [
    `(${WEEKDAY})\\s+(?:(?:der|of)\\s+)?${NEXT}\\s+(?:woche|week)`,
    (g, day) => when(plus(day, 7 - iso(day) + weekday(g[0]))),
  ],
  [
    "(?:später\\s+(?:in\\s+dieser|diese)\\s+woche|later\\s+this\\s+week)",
    (g, day) => when(plus(day, 2)),
  ],
  [
    "(?:nächste[mnrs]?|folgende[mnrs]?)\\s+monats?",
    (g, day) => when(at(day.getFullYear(), day.getMonth() + 2, 1)),
  ],
  ["next\\s+months?", (g, day) => when(plusMonths(day, 1))],
  [
    "(?:nächste[mnrs]?|folgende[mnrs]?)\\s+jahr(?:es)?",
    (g, day) => when(at(day.getFullYear() + 1, 1, 1)),
  ],
  ["next\\s+year", (g, day) => when(plusMonths(day, 12))],
  [
    `${NEXT}\\s+(?:quartal|vierteljahr|quarter)`,
    (g, day) => when(plusMonths(day, 3)),
  ],
  [
    `(${ORDINAL})\\s+(?:quartal|vierteljahr|quarter)`,
    (g, day) =>
      number(g[0]) > 4 ? null : when(monthStart(number(g[0]) * 3 - 2, day)),
  ],
  [
    `(${NEXT}\\s+)?(?:wochenende|week\\s?end)`,
    (g, day) => when(plus(nextWeekday(day, 6), g[0] ? 7 : 0)),
  ],
  [
    `(${NEXT}\\s+)?(${several(WEEKDAY)})(?:\\s+(?:diese[rn]?\\s+woche|(?:of\\s+)?this\\s+week))?`,
    (g, day, c) => {
      const words = g[1].split(rx(AND));
      if (!g[0] && words.length < 2 && !isWeekday(g[1], c)) return null;
      const found = words.map((w) => nextWeekday(day, weekday(w)));
      const nearest = found.reduce((a, b) => (b < a ? b : a));
      return { day: plus(nearest, g[0] ? 7 : 0), roll: 7 };
    },
  ],
  [
    `(?:(${ORDINAL})|${LAST})\\s+(?:(${WEEKDAY})|(${WORKDAY}))(?:\\s+${OF}\\s+(?:the\\s+)?(?:(${MONTH})|${THIS_MONTH}))?`,
    (g, day, c) => {
      const n = g[0] ? number(g[0]) : -1;
      if (!g[1] && !g[0] && !g[3] && !loose(c)) return null;
      const item = monthday(n, g[1], g[2]);
      if (!item) return null;
      return when(
        first(g[3] ? `yearly:${month(g[3])}/${item}` : "monthly:" + item, day),
      );
    },
  ],
  [
    `(${WEEKDAY})\\s+(${ORDINAL})\\s+(?:im|in)\\s+(${MONTH})`,
    (g, day) => {
      const item = monthday(number(g[1]), g[0]);
      return item && when(first(`yearly:${month(g[2])}/${item}`, day));
    },
  ],
  [
    `${LAST}\\s+(?:im|in|of)\\s+(${MONTH})`,
    (g, day, c) =>
      loose(c) ? when(first(`yearly:${month(g[0])}/-1`, day)) : null,
  ],
  [
    `${LAST}\\s+(?:tag|day)(\\s+${OF}\\s+(?:the\\s+)?(?:(${MONTH})|(jahre?s|year)|${THIS_MONTH}))?`,
    (g, day, c) => {
      if (!g[0] && !loose(c)) return null;
      const m = g[1] ? month(g[1]) : g[2] ? 12 : 0;
      return when(first(m ? `yearly:${m}/-1` : "monthly:-1", day));
    },
  ],
  ["monatsende", (g, day) => when(first("monthly:-1", day))],
  [
    `(?:ende|end)\\s+(?:(?:des|of)\\s+(?:the\\s+)?)?(?:(${MONTH})|${THIS_MONTH})`,
    (g, day) =>
      when(first(g[0] ? `yearly:${month(g[0])}/-1` : "monthly:-1", day)),
  ],
  [
    `(?:anfang|beginning|start)\\s+(?:of\\s+)?(${MONTH})`,
    (g, day) => when(monthStart(month(g[0]), day)),
  ],
  [
    `(?:mitte\\s+|mid(?:\\s|-))(?:of\\s+)?(${MONTH})`,
    (g, day) => exact(15, month(g[0]), 0, day),
  ],
  [
    `${WITH_WEEKDAY}(\\d{1,2})\\.(\\d{1,2})(?:(\\.)(${YEAR}|\\d\\d)?)?`,
    (g, day, c) => {
      if (!g[2] && (!loose(c) || +g[1] > 12 || +g[0] > 31 || !+g[1] || !+g[0]))
        return null;
      return exact(+g[0], +g[1], fullYear(g[3]), day);
    },
  ],
  [
    `${WITH_WEEKDAY}(\\d{1,2})/(\\d{1,2})(?:/(${YEAR}|\\d\\d))?`,
    (g, day, c) => (g[2] || loose(c) ? slash(g[0], g[1], g[2], day) : null),
  ],
  [
    `(\\d{1,2})-(\\d{1,2})(?:-(${YEAR}))?`,
    (g, day, c) =>
      g[2] || c.strong || c.whole ? slash(g[0], g[1], g[2], day) : null,
  ],
  [
    `(\\d{4})[-./](\\d{1,2})[-./](\\d{1,2})`,
    (g, day) => exact(+g[2], +g[1], +g[0], day),
  ],
  [
    `${WITH_WEEKDAY}(${DAY_NUMBER})(?:\\s+(?:${OF}\\s+)?|[-/])(${MONTH})(?:,?\\s+(${YEAR}))?`,
    (g, day) => exact(number(g[0]), month(g[1]), fullYear(g[2]), day),
  ],
  [
    `${WITH_WEEKDAY}(${MONTH})(?:\\s+(?:the\\s+)?|[-/])(${DAY_NUMBER})(?:,?\\s+(${YEAR}))?`,
    (g, day, c) =>
      /^(?:may|march|mar)$/.test(g[0]) &&
      /^\d+$/.test(g[1]) &&
      !g[2] &&
      !loose(c)
        ? null
        : exact(number(g[1]), month(g[0]), fullYear(g[2]), day),
  ],
  [
    `(${YEAR})\\s+(?:(${ORDINAL}|\\d{1,2})\\s+(${MONTH})|(${MONTH})\\s+(${ORDINAL}|\\d{1,2}))`,
    (g, day) => exact(number(g[1] || g[4]), month(g[2] || g[3]), +g[0], day),
  ],
  [`(${MONTH})\\s+(${YEAR})`, (g, day) => exact(1, month(g[0]), +g[1], day)],
  [
    `(${WEEKDAY}),?\\s+(?:(?:der|den|dem|the)\\s+)?(\\d{1,2})(?:\\.|st|nd|rd|th)`,
    (g, day) => {
      const n = +g[1],
        w = weekday(g[0]);
      if (!n || n > 31) return null;
      const found = dayOfMonth(n, day);
      if (iso(found) === w) return when(found);
      // "Monday 3rd" is otherwise the third Monday.
      return n > 5
        ? when(found)
        : when(first("monthly:" + monthday(n, g[0]), day));
    },
  ],
  [
    `(${ORDINAL})(?:\\s+${OF}\\s+(?:the\\s+)?${THIS_MONTH})?`,
    (g, day, c) => {
      const n = number(g[0]);
      const word = !/^\d/.test(g[0]);
      if (!n || n > 31 || !loose(c)) return null;
      if (word && n < 11 && !(c.strong && c.tail)) return null;
      return when(dayOfMonth(n, day));
    },
  ],
  [
    "the\\s+(\\d{1,2})",
    (g, day, c) =>
      c.strong && c.tail && +g[0] && +g[0] < 32
        ? when(dayOfMonth(+g[0], day))
        : null,
  ],
  [
    `(?:${NEXT}|other)\\s+${WORKDAY}`,
    (g, day) => when(shift(day, 1, "workday")),
  ],
  [
    WORKDAY,
    (g, day, c) =>
      loose(c) ? when(iso(day) < 6 ? day : nextWeekday(day, 1)) : null,
  ],
  [
    `(?:in\\s+\\+?|\\+\\s*)(?:(${COUNT})|(?:ein(?:em|er|en|igen)?\\s+paar|wenigen|einigen|(?:a\\s+)?few))\\s*(${UNIT}|mo)`,
    (g, day) => ({ amount: g[0] ? number(g[0]) : 3, unit: unit(g[1]), day }),
  ],
  [
    `(?:in\\s+(?:den\\s+|the\\s+)?)?(?:nächsten?|next)\\s+(${COUNT})\\s*(${UNIT})`,
    (g, day) => ({ amount: number(g[0]), unit: unit(g[1]), day }),
  ],
  [
    "(?:wenige\\s+tage|(?:a\\s+)?few\\s+days)",
    (g, day, c) => (loose(c) ? when(plus(day, 3)) : null),
  ],
  [
    `(?:-(\\d{1,4})\\s*(${UNIT})|(${COUNT})\\s*(${UNIT})\\s+ago|vor\\s+(${COUNT})\\s*(${UNIT}))`,
    (g, day) => {
      const what = unit(g[1] || g[3] || g[5]);
      return /hour|minute/.test(what)
        ? null
        : when(shift(day, -number(g[0] || g[2] || g[4]), what));
    },
  ],
  [
    `(${COUNT})\\s*(tage?|wochen?|monate?|jahre?|quartale?)`,
    (g, day, c) => {
      const given =
        /(?:^|\s)(?:für|for|seit|since|während|during|von|of|pro|über|noch)\s*$/i;
      if (!c.tail || /^(?:ein|an?$|one)/i.test(g[0]) || given.test(c.before))
        return null;
      return when(shift(day, number(g[0]), unit(g[1])));
    },
  ],
  [
    `(${COUNT})\\s*(${UNIT})\\s+from\\s+now`,
    (g, day) => ({ amount: number(g[0]), unit: unit(g[1]), day }),
  ],
  ["halloween", fixed(10, 31)],
  [
    "(?:silvester|neujahrsabend|new\\s+year['’]?s?\\s+(?:eve|night))",
    fixed(12, 31),
  ],
  ["(?:neujahr(?:stag)?|new\\s+year['’]?s?\\s+day)", fixed(1, 1)],
  ["(?:valentinstag|valentine['’]?s?(?:\\s+day)?)", fixed(2, 14)],
  [
    // Also a first name.
    "valentin",
    (g, day, c) =>
      loose(c) &&
      !/(?:^|\s)(?:für|mit|von|bei|an|und|for|with|to|and)\s*$/i.test(c.before)
        ? fixed(2, 14)(g, day)
        : null,
  ],
  ["(?:tag\\s+der\\s+)?deutschen\\s+einheit", fixed(10, 3)],
  ["memorial\\s+day", (g, day) => when(first("yearly:5/-1#1", day))],
  [
    `(?:im|in|of)\\s+(${MONTH})`,
    (g, day) => when(monthStart(month(g[0]), day)),
  ],
  [
    `(${FULL_MONTH})`,
    (g, day, c) =>
      /^(?:may|march)$/i.test(g[0]) &&
      !c.strong &&
      !c.whole &&
      !(c.tail && /^M/.test(g[0]))
        ? null
        : when(monthStart(month(g[0]), day)),
  ],
  [
    "(?:irgendwann|eines\\s+tages|some\\s?day)",
    (g, day) => when(plusMonths(day, 2)),
  ],
];
function dayOfMonth(n, day) {
  while (day.getDate() !== n) day = plus(day, 1);
  return day;
}
// "3#1" for the third Monday, "3#w" for the third working day, "3" for the 3rd.
function monthday(n, dayName, isWorkday) {
  if (!n || n > 31) return null;
  if (isWorkday) return n > 23 ? null : n + "#w";
  if (!dayName) return String(n);
  return n > 5 ? null : (n === 5 ? -1 : n) + "#" + weekday(dayName);
}

const THE = "(?:(?:the|der|den|dem|this|diese[mnrs]?|kommende[mnrs]?)\\s+)?";
const ON =
  "(?:am|on|ab|from|bis(?:\\s+zum)?|zum|by|until|due(?:\\s+(?:by|on))?|fällig(?:\\s+(?:bis(?:\\s+zum)?|am))?)";
const dates = dateRules.map(([body, read]) => ({
  search: all(`${START}(?:(${ON})\\s+|at\\s+)?${THE}${body}${END}`),
  // The same date right at the start, after words such as "until".
  here: rx(`^()(?:(?:am|on|zum)\\s+)?${THE}${body}${END}`),
  read,
}));
const RELATIVE = rx(
  `${START}(?:(?:in|bis)\\s+|\\+\\s*)?(${COUNT})\\s*(${UNIT})\\s+(vor|before|nach|after|ab|from)\\s+`,
);

// ---- Repetitions

const SPEC = `(?:(?:${ORDINAL}|${LAST}|\\d{1,2})(?:\\s+(?:${WEEKDAY}|${WORKDAY}|${DAY}))?)`;
const specParts = all(
  `(${ORDINAL}|${LAST}|\\d{1,2})(?:\\s+(?:(${WEEKDAY})|(${WORKDAY})|(${DAY})))?`,
);
const SPECS = several(SPEC);
const RANGE = `(?:${WEEKDAY}(?:\\s*[-–]\\s*${WEEKDAY}|\\s+(?:bis|to)\\s+${WEEKDAY})?|${WORKDAY}|wochenende|week\\s?ends?)`;
const RANGES = `${RANGE}(?:${AND}(?:${EVERY}\\s+)?${RANGE})*`;
const YEARLY_DATE = `(?:${SPEC}\\s+(?:${OF}\\s+)?${MONTH}|${MONTH}\\s+(?:the\\s+)?(?:${ORDINAL}|\\d{1,2})|\\d{1,2}\\.\\d{1,2}\\.?|\\d{1,2}/\\d{1,2})`;
const yearlyParts = all(
  `(${SPEC})\\s+(?:${OF}\\s+)?(${MONTH})|(${MONTH})\\s+(?:the\\s+)?(${ORDINAL}|\\d{1,2})|(\\d{1,2})[./](\\d{1,2})`,
);
const YEARLY = "(?:jährlich|jaehrlich|yearly|annually|recurring)";
const SECOND = "(?:andere[mnrs]?|other)";

const rank = (item) => (+item.split("#")[0] === -1 ? 99 : +item.split("#")[0]);
// "1st, 3rd Monday" names the weekday once for both.
function monthdays(text) {
  let noun = [];
  const items = [];
  for (const g of [...text.matchAll(specParts)].reverse()) {
    if (g[2] || g[3] || g[4]) noun = g;
    const n = rx("^" + LAST + "$").test(g[1]) ? -1 : number(g[1]);
    items.push(monthday(n, noun[2], noun[3]));
  }
  if (items.includes(null)) return null;
  return [...new Set(items)].sort((a, b) => rank(a) - rank(b)).join(",");
}
function yearlyDays(text) {
  const items = [];
  for (const p of text.matchAll(yearlyParts)) {
    let m = p[2] || p[3] ? month(p[2] || p[3]) : +p[6],
      on = p[1] ? monthdays(p[1]) : String(p[4] ? number(p[4]) : +p[5]);
    if (m > 12 && p[6]) [m, on] = [+on, String(m)];
    if (!on || !m || m > 12 || !+on.split("#")[0] || +on > 31) return null;
    items.push(m + "/" + on);
  }
  return items.join(",");
}
function weekdays(text) {
  const found = new Set();
  for (const part of text.split(rx(AND))) {
    const word = part.replace(rx(`^${EVERY}\\s+`), "");
    if (rx(`^${WORKDAY}$`).test(word))
      [1, 2, 3, 4, 5].forEach((n) => found.add(n));
    else if (/^w(?:o|eek)/i.test(word)) found.add(6);
    else {
      const [from, to] = word
        .split(/\s*[-–]\s*|\s+(?:bis|to)\s+/i)
        .map((w) => weekday(w));
      for (let n = from; found.add(n) && to && n !== to;) n = (n % 7) + 1;
    }
  }
  return [...found].sort().join(",");
}
const onDays = (on) =>
  on === "1,2,3,4,5" ? { repeat: "weekdays" } : { repeat: "weekly", on };
const cycles = {
  hour: ["hourly", 1],
  day: ["daily", 1],
  workday: ["weekdays", 1],
  week: ["weekly", 1],
  month: ["monthly", 1],
  quarter: ["monthly", 3],
  year: ["yearly", 1],
};
function cycle(n, what) {
  const [repeat, times] = cycles[what] || [];
  return repeat ? { repeat, interval: n * times } : null;
}
const named = (pattern, rule) => [
  `(?:(?:repeats?|every|wiederholen)\\s+)?${pattern}`,
  () => rule,
];

// [pattern, rule]. `on` lists the days as in the stored rule, `skip` starts a
// week later, `start` and `until` limit it, `part` is a time of day.
const repeatRules = [
  [
    `${EVERY}\\s+(?:(?:(${ORDINAL})|(${COUNT}))\\s*|(${SECOND})\\s+)?(${UNIT})`,
    (g) => {
      const what = unit(g[3]),
        n = g[2] ? 2 : g[0] || g[1] ? number(g[0] || g[1]) : 1;
      // "Every 15th day" is a day of the month, "jeden 3. Tag" every three days.
      if (g[0] && what === "day" && (n === 1 || /(?:st|nd|rd|th)$/i.test(g[0])))
        return monthday(n) && { repeat: "monthly", on: String(n) };
      // "Every 3rd working day" counts within the month, see below.
      if (g[0] && what === "workday" && !/^zweite/i.test(g[0])) return null;
      return cycle(n, what);
    },
  ],
  named("(?:täglich|taeglich|daily|everyday)", { repeat: "daily" }),
  named("(?:wöchentlich|woechentlich|weekly)", { repeat: "weekly" }),
  named(
    "(?:monatlich|monthly|einmal\\s+(?:im|pro)\\s+monat|once\\s+a\\s+month)",
    {
      repeat: "monthly",
    },
  ),
  named("(?:jährlich|jaehrlich|yearly|annually)", { repeat: "yearly" }),
  named("(?:stündlich|stuendlich|hourly)", { repeat: "hourly" }),
  named("(?:vierteljährlich|quarterly)", { repeat: "monthly", interval: 3 }),
  named("halbjährlich", { repeat: "monthly", interval: 6 }),
  named("bi(?:\\s|-)?daily", { repeat: "daily", interval: 2 }),
  named("(?:bi(?:\\s|-)?weekly|fortnightly|every\\s+fortnight)", {
    repeat: "weekly",
    interval: 2,
  }),
  named("bi(?:\\s|-)?monthly", { repeat: "monthly", interval: 2 }),
  named(
    "(?:zweimal\\s+(?:(?:im|pro)\\s+monat|monatlich)|twice\\s+a\\s+month)",
    {
      repeat: "daily",
      interval: 15,
    },
  ),
  named(
    "(?:zweimal\\s+(?:täglich|am\\s+tag|pro\\s+tag)|twice\\s+(?:a\\s+day|daily))",
    {
      repeat: "hourly",
      interval: 12,
      twice: true,
    },
  ),
  [
    "(?:zweimal\\s+(?:wöchentlich|(?:in\\s+der|pro)\\s+woche)|twice\\s+(?:a\\s+week|weekly))",
    (g, day) => ({
      repeat: "weekly",
      on: [iso(day), ((iso(day) + 2) % 7) + 1].sort().join(","),
    }),
  ],
  named(
    "(?:werktags|wochentags|an\\s+(?:werk|wochen)tagen|(?:on\\s+)?(?:week|work)\\s?days|m-f)",
    { repeat: "weekdays" },
  ),
  named(
    `(?:(?:an\\s+)?${WORKDAY}\\s+(?:of\\s+)?${EVERY}\\s+${THIS_MONTH}|(?:monatlich|${EVERY}\\s+monat)\\s+an\\s+${WORKDAY})`,
    { repeat: "weekdays" },
  ),
  named("(?:on\\s+)?weekends", { repeat: "weekly", on: "6" }),
  named("all\\s+weekend", { repeat: "weekly", on: "6,7" }),
  [
    `(${EVERY}\\s+)?(?:(${SECOND}|zweite[mnrs]?)\\s+|(${NEXT})\\s+)?(${RANGES})`,
    (g) => {
      const plural = `${START}\\S*(?:tags|wochs|abends|days)$`;
      const often = g[3].split(rx(AND)).every((w) => rx(plural).test(w));
      const range = rx(`^${WEEKDAY}(?:\\s*[-–]|\\s+(?:bis|to)\\s)`).test(g[3]);
      if (!g[0] && (g[1] || g[2] || !(often || range))) return null;
      return {
        ...onDays(weekdays(g[3])),
        interval: g[1] ? 2 : 1,
        skip: !!(g[1] || g[2]),
      };
    },
  ],
  [`(${RANGES})\\s+recurring`, (g) => onDays(weekdays(g[0]))],
  [
    `${EVERY}\\s+(${WEEKDAY})\\s+(${ORDINAL})(?:\\s+(?:im|in|of)\\s+(${MONTH}))?`,
    (g) => {
      const item = monthday(number(g[1]), g[0]);
      if (!item) return null;
      return g[2]
        ? { repeat: "yearly", on: month(g[2]) + "/" + item }
        : { repeat: "monthly", on: item };
    },
  ],
  [
    `${EVERY}\\s+(${RANGES})\\s+(?:im|in|of)\\s+(${MONTH})`,
    (g, day) => {
      const m = month(g[1]),
        now = m === day.getMonth() + 1 ? day : monthStart(m, day);
      return {
        ...onDays(weekdays(g[0])),
        start: now,
        until: first("monthly:-1", now),
      };
    },
  ],
  [
    `${EVERY}\\s+(${SPECS})(\\s+(?:(?:${OF}|of\\s+each)\\s+(?:the\\s+)?)?${THIS_MONTH})?`,
    (g, day, c) => {
      if (!g[1] && !rx(AND).test(g[0])) {
        // Only a number, as in "every 5 pages".
        if (rx(`^(?:\\d+|${ORDINAL_WORD})$`).test(g[0]) && !c.tail) return null;
        // "Every 3rd day" and "jeden zweiten Montag" are intervals.
        if (rx(`^${ORDINAL}\\s+${DAY}$`).test(g[0])) return null;
        if (/^zweite\S*\s/i.test(g[0])) return null;
      }
      const on = monthdays(g[0]);
      return on && { repeat: "monthly", on };
    },
  ],
  [
    `(?:${EVERY}\\s+(?:(${COUNT}|${ORDINAL}|${SECOND})\\s+)?(?:monate?|months?)|monatlich|monthly)\\s+(?:(?:immer\\s+)?am|on(?:\\s+the)?)\\s+(${SPECS})`,
    (g) => {
      const on = monthdays(g[1]);
      const n = !g[0] ? 1 : rx(`^${SECOND}$`).test(g[0]) ? 2 : number(g[0]);
      return on && { repeat: "monthly", on, interval: n };
    },
  ],
  [
    `(?:(?:am|on|the|on\\s+the)\\s+)?(${SPECS})\\s+(?:(?:of|eines|im|in)\\s+)?(?:${EVERY}\\s+${THIS_MONTH}|recurring)`,
    (g) => {
      const on = monthdays(g[0]);
      return on && { repeat: "monthly", on };
    },
  ],
  [
    `(?:(?:am|on|the|on\\s+the)\\s+)?(${SPECS})\\s+(?:(?:of|am|im|in)\\s+)?${EVERY}\\s+(${MONTH})`,
    (g) => {
      const on = monthdays(g[0]);
      if (!on) return null;
      const days = on.split(",").map((item) => month(g[1]) + "/" + item);
      return { repeat: "yearly", on: days.join(",") };
    },
  ],
  named(
    `(?:${EVERY}\\s+monats(?:letzten|ende)|(?:am\\s+)?(?:ende|end\\s+of)\\s+(?:eines\\s+)?${EVERY}\\s+${THIS_MONTH})`,
    { repeat: "monthly", on: "-1" },
  ),
  [
    `(?:${EVERY}\\s+(?:(?:(${COUNT}|${ORDINAL}|${SECOND})\\s+)?(?:jahre?|years?)\\s+(?:(?:am|im|on|in)\\s+)?(?:the\\s+)?)?|(?:jährlich|jaehrlich|yearly|annually)\\s+(?:(?:am|im|on|in|ab)\\s+)?(?:the\\s+)?)(${several(YEARLY_DATE)})`,
    (g) => {
      const on = yearlyDays(g[1]);
      const n = !g[0] ? 1 : rx(`^${SECOND}$`).test(g[0]) ? 2 : number(g[0]);
      return on && { repeat: "yearly", on, interval: n };
    },
  ],
  [
    `(${several(YEARLY_DATE)})\\s+${YEARLY}`,
    (g) => {
      const on = yearlyDays(g[0]);
      return on && { repeat: "yearly", on };
    },
  ],
  [
    `(${MONTH})\\s+${YEARLY}`,
    (g) => ({ repeat: "yearly", on: month(g[0]) + "/1" }),
  ],
  [
    `${EVERY}\\s+(${FULL_MONTH})`,
    (g) => ({ repeat: "yearly", on: month(g[0]) + "/1" }),
  ],
  [`${EVERY}\\s+(morgen|${PART})`, (g) => ({ repeat: "daily", part: g[0] })],
  [
    `(?:nach|after)\\s+(${COUNT})\\s*(${UNIT})`,
    (g) => {
      const rule = cycle(number(g[0]), unit(g[1]));
      return rule && { ...rule, fromDone: true };
    },
  ],
].map(([body, read]) => ({
  search: all(`${START}()${body}(?:\\s+wiederholen)?${END}`),
  read,
}));

// The rule as it is stored. Days that follow from the due date are left out.
function stored(repeat, on) {
  if (!on || /^\d$/.test(on)) return repeat;
  if (repeat === "monthly" && /^-1#\d$/.test(on)) return "last";
  if (repeat === "monthly" && /^\d+$/.test(on) && +on < 29) return repeat;
  if (repeat === "yearly" && /^\d+\/\d+$/.test(on) && +on.split("/")[1] < 29)
    return repeat;
  return repeat + ":" + on;
}

const FROM = all(
  `${START}(?:(?:und|and)\\s+)?(?:ab|vom|von|beginnend|beginning|starting|starts?|from)\\s+(?:(?:on|from|am|ab)\\s+)?`,
);
const UNTIL = all(
  `${START}(?:(?:und|and|mit)\\s+)?(?:bis(?:\\s+zum)?|until|till|through|ending|ends?|stops?|endet|enddatum)\\s+(?:(?:on|am)\\s+)?`,
);
const SPAN = `\\s+(?:(?:die\\s+nächsten?|the\\s+next|the)\\s+)?(${COUNT})\\s*(${UNIT})${END}`;
const FOR = rx(`${START}(?:(?:und|and)\\s+)?(?:für|for|during|während)${SPAN}`);
const DURING = rx(`${START}(?:during|während)${SPAN}`);
// "From ... to ..." and "5 May to 10 May". "From" alone works with any date.
const NAMED_DATE = `(?:(?:${ORDINAL}|\\d{1,2})\\s+${MONTH}|${MONTH}\\s+(?:${ORDINAL}|\\d{1,2}))`;
const BETWEEN = all(
  `${START}(?:from\\s+|(?:vom\\s+)?(?=${NAMED_DATE}\\s+(?:to|until|bis)\\s))`,
);
const TO = /^\s+(?:to|until|bis(?:\s+zum)?)\s+/i;
const ENDING = all(`${START}ending\\s+`);

// ---- Times

const HOUR = "([01]?\\d|2[0-4])";
// "3 am Montag" is German for "3 on Monday".
const NOT_GERMAN_AM =
  "(?!\\s+(?:montag|dienstag|mittwoch|donnerstag|freitag|samstag|sonnabend|sonntag|mo|di|mi|do|fr|sa|so|" +
  "\\d{1,2}\\.|wochenende|anfang|ende|letzten|ersten|vormittag|mittag|nachmittag|abend)(?:\\s|\\.|$))";
const timeRules = [
  [
    `(?:(${EVERY})\\s+)?(?:(um|at|@|ab|from|gegen|bis|by|until)\\s*)?${HOUR}(?:([:.h-])([0-5]\\d)m?|h)?` +
      `(?:\\s*(uhr|p\\.?\\s?m\\.?|(?<=\\d)a\\.?m\\.?|a\\.?\\s?m\\.?${NOT_GERMAN_AM}|o['’]?clock)|([ap]))?(?:\\s+sharp)?`,
    (g) => {
      const named = g[5] || (g[6] && (g[1] || /p/i.test(g[6])));
      const clear = /^(?:um|at|@)$/i.test(g[1] || "");
      if (g[6] && !named) return null;
      if (g[3] === "-" && !g[5]) return null;
      if (!named && g[3] !== ":" && !clear) return null;
      const half = /^[ap]/i.exec(g[5] || g[6] || "")?.[0].toLowerCase();
      return { h: +g[2], min: +(g[4] || 0), half, every: !!g[0] };
    },
  ],
  [
    "(?:um|at|@)\\s*([01]\\d|2[0-3])([0-5]\\d)(?:\\s*uhr)?",
    (g) => ({ h: +g[0], min: +g[1] }),
  ],
  [
    "(?:at\\s+half(?:\\s+past)?|half\\s+past)\\s+(1[0-2]|[1-9])",
    (g) => ({ h: +g[0], min: 30 }),
  ],
  [
    `(?:at\\s+)?${HOUR}\\s+(fifteen|thirty|forty[- ]?five)`,
    (g) => ({
      h: +g[0],
      min: /^fi/i.test(g[1]) ? 15 : /^t/i.test(g[1]) ? 30 : 45,
    }),
  ],
].map(([body, read]) => ({
  // "Apr 11@12:30" has no space in front of the time.
  search: all(
    `(?:^|\\s|(?<=\\d)(?=@))()(?:(?:starting|beginning|beginnend)\\s+)?${body}${END}`,
  ),
  read,
}));

const partRule = rx(
  `${START}(?:(am|in\\s+der|in\\s+the|at(?:\\s+the)?|gegen|this)\\s+)?(${PART})${END}`,
);
function partHour(part) {
  if (/^(?:vorm|morg|morn|fr|ear)/i.test(part)) return 9;
  if (/^(?:ab|ev)/i.test(part)) return 19;
  return /^(?:nachts?$|ni)/i.test(part) ? 22 : 12;
}
// "8 in the evening" is 20:00.
function inPart(h, part) {
  const usual = partHour(part);
  if (h < 1 || h > 11 || usual === 9) return h;
  if (usual === 22) return h < 6 ? h : h + 12;
  return /^(?:mi|no)/i.test(part) && h > 3 ? h : h + 12;
}

const NO_DATE = rx(
  `${START}(?:kein(?:e[ns]?)?\\s+(?:fälligkeits)?datum|keine\\s+frist|no\\s+(?:due\\s+)?date)${END}`,
);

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
    section = "",
    priority,
    invalid = false;
  const labels = [];
  // Recognized parts as positions in `raw`. `at` holds where each character
  // still in `text` came from, because every match is cut out of `text`.
  const marks = [];
  const offset = raw.length - raw.trimStart().length;
  const origin = Array.from({ length: text.length }, (_, i) => i + offset);
  function cut(start, length, kind = "when") {
    const places = origin.slice(start, start + length);
    // What was cut out before, such as the time in "every month at 14 on the
    // 4th monday", keeps its own mark.
    const inside = marks
      .filter((m) => m.start > places[0] && m.end <= places.at(-1))
      .sort((a, b) => a.start - b.start);
    let from = places[0];
    for (const next of [...inside, null]) {
      const part = raw.slice(from, next ? next.start : places.at(-1) + 1);
      const first = from + part.length - part.trimStart().length;
      if (part.trim())
        marks.push({ start: first, end: first + part.trim().length, kind });
      from = next?.end;
    }
    text = text.slice(0, start) + " " + text.slice(start + length);
    origin.splice(start, length, origin[start]);
  }
  const pad = (n) => String(n).padStart(2, "0");
  const date = (d) =>
    [d.getFullYear(), pad(d.getMonth() + 1), pad(d.getDate())].join("-");
  const today = new Date(now);
  today.setHours(12, 0, 0, 0);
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
  const bang = rx(`${START}${EVERY}!\\s`).exec(text);
  if (bang) {
    const end = bang.index + bang[0].length;
    text = text.slice(0, end - 2) + " " + text.slice(end);
    origin.splice(end - 2, 1);
  }

  // Whether a match stands next to something already recognized.
  function beside(start, end) {
    const open = (a, b) => a <= b && !raw.slice(a, b).replace(/[\s,]/g, "");
    return marks.some(
      (k) => k.kind === "when" && (open(k.end, start) || open(end, k.start)),
    );
  }
  function place(m) {
    const lead = /^\s/.test(m[0]) ? 1 : 0,
      end = m.index + m[0].length,
      before = text.slice(0, m.index),
      tail = !text.slice(end).trim();
    return {
      strong: !!m[1],
      tail,
      whole: tail && !before.trim(),
      before,
      after: text.slice(end),
      beside: beside(origin[m.index + lead], origin[end - 1] + 1),
    };
  }
  // The longest match wins, so "last Monday of May" beats "Monday".
  function longest(rules, day) {
    let best = null;
    for (const { search, read } of rules) {
      search.lastIndex = 0;
      for (let m; (m = search.exec(text)); search.lastIndex = m.index + 1) {
        const size = m[0].trim().length;
        if (best && size <= best.size) continue;
        const found = read(m.slice(2), day, place(m));
        if (found) best = { found, start: m.index, length: m[0].length, size };
      }
    }
    return best;
  }
  // The date at the start of `rest`, as [meaning, length].
  function dateHere(rest, day) {
    let best = null;
    for (const { here, read } of dates) {
      const m = here.exec(rest);
      if (!m || (best && m[0].length <= best[1])) continue;
      const place = {
        strong: true,
        tail: true,
        whole: true,
        before: "",
        after: "",
      };
      const found = read(m.slice(2), day, place);
      if (found) best = [resolve(found, day), m[0].length];
    }
    return best;
  }
  // Turns "in 3 hours" or "in 3 months" into a date.
  function resolve(found, day) {
    if (!found.unit) return found;
    if (!/hour|minute/.test(found.unit))
      return { day: shift(day, found.amount, found.unit) };
    const then = new Date(now);
    then.setSeconds(0, 0);
    then.setTime(
      +then + found.amount * (found.unit === "hour" ? 3600000 : 60000),
    );
    const at = new Date(then);
    at.setHours(12, 0, 0, 0);
    return { day: at, h: then.getHours(), min: then.getMinutes() };
  }
  // A date after one of the words in `head`, such as "until Friday".
  function after(head, day) {
    for (const m of text.matchAll(head)) {
      const date = dateHere(text.slice(m.index + m[0].length), day);
      if (date)
        return {
          ...date[0],
          start: m.index,
          length: m[0].length + date[1],
        };
    }
    return null;
  }
  // A range such as "from 5 May to 10 May".
  function between(head, day) {
    const from = after(head, day);
    if (!from) return null;
    const rest = text.slice(from.start + from.length),
      to = TO.exec(rest),
      last = to && dateHere(rest.slice(to[0].length), from.day);
    if (!last) return from;
    return {
      ...from,
      length: from.length + to[0].length + last[1],
      invalid: from.invalid || last[0].invalid,
      until: last[0].day,
    };
  }

  let time = longest(timeRules, today);
  if (time) cut(time.start, time.length);
  time = time?.found;

  let rule = null;
  for (let more; (more = longest(repeatRules, today));) {
    const next = more.found;
    // "Every Monday every 2 weeks" names the day and the interval, in any order.
    const [named, cycled] =
      rule && next.on && !rule.on ? [next, rule] : [rule, next];
    if (rule && (cycled.on || (cycled.interval || 1) < 2)) break;
    cut(more.start, more.length);
    if (!rule) rule = next;
    else {
      rule = {
        ...named,
        shown: cycled.repeat === named.repeat ? undefined : cycled.repeat,
        interval: cycled.interval,
      };
      break;
    }
  }
  if (!rule && time?.every) rule = { repeat: "daily" };

  let day = today,
    start = rule?.start,
    until = rule?.until,
    roll = 1,
    dated = !!start;
  if (!start) {
    const from = between(rule ? FROM : BETWEEN, today);
    if (from && (rule || from.until)) {
      cut(from.start, from.length);
      start = from.day;
      until = from.until;
      dated = true;
      invalid ||= !!from.invalid;
    }
  }
  if (!until) {
    const to = after(rule ? UNTIL : ENDING, start || today),
      span = !to && (rule ? FOR : DURING).exec(text);
    if (to) {
      cut(to.start, to.length);
      until = to.day;
      invalid ||= !!to.invalid;
    } else if (span && !/hour|minute/.test(unit(span[2]))) {
      cut(span.index, span[0].length);
      until = shift(start || today, number(span[1]), unit(span[2]));
    }
  }
  // Without a rule, a range repeats every day.
  if (until) rule ??= { repeat: "daily" };
  day = start || today;

  const noDate = !rule && !!take(NO_DATE);
  if (!start && !noDate) {
    let found = longest(dates, today);
    const m = RELATIVE.exec(text);
    const base =
      m &&
      dateHere(text.slice(m.index + m[0].length).replace(/^\s+/, ""), today);
    if (base && !/hour|minute/.test(unit(m[2]))) {
      const n = number(m[1]) * (/^(?:vor|bef)/i.test(m[3]) ? -1 : 1);
      const length = m[0].length + base[1];
      if (!found || length > found.length)
        found = {
          found: { ...base[0], day: shift(base[0].day, n, unit(m[2])) },
          start: m.index,
          length,
        };
    }
    if (found) {
      cut(found.start, found.length);
      const meant = resolve(found.found, today);
      day = meant.day;
      roll = meant.roll || 0;
      dated = true;
      invalid ||= !!meant.invalid;
      if (meant.h !== undefined) time ??= meant;
    }
  }

  let part = rule?.part;
  if (!part && !noDate) {
    const m = partRule.exec(text),
      where = m && place(m);
    if (
      m &&
      (where.strong ||
        /^(?:morgens|.*(?:mittags|abends|nachts))$/i.test(m[2]) ||
        // "12pm Mittag" already says which half of the day it is.
        (!time?.half &&
          (where.beside ||
            (where.tail && /^(?:früh|vorm|mitt|nach|abend)/i.test(m[2])))))
    ) {
      cut(m.index, m[0].length);
      part = m[2];
    }
  }
  if (time) {
    let { h } = time;
    if (time.half) {
      invalid ||= h > 12 || !h;
      h = (h % 12) + (time.half === "p" ? 12 : 0);
    } else if (part) h = inPart(h, part);
    // Midnight still belongs to the day.
    if (h === 24) {
      invalid ||= time.min > 0;
      time = { ...time, h: 23, min: 59 };
    } else time = { ...time, h };
  } else if (part) time = { h: partHour(part), min: 0 };
  else if ((rule?.shown || rule?.repeat) === "hourly") {
    if (rule.twice) {
      // Twice a day means 8:00 and 20:00.
      const hour = now.getHours();
      time = { h: hour >= 8 && hour < 20 ? 20 : 8, min: 0 };
    } else {
      const soon = resolve({ amount: rule.interval || 1, unit: "hour" }, today);
      time = soon;
      if (!dated) day = soon.day;
    }
  }

  let repeat = "",
    interval = 1;
  const passed = (d) => {
    if (!time) return false;
    const then = new Date(d);
    then.setHours(time.h, time.min, 0, 0);
    return then <= now;
  };
  if (rule) {
    interval = rule.interval ?? 1;
    invalid ||= interval < 1 || interval > 365;
    repeat = rule.shown || stored(rule.repeat, rule.on);
  }
  if (rule?.on) {
    const named = rule.repeat + ":" + rule.on;
    day = first(named, day);
    if (passed(day)) day = first(named, plus(day, 1));
    if (rule.skip && date(day) !== date(today)) day = plus(day, 7);
  } else if (passed(day) && (roll || rule)) {
    if (!dated || roll || !rule) day = plus(day, roll || 1);
    else if (rule.repeat === "weekly") day = plus(day, 7);
    else if (rule.repeat === "monthly") day = plusMonths(day, 1);
    else if (rule.repeat === "yearly") day = plusMonths(day, 12);
    else day = plus(day, 1);
  }
  if (repeat === "weekdays") while (iso(day) > 5) day = plus(day, 1);
  invalid ||= day.getFullYear() > 9999 || (!!until && date(until) < date(day));
  const due = !noDate && (time || rule || dated) ? date(day) : "";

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
    alarm: due && time ? due + "T" + pad(time.h) + ":" + pad(time.min) : "",
    repeat,
    interval,
    until: due && until ? date(until) : "",
    noDate,
    fromDone: !!(bang || rule?.fromDone),
    priority,
    assigned: person?.id,
    section,
    labels: [...new Set(labels)].join(" "),
    invalid,
  };
}
