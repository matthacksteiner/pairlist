// Reads dates, times and repetitions from a task title. English is always
// understood, and so is the language of the interface: German, French,
// Spanish, Italian or Dutch. With an English interface, or where none is set
// such as on the server, German is understood as well.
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

// ---- Words
//
// Every language lists its own words, by meaning. A meaning is a regular
// expression of alternatives, "heute|heu", without capturing groups; a
// language leaves out what it has no words for. The same short word means
// different things in different languages ("mar" is March in English and
// Tuesday in Spanish), so the words are only read in the languages in use,
// and a word is decoded by the list it is found in, not by how it starts.
/**
 * @typedef {string | string[] | [string, number][] | [string, number, number][] | Record<string, string>} Meaning
 * @typedef {{
 *   days: string[], dayShort: string[], months: string[], monthShort: string[],
 *   numbers: [string, number][], units: Record<string, string>,
 *   parts: Record<string, string>, holidays?: [string, number, number][],
 *   instead?: string[], [meaning: string]: Meaning }} Language
 */
/** @type {Record<string, Language>} */
const words = {
  de: {
    days: [
      "montag",
      "dienstag",
      "mittwoch",
      "donnerstag",
      "freitag",
      "samstag|sonnabend",
      "sonntag",
    ],
    dayShort: ["mo", "di", "mi", "do", "fr", "sa", "so"],
    // Also plain words, so they need a hint.
    plainDays: "do|so",
    months: [
      "januar|jänner",
      "februar",
      "märz|maerz",
      "april",
      "mai",
      "juni",
      "juli",
      "august",
      "september",
      "oktober",
      "november",
      "dezember",
    ],
    monthShort: [
      "jan|jän",
      "febr?",
      "mär|mrz",
      "apr",
      "",
      "jun",
      "jul",
      "aug",
      "sept?",
      "okt",
      "nov",
      "dez",
    ],
    count:
      "ein(?:e[mnrs]?)?|zwei|drei|vierzehn|vier|fünf|sechs|sieben|acht|neun|zehn|elf|zwölf",
    ordinals:
      "(?:erste|zweite|dritte|vierte|fünfte|sechste|siebte|achte|neunte|zehnte|elfte|zwölfte)[mnrs]?",
    suffix: "\\.",
    // How a number word starts, longer ones first.
    numbers: [
      ["vierzehn", 14],
      ["zwölf", 12],
      ["elf", 11],
      ["zehn", 10],
      ["neun", 9],
      ["acht", 8],
      ["sieb", 7],
      ["sech", 6],
      ["fünf", 5],
      ["vier", 4],
      ["dri", 3],
      ["drei", 3],
      ["zwei", 2],
    ],
    last: "letzte[mnrs]?",
    next: "nächste[mnrs]?|folgende[mnrs]?",
    units: {
      minute: "min(?:uten?)?\\.?",
      hour: "stunden?|std\\.?",
      workday: "werktag(?:e[ns]?|s)?",
      day: "tag(?:e[ns]?|s)?",
      week: "wochen?",
      month: "monat(?:e[ns]?|s)?",
      year: "jahr(?:e[ns]?|s)?",
      quarter: "(?:quartal|vierteljahr)(?:e[ns]?|s)?",
    },
    thisMonth: "monats?",
    dayWord: "tag",
    yearWord: "jahre?s",
    every: "jede[mnrs]?|alle|immer(?:\\s+am)?",
    everyLead: "wiederholen|an",
    again: "wiederholen",
    other: "andere[mnrs]?",
    secondEvery: "zweite[mnrs]?",
    and: "und",
    with: "mit",
    rangeTo: "bis",
    parts: {
      morning: "morgens|früh|vormittags?|vorm\\.",
      noon: "mittags?",
      afternoon: "nachmittags?|nachm\\.",
      evening: "abends?",
      night: "nachts?",
    },
    // "Jeden Morgen" is every morning, but "morgen" alone is tomorrow.
    morningNoun: "morgen",
    partAt: "am|in\\s+der|gegen",
    partClear: "morgens|vormittags|mittags|nachmittags|abends|nachts",
    partTail:
      "früh|vormittags?|vorm\\.|mittags?|nachmittags?|nachm\\.|abends?|nachts?",
    today: "heute|heu",
    tomorrow: "morgen|mor",
    afterTomorrow: "übermorgen|uebermorgen",
    nextDay: "nächsten\\s+tag",
    yesterday: "gestern",
    nextWeek: "(?:nächste[mnrs]?|folgende[mnrs]?|kommende)\\s+woche",
    weekOf: "der",
    thisWeek: "diese[rn]?\\s+woche",
    laterThisWeek: "später\\s+(?:in\\s+dieser|diese)\\s+woche",
    // "Nächsten Monat" is the 1st of it, "next month" a month from today.
    nextMonthStart: "(?:nächste[mnrs]?|folgende[mnrs]?)\\s+monats?",
    nextYearStart: "(?:nächste[mnrs]?|folgende[mnrs]?)\\s+jahr(?:es)?",
    nextQuarter:
      "(?:nächste[mnrs]?|folgende[mnrs]?)\\s+(?:quartal|vierteljahr)",
    quarterWord: "quartal|vierteljahr",
    weekend: "wochenende",
    inMonth: "im|in",
    ofMonth: "im|in",
    of: "im|in|des",
    the: "der|den|dem|diese[mnrs]?|kommende[mnrs]?",
    on: "am|ab|bis(?:\\s+zum)?|zum|fällig(?:\\s+(?:bis(?:\\s+zum)?|am))?",
    onHere: "am|zum",
    dayArticle: "der|den|dem",
    monthEnd: "monatsende",
    endWord: "ende",
    partOf: "des",
    startWord: "anfang",
    midWord: "mitte\\s+",
    in: "in",
    few: "ein(?:em|er|en|igen)?\\s+paar|wenigen|einigen",
    nextN: "(?:in\\s+(?:den\\s+)?)?nächsten?",
    fewDays: "wenige\\s+tage",
    agoBefore: "vor",
    // "3 Tage" alone at the end is three days from today.
    bareUnit: "tage?|wochen?|monate?|jahre?|quartale?",
    holidays: [
      ["silvester|neujahrsabend", 12, 31],
      ["neujahr(?:stag)?", 1, 1],
      ["valentinstag", 2, 14],
      ["(?:tag\\s+der\\s+)?deutschen\\s+einheit", 10, 3],
    ],
    // Also a first name.
    valentin: "valentin",
    someday: "irgendwann|eines\\s+tages",
    relative: "vor|nach|ab",
    before: "vor",
    daily: "täglich|taeglich",
    weekly: "wöchentlich|woechentlich",
    monthly: "monatlich",
    onceAMonth: "einmal\\s+(?:im|pro)\\s+monat",
    yearly: "jährlich|jaehrlich",
    hourly: "stündlich|stuendlich",
    quarterly: "vierteljährlich",
    halfYearly: "halbjährlich",
    twiceMonthly: "zweimal\\s+(?:(?:im|pro)\\s+monat|monatlich)",
    twiceDaily: "zweimal\\s+(?:täglich|am\\s+tag|pro\\s+tag)",
    twiceWeekly: "zweimal\\s+(?:wöchentlich|(?:in\\s+der|pro)\\s+woche)",
    onWorkdays: "werktags|wochentags|an\\s+(?:werk|wochen)tagen",
    onDays: "an",
    // Words such as "montags" that mean every Monday.
    plural: "tags|wochs|abends",
    monthLast: "monats(?:letzten|ende)",
    onThe: "(?:immer\\s+)?am",
    ofEvery: "eines|im|in|am",
    onIn: "am|im",
    startsOn: "ab",
    after: "nach",
    fromWord: "ab|vom|von|beginnend",
    fromOn: "am|ab",
    fromThe: "vom",
    untilWord: "bis(?:\\s+zum)?|endet|enddatum",
    untilOn: "am",
    theNext: "die\\s+nächsten?",
    forWord: "für|während",
    during: "während",
    to: "bis(?:\\s+zum)?",
    clockAt: "um",
    clockNear: "ab|gegen|bis",
    oclock: "uhr",
    // "3 am Montag" is German for "3 on Monday".
    notAm:
      "montag|dienstag|mittwoch|donnerstag|freitag|samstag|sonnabend|sonntag|mo|di|mi|do|fr|sa|so|" +
      "\\d{1,2}\\.|wochenende|anfang|ende|letzten|ersten|vormittag|mittag|nachmittag|abend",
    starting: "beginnend",
    noDate: "kein(?:e[ns]?)?\\s+(?:fälligkeits)?datum|keine\\s+frist",
  },
  en: {
    days: [
      "monday",
      "tuesday",
      "wednesday",
      "thursday",
      "friday",
      "saturday",
      "sunday",
    ],
    dayShort: [
      "mon|mo",
      "tues|tue",
      "wed",
      "thurs|thur|thu",
      "fri|fr",
      "sat|sa",
      "sun",
    ],
    plainDays: "sun",
    months: [
      "january",
      "february",
      "march",
      "april",
      "may",
      "june",
      "july",
      "august",
      "september",
      "october",
      "november",
      "december",
    ],
    monthShort: [
      "jan",
      "febr?",
      "mar",
      "apr",
      "",
      "jun",
      "jul",
      "aug",
      "sept?",
      "oct",
      "nov",
      "dec",
    ],
    count: "an?|one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve",
    ordinals:
      "(?:twenty[- ]|thirty[- ])?(?:first|second|third|fourth|fifth|sixth|seventh|eighth|ninth)|" +
      "tenth|eleventh|twelfth|thirteenth|fourteenth|fifteenth|sixteenth|seventeenth|eighteenth|" +
      "nineteenth|twentieth|thirtieth",
    teen: "(?:thir|four|fif|six|seven|eigh|nine)teen",
    suffix: "st|nd|rd|th",
    numbers: [
      ["thirteen", 13],
      ["fourteen", 14],
      ["fifteen", 15],
      ["sixteen", 16],
      ["seventeen", 17],
      ["eighteen", 18],
      ["nineteen", 19],
      ["twentieth", 20],
      ["thirtieth", 30],
      ["twel", 12],
      ["eleven", 11],
      ["ten", 10],
      ["nin", 9],
      ["eight", 8],
      ["seven", 7],
      ["six", 6],
      ["fif", 5],
      ["five", 5],
      ["four", 4],
      ["thi", 3],
      ["three", 3],
      ["two", 2],
      ["second", 2],
    ],
    last: "last",
    next: "next",
    units: {
      minute: "min(?:utes?|s)?\\.?",
      hour: "hours?|hrs?",
      workday: "work\\s?days?|week\\s?days?|(?:business|biz)\\s+days?",
      day: "days?",
      week: "weeks?|wks?",
      month: "months?",
      year: "years?",
      quarter: "quarters?",
    },
    thisMonth: "month",
    dayWord: "day",
    yearWord: "year",
    every: "every|each|evr?",
    everyLead: "repeats?|on",
    other: "other",
    and: "and",
    rangeTo: "to",
    parts: {
      morning: "morning|early",
      noon: "noon|midday",
      afternoon: "afternoon",
      evening: "evening",
      night: "night",
    },
    partAt: "in\\s+the|at(?:\\s+the)?|this",
    today: "today|tod|toay|tdoay",
    tomorrow: "tomorrow|tom|tmrw|tmr",
    afterTomorrow: "day\\s+after\\s+tomorrow",
    nextDay: "(?:next|other)\\s+day",
    yesterday: "yesterday",
    nextWeek: "(?:next|coming)\\s+week",
    weekOf: "of",
    thisWeek: "(?:of\\s+)?this\\s+week",
    laterThisWeek: "later\\s+this\\s+week",
    nextMonth: "next\\s+months?",
    nextYear: "next\\s+year",
    nextQuarter: "next\\s+quarter",
    quarterWord: "quarter",
    weekend: "week\\s?end",
    inMonth: "in",
    ofMonth: "in|of",
    of: "in|of",
    article: "the",
    the: "the|this",
    on: "on|from|by|until|due|due\\s+(?:by|on)",
    onHere: "on",
    dayArticle: "the",
    endWord: "end",
    partOf: "of",
    startWord: "beginning|start",
    midWord: "mid(?:\\s|-)",
    in: "in",
    few: "(?:a\\s+)?few",
    nextN: "(?:in\\s+(?:the\\s+)?)?next",
    fewDays: "(?:a\\s+)?few\\s+days",
    agoAfter: "ago",
    holidays: [
      ["halloween", 10, 31],
      ["new\\s+year['’]?s?\\s+(?:eve|night)", 12, 31],
      ["new\\s+year['’]?s?\\s+day", 1, 1],
      ["valentine['’]?s?(?:\\s+day)?", 2, 14],
    ],
    someday: "some\\s?day",
    relative: "before|after|from",
    before: "before",
    daily: "daily|everyday",
    weekly: "weekly",
    monthly: "monthly",
    onceAMonth: "once\\s+a\\s+month",
    yearly: "yearly|annually",
    hourly: "hourly",
    quarterly: "quarterly",
    twiceMonthly: "twice\\s+a\\s+month",
    twiceDaily: "twice\\s+(?:a\\s+day|daily)",
    twiceWeekly: "twice\\s+(?:a\\s+week|weekly)",
    onWorkdays: "(?:on\\s+)?(?:week|work)\\s?days|m-f",
    plural: "days",
    onThe: "on|the|on\\s+the",
    ofEvery: "of|in",
    onIn: "on|in",
    after: "after",
    fromWord: "beginning|starting|starts?|from",
    fromOn: "on|from",
    untilWord: "until|till|through|ending|ends?|stops?",
    untilOn: "on",
    theNext: "the\\s+next|the",
    forWord: "for|during",
    during: "during",
    to: "to|until",
    clockAt: "at|@",
    clockNear: "from|by|until",
    starting: "starting|beginning",
    noDate: "no\\s+(?:due\\s+)?date",
  },
  fr: {
    // "Mon" is "my" in French, and French writes March as "mars".
    instead: ["mon", "mar"],
    days: [
      "lundi",
      "mardi",
      "mercredi",
      "jeudi",
      "vendredi",
      "samedi",
      "dimanche",
    ],
    dayShort: ["lun", "mar", "mer", "jeu", "ven", "sam", "dim"],
    // The sea, a game, a name: only a weekday next to a date or time.
    bareDays: "mar|mer|jeu|sam|dim",
    months: [
      "janvier",
      "f[ée]vrier",
      "mars",
      "avril",
      "mai",
      "juin",
      "juillet",
      "ao[uû]t",
      "septembre",
      "octobre",
      "novembre",
      "d[ée]cembre",
    ],
    monthShort: [
      "janv?",
      "f[ée]vr?",
      "",
      "avr",
      "",
      "",
      "juil",
      "",
      "sept?",
      "oct",
      "nov",
      "d[ée]c",
    ],
    count:
      "une?|deux|trois|quatre|cinq|six|sept|huit|neuf|dix|onze|douze|quinze",
    ordinals:
      "premi(?:er|[eè]re)|deuxi[eè]me|seconde?|troisi[eè]me|quatri[eè]me|cinqui[eè]me",
    suffix: "er|re|e|[eè]me",
    numbers: [
      ["premi", 1],
      ["deu", 2],
      ["seco", 2],
      ["troi", 3],
      ["quat", 4],
      ["quinz", 15],
      ["cinq", 5],
      ["six", 6],
      ["sept", 7],
      ["huit", 8],
      ["neu", 9],
      ["dix", 10],
      ["onz", 11],
      ["douz", 12],
    ],
    last: "derni(?:er|[eè]re)",
    soonAfter: "prochaine?",
    units: {
      minute: "min(?:utes?)?\\.?",
      hour: "heures?|h",
      workday: "jours?\\s+ouvr(?:[ée]|able)s?",
      day: "jours?",
      week: "semaines?",
      month: "mois",
      year: "ann[ée]es?|ans?",
      quarter: "trimestres?",
    },
    thisMonth: "mois",
    dayWord: "jour",
    every: "chaque|tou(?:te)?s\\s+les",
    and: "et",
    rangeTo: "au|à",
    rangeFrom: "du",
    parts: {
      morning: "matin(?:s|[ée]e)?",
      noon: "midi",
      afternoon: "(?:l['’])?apr[eè]s[- ]midis?",
      evening: "soir(?:s|[ée]e)?",
      night: "nuits?",
    },
    partAt: "le|ce|cet|cette|du|dans\\s+la|en|à|vers",
    today: "aujourd['’]hui",
    tomorrow: "demain",
    afterTomorrow: "apr[eè]s[- ]demain",
    nextDay: "lendemain",
    yesterday: "hier",
    nextWeek: "semaine\\s+prochaine",
    weekOf: "de\\s+la",
    thisWeek: "(?:de\\s+)?cette\\s+semaine",
    nextMonth: "mois\\s+prochain",
    nextYear: "(?:l['’])?(?:ann[ée]e\\s+prochaine|an\\s+prochain)",
    nextQuarter: "trimestre\\s+prochain",
    weekend: "week[- ]?end",
    ofMonth: "en",
    of: "de|du",
    article: "le|la",
    the: "le|la|ce|cet|cette",
    on: "pour|avant|d['’]ici|jusqu['’](?:à|au)|d[èe]s",
    dayArticle: "le",
    dayThe: "le",
    endWord: "fin",
    partOf: "de|du",
    startWord: "d[ée]but",
    midWord: "mi-|mi\\s+",
    in: "dans|d['’]ici",
    few: "quelques",
    agoBefore: "il\\s+y\\s+a",
    daily: "quotidiennement",
    weekly: "hebdomadaire(?:ment)?",
    monthly: "mensuel(?:lement)?",
    onceAMonth: "une\\s+fois\\s+par\\s+mois",
    yearly: "annuel(?:lement)?",
    onWorkdays: "en\\s+semaine",
    onThe: "le",
    ofEvery: "de",
    onIn: "le",
    after: "apr[eè]s",
    fromWord: "à\\s+partir\\s+d[eu]|d[èe]s",
    fromThe: "du",
    untilWord: "jusqu['’](?:à|au)",
    forWord: "pendant",
    during: "pendant",
    to: "au|jusqu['’]au",
    clockAt: "à",
    // "À 9 avec Paul" is a time, "à 9 euros" is not.
    afterTime: "avec|pour|chez|au|à|dans|en|le|la|les",
    clockNear: "vers|d[èe]s|avant|jusqu['’]à",
    oclock: "heures?",
    // "9h" and "14h30" are times.
    hMark: "h",
    noDate: "sans\\s+date",
  },
  es: {
    days: [
      "lunes",
      "martes",
      "mi[ée]rcoles",
      "jueves",
      "viernes",
      "s[áa]bado",
      "domingo",
    ],
    dayShort: ["lun", "mar", "mi[ée]", "jue", "vie", "s[áa]b", "dom"],
    // The sea, and an English word.
    bareDays: "mar|vie",
    months: [
      "enero",
      "febrero",
      "marzo",
      "abril",
      "mayo",
      "junio",
      "julio",
      "agosto",
      "septiembre|setiembre",
      "octubre",
      "noviembre",
      "diciembre",
    ],
    monthShort: [
      "ene",
      "feb",
      "mar",
      "abr",
      "may",
      "jun",
      "jul",
      "ago",
      "sept?|set",
      "oct",
      "nov",
      "dic",
    ],
    count:
      "un[ao]?|dos|tres|cuatro|cinco|seis|siete|ocho|nueve|diez|once|doce|quince",
    ordinals: "primer[oa]?|segund[oa]|tercer[oa]?|cuart[oa]|quint[oa]",
    suffix: "º|ª|°",
    numbers: [
      ["prim", 1],
      ["seg", 2],
      ["dos", 2],
      ["terc", 3],
      ["tres", 3],
      ["cuar", 4],
      ["cuat", 4],
      ["quinc", 15],
      ["quin", 5],
      ["cinc", 5],
      ["seis", 6],
      ["siet", 7],
      ["ocho", 8],
      ["nuev", 9],
      ["diez", 10],
      ["once", 11],
      ["doce", 12],
    ],
    last: "[uú]ltim[oa]",
    soon: "pr[oó]xim[oa]",
    soonAfter: "pr[oó]xim[oa]|que\\s+viene",
    units: {
      minute: "min(?:utos?)?\\.?",
      hour: "horas?|h",
      workday: "d[ií]as?\\s+(?:h[aá]bil(?:es)?|laborables?)",
      day: "d[ií]as?",
      week: "semanas?",
      month: "mes(?:es)?",
      year: "a[ñn]os?",
      quarter: "trimestres?",
    },
    thisMonth: "mes",
    dayWord: "d[ií]a",
    yearWord: "a[ñn]o",
    every: "cada|tod[oa]s\\s+l[oa]s",
    and: "y",
    rangeTo: "a",
    rangeFrom: "de",
    parts: {
      // "Mañana" is also tomorrow; see partBefore.
      morning: "ma[ñn]anas?",
      noon: "mediod[ií]a",
      afternoon: "tardes?",
      evening: "noches?",
      night: "madrugadas?",
    },
    partAt: "por\\s+la|de\\s+la|en\\s+la|a\\s+la|esta|al",
    // "Por la mañana" is in the morning, "mañana" alone tomorrow.
    partBefore: "la|esta|por|cada|toda",
    today: "hoy",
    tomorrow: "ma[ñn]ana",
    afterTomorrow: "pasado\\s+ma[ñn]ana",
    nextDay: "(?:al\\s+)?d[ií]a\\s+siguiente",
    yesterday: "ayer",
    nextWeek:
      "(?:la\\s+)?(?:pr[oó]xima\\s+semana|semana\\s+(?:pr[oó]xima|que\\s+viene))",
    weekOf: "de\\s+la",
    thisWeek: "(?:de\\s+)?esta\\s+semana",
    nextMonth: "pr[oó]ximo\\s+mes|mes\\s+(?:pr[oó]ximo|que\\s+viene)",
    nextYear: "pr[oó]ximo\\s+a[ñn]o|a[ñn]o\\s+(?:pr[oó]ximo|que\\s+viene)",
    nextQuarter: "pr[oó]ximo\\s+trimestre",
    weekend: "fin(?:es)?\\s+de\\s+semana|finde",
    ofMonth: "en",
    of: "de|del",
    article: "el|la",
    the: "el|este",
    on: "para|hasta|antes\\s+del?|desde",
    dayArticle: "el",
    dayThe: "el",
    endWord: "(?:a\\s+)?fin(?:al|ales)?",
    partOf: "de|del",
    startWord: "(?:a\\s+)?(?:principios|inicios?|comienzos?)",
    midWord: "(?:a\\s+)?mediados\\s+",
    in: "en|dentro\\s+de",
    few: "unos|unas|algunos|algunas|pocos|pocas",
    agoBefore: "hace",
    daily: "diariamente|a\\s+diario",
    weekly: "semanalmente",
    monthly: "mensualmente",
    onceAMonth: "una\\s+vez\\s+al\\s+mes",
    yearly: "anualmente",
    onWorkdays: "entre\\s+semana",
    onThe: "el",
    ofEvery: "de",
    onIn: "el",
    after: "despu[eé]s\\s+de",
    fromWord: "a\\s+partir\\s+del?|desde",
    fromThe: "del",
    untilWord: "hasta(?:\\s+el)?",
    forWord: "durante",
    during: "durante",
    to: "al|hasta\\s+el",
    clockAt: "a\\s+las?",
    afterTime: "con|para|en|al|de|el|la|los|las",
    clockNear: "hacia\\s+las?|desde\\s+las?|hasta\\s+las?|antes\\s+de\\s+las?",
    oclock: "horas?",
    hMark: "h",
    noDate: "sin\\s+fecha",
  },
  it: {
    // "Due" is two in Italian.
    instead: ["due"],
    days: [
      "luned[iì]",
      "marted[iì]",
      "mercoled[iì]",
      "gioved[iì]",
      "venerd[iì]",
      "sabato",
      "domenica",
    ],
    dayShort: ["lun", "mar", "mer", "gio", "ven", "sab", "dom"],
    // The sea.
    bareDays: "mar",
    months: [
      "gennaio",
      "febbraio",
      "marzo",
      "aprile",
      "maggio",
      "giugno",
      "luglio",
      "agosto",
      "settembre",
      "ottobre",
      "novembre",
      "dicembre",
    ],
    monthShort: [
      "gen",
      "feb",
      "mar",
      "apr",
      "mag",
      "giu",
      "lug",
      "ago",
      "set",
      "ott",
      "nov",
      "dic",
    ],
    count:
      "un[oa]?|un['’]|due|tre|quattro|cinque|sei|sette|otto|nove|dieci|undici|dodici|quindici",
    ordinals: "prim[oa]|second[oa]|terz[oa]|quart[oa]|quint[oa]",
    suffix: "°|º|ª",
    numbers: [
      ["prim", 1],
      ["sec", 2],
      ["due", 2],
      ["terz", 3],
      ["tre", 3],
      ["quat", 4],
      ["quar", 4],
      ["quind", 15],
      ["quin", 5],
      ["cinq", 5],
      ["sei", 6],
      ["sett", 7],
      ["ott", 8],
      ["nove", 9],
      ["diec", 10],
      ["undic", 11],
      ["dodic", 12],
    ],
    last: "(?:l['’])?ultim[oa]",
    soon: "prossim[oa]",
    soonAfter: "prossim[oa]",
    units: {
      minute: "min(?:uti|uto)?\\.?",
      hour: "or[ae]|h",
      workday: "giorn[oi]\\s+(?:lavorativ[oi]|feriali)",
      day: "giorn[oi]",
      week: "settiman[ae]",
      month: "mes[ei]",
      year: "ann[oi]",
      quarter: "trimestr[ei]",
    },
    thisMonth: "mese",
    dayWord: "giorno",
    yearWord: "anno",
    every: "ogni|tutt[ie]\\s+(?:i|gli|le)",
    and: "e|ed",
    rangeTo: "al?",
    rangeFrom: "dal?",
    parts: {
      morning: "mattin[aoe]|stamattina|stamane|domattina",
      noon: "mezzogiorno",
      afternoon: "pomerigg(?:io|i)",
      evening: "ser[ae]|stasera",
      night: "nott[ei]|stanotte",
    },
    partAt: "di|la|il|nel(?:la)?|a|questa|questo|verso",
    partClear: "stamattina|stamane|stasera|stanotte",
    tomorrowPart: "domattina",
    today: "oggi",
    tomorrow: "domani",
    afterTomorrow: "dopodomani",
    nextDay: "giorno\\s+dopo|l['’]indomani",
    yesterday: "ieri",
    nextWeek: "(?:la\\s+)?(?:prossima\\s+settimana|settimana\\s+prossima)",
    weekOf: "della",
    thisWeek: "(?:di\\s+)?questa\\s+settimana",
    nextMonth: "prossimo\\s+mese|mese\\s+prossimo",
    nextYear: "(?:l['’])?(?:prossimo\\s+anno|anno\\s+prossimo)",
    nextQuarter: "prossimo\\s+trimestre",
    weekend: "fine\\s+settimana|week[- ]?end",
    ofMonth: "in|a",
    of: "di|del",
    article: "il|la",
    the: "il|lo|questo|questa",
    on: "per|entro|prima\\s+di|fino\\s+al?",
    dayArticle: "il",
    dayThe: "il",
    endWord: "(?:a\\s+)?fine",
    partOf: "di|del",
    startWord: "(?:all['’])?inizio",
    midWord: "(?:a\\s+)?met[aà]\\s+",
    in: "tra|fra|entro",
    few: "qualche|pochi|poche",
    agoAfter: "fa",
    daily: "quotidianamente|giornalmente",
    weekly: "settimanalmente",
    monthly: "mensilmente",
    onceAMonth: "una\\s+volta\\s+al\\s+mese",
    yearly: "annualmente",
    onWorkdays: "nei\\s+giorni\\s+feriali",
    onThe: "il",
    ofEvery: "di",
    onIn: "il",
    after: "dopo",
    fromWord: "a\\s+partire\\s+dal?|dal",
    fromThe: "dal",
    untilWord: "fino\\s+al?",
    forWord: "per",
    during: "durante",
    to: "al",
    clockAt: "alle(?:\\s+ore)?|ore",
    afterTime: "con|per|al|allo|alla|in|da|dal|il|la|lo",
    clockNear: "verso\\s+le|dalle|fino\\s+alle|entro\\s+le",
    noDate: "senza\\s+data",
  },
  nl: {
    days: [
      "maandag",
      "dinsdag",
      "woensdag",
      "donderdag",
      "vrijdag",
      "zaterdag",
      "zondag",
    ],
    dayShort: ["ma", "di", "wo", "do", "vr", "za", "zo"],
    plainDays: "do|zo",
    // Also "mum".
    bareDays: "ma",
    months: [
      "januari",
      "februari",
      "maart",
      "april",
      "mei",
      "juni",
      "juli",
      "augustus",
      "september",
      "oktober",
      "november",
      "december",
    ],
    monthShort: [
      "jan",
      "feb",
      "mrt|maa",
      "apr",
      "",
      "jun",
      "jul",
      "aug",
      "sept?",
      "okt",
      "nov",
      "dec",
    ],
    count:
      "een|één|eén|twee|drie|vier|vijf|zes|zeven|acht|negen|tien|elf|twaalf",
    ordinals: "eerste|tweede|derde|vierde|vijfde",
    suffix: "ste|de|e",
    numbers: [
      ["twaa", 12],
      ["twee", 2],
      ["drie", 3],
      ["der", 3],
      ["vier", 4],
      ["vijf", 5],
      ["zes", 6],
      ["zev", 7],
      ["acht", 8],
      ["neg", 9],
      ["tie", 10],
      ["elf", 11],
    ],
    last: "laatste",
    soon: "volgende?",
    units: {
      minute: "min(?:uten|uut)?\\.?",
      hour: "uur|uren|u",
      workday: "werkdag(?:en)?|weekdag(?:en)?",
      day: "dag(?:en)?",
      week: "weken|week",
      month: "maand(?:en)?",
      year: "jaar|jaren",
      quarter: "kwarta(?:al|len)",
    },
    thisMonth: "maand",
    dayWord: "dag",
    yearWord: "jaar",
    every: "elke?|iedere?",
    // "Om de week" is every other week, "om de 3 dagen" every three days.
    everyOther: "om\\s+de",
    and: "en",
    rangeTo: "tot(?:\\s+en\\s+met)?|t/m",
    rangeFrom: "van",
    parts: {
      morning:
        "ochtends?|['’]s\\s+(?:ochtends|morgens)|vanochtend|vanmorgen|morgenochtend|morgenvroeg|vroeg",
      afternoon: "middag|['’]s\\s+middags|vanmiddag|morgenmiddag",
      evening: "avonds?|['’]s\\s+avonds|vanavond|morgenavond",
      night: "nacht|['’]s\\s+nachts|vannacht",
    },
    partAt: "in\\s+de|deze|tegen\\s+de|om",
    partClear:
      "['’]s\\s+(?:ochtends|morgens|middags|avonds|nachts)|vanochtend|vanmorgen|vanmiddag|vanavond|vannacht",
    tomorrowPart: "morgen(?:ochtend|vroeg|middag|avond)",
    today: "vandaag",
    tomorrow: "morgen",
    afterTomorrow: "overmorgen",
    nextDay: "volgende\\s+dag|dag\\s+erna",
    yesterday: "gisteren",
    nextWeek: "(?:volgende|komende)\\s+week",
    weekOf: "van",
    thisWeek: "(?:van\\s+)?deze\\s+week",
    nextMonth: "(?:volgende|komende)\\s+maand",
    nextYear: "(?:volgend|komend)\\s+jaar",
    nextQuarter: "volgend\\s+kwartaal",
    weekend: "weekend",
    ofMonth: "in",
    of: "van|in",
    article: "de|het",
    the: "de|het|deze|dit|komende?|aanstaande",
    on: "op|voor|tot|vanaf|uiterlijk",
    endWord: "eind(?:e)?",
    partOf: "van",
    startWord: "begin",
    midWord: "half\\s+|midden\\s+",
    in: "over|binnen|in",
    few: "een\\s+paar|enkele",
    agoAfter: "geleden",
    daily: "dagelijks",
    weekly: "wekelijks",
    monthly: "maandelijks",
    onceAMonth: "(?:eens|een\\s+keer)\\s+per\\s+maand",
    yearly: "jaarlijks",
    onWorkdays: "doordeweeks|op\\s+werkdagen",
    plural: "dags",
    onThe: "op(?:\\s+de)?|de",
    ofEvery: "van",
    onIn: "op",
    after: "na",
    fromWord: "vanaf",
    fromThe: "van",
    untilWord: "tot(?:\\s+en\\s+met)?|t/m",
    forWord: "gedurende",
    during: "gedurende",
    to: "tot",
    clockAt: "om",
    afterTime: "met|voor|in|bij|naar|de|het|op",
    clockNear: "rond|vanaf|tot|voor",
    oclock: "uur",
    // "Half 9" is 8:30.
    halfBefore: "half",
    noDate: "geen\\s+datum",
  },
};

// The interface language, which language.js sets. Empty where there is none.
let reading = "";
/** Reads titles in this interface language from now on. @param {string} code */
export function setInputLanguage(code) {
  reading = code;
}
// English is always read, the interface language first. German comes with an
// English or German interface and where no language is set, as before there
// were others.
/** @param {string} code */
const readIn = (code) =>
  code !== "en" && code !== "de" && Object.hasOwn(words, code)
    ? [code, "en"]
    : ["de", "en"];

/** @type {Map<string, ReturnType<typeof grammar>>} */
const grammars = new Map();
// The rules for a set of languages are made the first time they are needed.
/** @param {string} code */
function grammarFor(code) {
  const codes = readIn(code),
    key = codes.join();
  if (!grammars.has(key)) grammars.set(key, grammar(codes));
  return grammars.get(key);
}

// The alternatives of a meaning, "am|ab|bis(?:\\s+zum)?" as three.
/** @param {string} [pattern] */
function split(pattern = "") {
  const found = [""];
  let depth = 0;
  for (const c of pattern) {
    if (c === "|" && !depth) found.push("");
    else found[found.length - 1] += c;
    if (c === "(") depth++;
    if (c === ")") depth--;
  }
  return found.filter(Boolean);
}

const rx = (pattern) => new RegExp(pattern, "i");
// Finds every place, not only the first.
const all = (pattern) => new RegExp(pattern, "gi");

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
// The first day from `day` on that the rule names. A rule that names no day
// gives up after eleven years instead of searching forever.
function first(rule, day) {
  for (let left = 4018; left; left--) {
    if (fits(rule, day.getFullYear(), day.getMonth() + 1, day.getDate()))
      return day;
    day = plus(day, 1);
  }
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
function dayOfMonth(n, day) {
  // Every day from 1 to 31 comes within two months.
  for (let left = 62; left && day.getDate() !== n; left--) day = plus(day, 1);
  return day;
}

// ---- Repetitions

const rank = (item) => (+item.split("#")[0] === -1 ? 99 : +item.split("#")[0]);
// The rule as it is stored. Days that follow from the due date are left out.
function stored(repeat, on) {
  if (!on || /^\d$/.test(on)) return repeat;
  if (repeat === "monthly" && /^-1#\d$/.test(on)) return "last";
  if (repeat === "monthly" && /^\d+$/.test(on) && +on < 29) return repeat;
  if (repeat === "yearly" && /^\d+\/\d+$/.test(on) && +on.split("/")[1] < 29)
    return repeat;
  return repeat + ":" + on;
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

// All the rules for the languages in `codes`, the interface language first.
/** @param {string[]} codes */
function grammar(codes) {
  const langs = codes.map((code) => words[code]);
  const instead = langs[0].instead || [];
  // The alternatives a language gives for a meaning, without the words the
  // interface language uses for something else.
  /** @param {Language} lang @param {Meaning} [pattern] */
  const own = (lang, pattern) =>
    split(/** @type {string} */ (pattern)).filter(
      (a) =>
        // "Due by" stays English, only "due" alone is the Italian two.
        lang === langs[0] || !instead.includes(a),
    );
  // One group of all the words for a meaning. It matches nothing where no
  // language has any.
  /** @param {(lang: Language) => Meaning} pick */
  const any = (pick) => {
    const found = langs.flatMap((lang) => own(lang, pick(lang)));
    return found.length ? `(?:${found.join("|")})` : "(?!)";
  };
  /** @param {string} meaning */
  const v = (meaning) => any((lang) => lang[meaning]);

  // ---- Vocabulary

  const DAYS = any((lang) => lang.days.join("|"));
  const DAYS_SHORT = any((lang) => lang.dayShort.join("|"));
  const WEEKDAY = `(?:${DAYS}(?:['’]?s)?|${DAYS_SHORT}\\.?)`;
  const FULL_MONTH = any((lang) => lang.months.join("|"));
  const MONTH = `(?:${FULL_MONTH}|${any((lang) => lang.monthShort.join("|"))}\\.?)`;
  const YEAR = "(?:19|20|21)\\d\\d";
  const COUNT = `(?:\\d{1,4}|${v("count")})`;
  const ORDINAL_WORD = v("ordinals");
  const TEEN = v("teen");
  const SUFFIX = v("suffix");
  const ORDINAL = `(?:\\d{1,2}${SUFFIX}|${ORDINAL_WORD})`;
  const DAY_NUMBER = `(?:${ORDINAL}|${TEEN}|\\d{1,2})`;
  const LAST = v("last");
  const NEXT = v("next");
  const SOON = v("soon");
  const SOON_AFTER = v("soonAfter");
  const UNITS = ["minute", "hour", "workday", "day", "week", "month", "year"];
  /** @type {Record<string, string>} */
  const units = {};
  for (const kind of [...UNITS, "quarter"])
    units[kind] = any((lang) => lang.units[kind]);
  const WORKDAY = units.workday;
  const DAY = units.day;
  const THIS_MONTH = v("thisMonth");
  const UNIT = `(?:${Object.values(units).join("|")})`;
  const EVERY = `(?:(?:${v("everyLead")}\\s+)?${v("every")}|repeats?)`;
  const AND_WORD = v("and");
  const AND = `(?:\\s*,\\s*(?:${AND_WORD}\\s+)?|\\s*[&+]\\s*|\\s+${AND_WORD}\\s+)`;
  const PARTS = ["morning", "noon", "afternoon", "evening", "night"];
  /** @type {Record<string, string>} */
  const parts = {};
  for (const kind of PARTS) parts[kind] = any((lang) => lang.parts[kind]);
  const PART = `(?:${Object.values(parts).join("|")})`;
  const IN = v("in");
  const OF = v("of");
  const ARTICLE = v("article");
  const START = "(?:^|\\s)";
  const END = "[,;.]?(?=\\s|$)";
  const several = (item) => `${item}(?:${AND}${item})*`;

  // A word is read in the interface language first, then in English.
  const dayNames = langs.flatMap((lang) =>
    lang.days.map((full, i) => {
      const short = own(lang, lang.dayShort[i]).join("|") || "(?!)";
      return {
        n: i + 1,
        re: rx(`^(?:(?:${full})(?:['’]?s)?|(?:${short})\\.?)$`),
      };
    }),
  );
  const weekday = (word) => dayNames.find((x) => x.re.test(word))?.n ?? 0;
  const monthNames = langs.flatMap((lang) =>
    lang.months.map((full, i) => {
      const short = own(lang, lang.monthShort[i]).join("|") || "(?!)";
      return { n: i + 1, re: rx(`^(?:${full}|${short})\\.?$`) };
    }),
  );
  const month = (word) => monthNames.find((x) => x.re.test(word))?.n ?? 0;
  function number(word) {
    const digits = /^\d+/.exec(word);
    if (digits) return +digits[0];
    const w = word.toLowerCase();
    if (/^(?:twenty|thirty)/.test(w))
      return (w[1] === "w" ? 20 : 30) + number(w.slice(7));
    // The longest start wins, so "sixteenth" is not the French "six". On a
    // tie the interface language wins.
    /** @type {[string, number]} */
    let best = ["", 1];
    for (const lang of langs)
      for (const found of lang.numbers)
        if (w.startsWith(found[0]) && found[0].length > best[0].length)
          best = found;
    return best[1];
  }
  const unitNames = UNITS.concat("quarter").map((kind) => ({
    kind,
    re: rx(`^${units[kind]}$`),
  }));
  function unit(word) {
    if (/^mo$/i.test(word)) return "month";
    return unitNames.find((x) => x.re.test(word))?.kind ?? "year";
  }

  // ---- Dates

  const plainDay = rx(`^${v("plainDays")}\\.?$`);
  const bareDay = rx(`^${v("bareDays")}\\.?$`);
  // "Do", "So" and "sun" are also plain words, so they need a hint.
  function isWeekday(word, c) {
    // "Fr. Müller" is a person.
    if (/^fr\.$/i.test(word) && /^\s+\p{Lu}/u.test(c.after)) return false;
    // "Mar" is also the sea and "Sam" a name, even after "para" or "voor" or
    // before the period that ends a sentence.
    if (bareDay.test(word)) return c.whole || c.beside;
    if (!plainDay.test(word) || c.strong || c.whole) return true;
    if (c.beside) return true;
    return (
      /^[A-Z]/.test(word) &&
      (word.endsWith(".") || (c.tail && !/(?:^|\s)to\s*$/i.test(c.before)))
    );
  }
  // "3#1" for the third Monday, "3#w" for the third working day, "3" for the 3rd.
  function monthday(n, dayName, isWorkday) {
    if (!n || n > 31) return null;
    if (isWorkday) return n > 23 ? null : n + "#w";
    if (!dayName) return String(n);
    return n > 5 ? null : (n === 5 ? -1 : n) + "#" + weekday(dayName);
  }

  const WITH_WEEKDAY = `(?:${WEEKDAY}\\s*,?\\s+(?:${v("dayArticle")}\\s+)?)?`;
  const WEEKEND = v("weekend");
  const partBefore = rx(`(?:^|\\s)${v("partBefore")}\\s*$`);
  const PART_WORD = rx(`^${PART}$`);

  // [pattern, what it means]. The second gets the groups, today and the place
  // of the match: `strong` after a word like "on", `tail` at the end of the
  // title, `whole` as the only text, `beside` next to a time, `before` and
  // `after` as the text around it. It returns null when the words mean something else.
  /** @type {[body: string, read: (g: string[], day: any, place?: any) => any][]} */
  const dateRules = [
    [
      `(${v("today")})`,
      // "Tod" and "Tom" are names and nouns, "tod" and "tom" short forms.
      (g, day) => (/^(?:Heu|HEU|Tod|TOD)$/.test(g[0]) ? null : when(day)),
    ],
    [
      `(${v("tomorrow")})`,
      (g, day, c) =>
        /^(?:M|T)(?:or|om|OR|OM)$/.test(g[0]) ||
        (PART_WORD.test(g[0]) && partBefore.test(c.before))
          ? null
          : when(plus(day, 1)),
    ],
    // "Morgenavond" is tomorrow evening.
    [`(${v("tomorrowPart")})`, (g, day) => ({ day: plus(day, 1), part: g[0] })],
    [v("afterTomorrow"), (g, day) => when(plus(day, 2))],
    [v("nextDay"), (g, day, c) => (loose(c) ? when(plus(day, 1)) : null)],
    [v("yesterday"), (g, day) => when(plus(day, -1))],
    [
      `${v("nextWeek")}(?:\\s+(${WEEKDAY}))?`,
      (g, day) =>
        when(plus(day, 8 - iso(day) + (g[0] ? weekday(g[0]) - 1 : 0))),
    ],
    [
      `(${WEEKDAY})\\s+(?:${v("weekOf")}\\s+)?${v("nextWeek")}`,
      (g, day) => when(plus(day, 7 - iso(day) + weekday(g[0]))),
    ],
    [v("laterThisWeek"), (g, day) => when(plus(day, 2))],
    [
      v("nextMonthStart"),
      (g, day) => when(at(day.getFullYear(), day.getMonth() + 2, 1)),
    ],
    [v("nextMonth"), (g, day) => when(plusMonths(day, 1))],
    [v("nextYearStart"), (g, day) => when(at(day.getFullYear() + 1, 1, 1))],
    [v("nextYear"), (g, day) => when(plusMonths(day, 12))],
    [v("nextQuarter"), (g, day) => when(plusMonths(day, 3))],
    [
      `(${ORDINAL})\\s+${v("quarterWord")}`,
      (g, day) =>
        number(g[0]) > 4 ? null : when(monthStart(number(g[0]) * 3 - 2, day)),
    ],
    [
      `(?:(${NEXT}|${SOON})\\s+)?${WEEKEND}(\\s+${SOON_AFTER})?`,
      (g, day) => when(plus(nextWeekday(day, 6), g[0] || g[1] ? 7 : 0)),
    ],
    [
      // "Next Monday" is a week later, "lundi prochain" the coming one.
      `(?:(${NEXT})\\s+|(${SOON})\\s+)?(${several(WEEKDAY)})(?:\\s+${v("thisWeek")}|\\s+(${SOON_AFTER}))?`,
      (g, day, c) => {
        const words = g[2].split(rx(AND));
        const hint = g[0] || g[1] || g[3];
        if (!hint && words.length < 2 && !isWeekday(g[2], c)) return null;
        const found = words.map((w) => nextWeekday(day, weekday(w)));
        const nearest = found.reduce((a, b) => (b < a ? b : a));
        return { day: plus(nearest, g[0] ? 7 : 0), roll: 7 };
      },
    ],
    [
      `(?:(${ORDINAL})|${LAST})\\s+(?:(${WEEKDAY})|(${WORKDAY}))(?:\\s+${OF}\\s+(?:${ARTICLE}\\s+)?(?:(${MONTH})|${THIS_MONTH}))?`,
      (g, day, c) => {
        const n = g[0] ? number(g[0]) : -1;
        if (!g[1] && !g[0] && !g[3] && !loose(c)) return null;
        const item = monthday(n, g[1], g[2]);
        if (!item) return null;
        return when(
          first(
            g[3] ? `yearly:${month(g[3])}/${item}` : "monthly:" + item,
            day,
          ),
        );
      },
    ],
    [
      `(${WEEKDAY})\\s+(${ORDINAL})\\s+${v("inMonth")}\\s+(${MONTH})`,
      (g, day) => {
        const item = monthday(number(g[1]), g[0]);
        return item && when(first(`yearly:${month(g[2])}/${item}`, day));
      },
    ],
    [
      `${LAST}\\s+${v("ofMonth")}\\s+(${MONTH})`,
      (g, day, c) =>
        loose(c) ? when(first(`yearly:${month(g[0])}/-1`, day)) : null,
    ],
    [
      `${LAST}\\s+${v("dayWord")}(\\s+${OF}\\s+(?:${ARTICLE}\\s+)?(?:(${MONTH})|(${v("yearWord")})|${THIS_MONTH}))?`,
      (g, day, c) => {
        if (!g[0] && !loose(c)) return null;
        const m = g[1] ? month(g[1]) : g[2] ? 12 : 0;
        return when(first(m ? `yearly:${m}/-1` : "monthly:-1", day));
      },
    ],
    [v("monthEnd"), (g, day) => when(first("monthly:-1", day))],
    [
      `${v("endWord")}\\s+(?:${v("partOf")}\\s+(?:${ARTICLE}\\s+)?)?(?:(${MONTH})|${THIS_MONTH})`,
      (g, day) =>
        when(first(g[0] ? `yearly:${month(g[0])}/-1` : "monthly:-1", day)),
    ],
    [
      `${v("startWord")}\\s+(?:${v("partOf")}\\s+)?(${MONTH})`,
      (g, day) => when(monthStart(month(g[0]), day)),
    ],
    [
      `${v("midWord")}(?:${v("partOf")}\\s+)?(${MONTH})`,
      (g, day) => exact(15, month(g[0]), 0, day),
    ],
    [
      `${WITH_WEEKDAY}(\\d{1,2})\\.(\\d{1,2})(?:(\\.)(${YEAR}|\\d\\d)?)?`,
      (g, day, c) => {
        if (
          !g[2] &&
          (!loose(c) || +g[1] > 12 || +g[0] > 31 || !+g[1] || !+g[0])
        )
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
      `${WITH_WEEKDAY}(${DAY_NUMBER})(?:\\s+(?:${OF}\\s+)?|[-/])(${MONTH})(?:,?\\s+(?:${OF}\\s+)?(${YEAR}))?`,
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
      `(${WEEKDAY}),?\\s+(?:${v("dayArticle")}\\s+)?(\\d{1,2})${SUFFIX}`,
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
      `(${ORDINAL})(?:\\s+${OF}\\s+(?:${ARTICLE}\\s+)?${THIS_MONTH})?`,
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
    // "Le 15" at the end is the 15th.
    [
      `${v("dayThe")}\\s+(\\d{1,2})`,
      (g, day, c) =>
        c.tail && +g[0] && +g[0] < 32 ? when(dayOfMonth(+g[0], day)) : null,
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
      `(?:${IN}\\s+\\+?|\\+\\s*)(?:(${COUNT})|${v("few")})\\s*(${UNIT}|mo)`,
      (g, day) => ({ amount: g[0] ? number(g[0]) : 3, unit: unit(g[1]), day }),
    ],
    [
      `${v("nextN")}\\s+(${COUNT})\\s*(${UNIT})`,
      (g, day) => ({ amount: number(g[0]), unit: unit(g[1]), day }),
    ],
    [v("fewDays"), (g, day, c) => (loose(c) ? when(plus(day, 3)) : null)],
    [
      `(?:-(\\d{1,4})\\s*(${UNIT})|(${COUNT})\\s*(${UNIT})\\s+${v("agoAfter")}|${v("agoBefore")}\\s+(${COUNT})\\s*(${UNIT}))`,
      (g, day) => {
        const what = unit(g[1] || g[3] || g[5]);
        return /hour|minute/.test(what)
          ? null
          : when(shift(day, -number(g[0] || g[2] || g[4]), what));
      },
    ],
    [
      `(${COUNT})\\s*(${v("bareUnit")})`,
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
    ...langs.flatMap((lang) =>
      (lang.holidays || []).map(
        ([name, m, d]) =>
          /** @type {[string, (g: string[], day: any) => any]} */ ([
            `(?:${name})`,
            fixed(m, d),
          ]),
      ),
    ),
    [
      v("valentin"),
      (g, day, c) =>
        loose(c) &&
        !/(?:^|\s)(?:für|mit|von|bei|an|und|for|with|to|and)\s*$/i.test(
          c.before,
        )
          ? fixed(2, 14)(g, day)
          : null,
    ],
    ["memorial\\s+day", (g, day) => when(first("yearly:5/-1#1", day))],
    [
      `${v("ofMonth")}\\s+(${MONTH})`,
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
    [v("someday"), (g, day) => when(plusMonths(day, 2))],
  ];

  const THE = `(?:${v("the")}\\s+)?`;
  const ON = v("on");
  const dates = dateRules.map(([body, read]) => ({
    search: all(`${START}(?:(${ON})\\s+|at\\s+)?${THE}${body}${END}`),
    // The same date right at the start, after words such as "until".
    here: rx(`^()(?:${v("onHere")}\\s+)?${THE}${body}${END}`),
    read,
  }));
  const TO = v("to");
  const RELATIVE = rx(
    `${START}(?:(?:${IN}|${TO})\\s+|\\+\\s*)?(${COUNT})\\s*(${UNIT})\\s+(${v("relative")})\\s+`,
  );
  const BEFORE = rx(`^${v("before")}`);

  // ---- Repetitions

  const SPEC = `(?:(?:${ORDINAL}|${LAST}|\\d{1,2})(?:\\s+(?:${WEEKDAY}|${WORKDAY}|${DAY}))?)`;
  const specParts = all(
    // The whole word, because the Italian "giorno" starts like "gio", Thursday.
    `(${ORDINAL}|${LAST}|\\d{1,2})(?:\\s+(?:(${WEEKDAY})|(${WORKDAY})|(${DAY})))?(?=[\\s,&+]|$)`,
  );
  // "Le 15 et le dernier jour" repeats the article.
  const SPECS = `${SPEC}(?:${AND}(?:${v("onThe")}\\s+)?${SPEC})*`;
  const RANGE_TO = v("rangeTo");
  // "Du lundi au vendredi", only in front of a range.
  const RANGE_FROM = `(?:${v("rangeFrom")}\\s+(?=${WEEKDAY}\\s+${RANGE_TO}\\s))?`;
  const RANGE = `(?:${RANGE_FROM}${WEEKDAY}(?:\\s*[-–]\\s*${WEEKDAY}|\\s+${RANGE_TO}\\s+${WEEKDAY})?|${WORKDAY}|${WEEKEND}s?)`;
  const RANGES = `${RANGE}(?:${AND}(?:${EVERY}\\s+)?${RANGE})*`;
  const YEARLY_DATE = `(?:${SPEC}\\s+(?:${OF}\\s+)?${MONTH}|${MONTH}\\s+(?:the\\s+)?(?:${ORDINAL}|\\d{1,2})|\\d{1,2}\\.\\d{1,2}\\.?|\\d{1,2}/\\d{1,2})`;
  const yearlyParts = all(
    `(${SPEC})\\s+(?:${OF}\\s+)?(${MONTH})|(${MONTH})\\s+(?:the\\s+)?(${ORDINAL}|\\d{1,2})|(\\d{1,2})[./](\\d{1,2})`,
  );
  const YEARLY = `(?:${v("yearly")}|recurring)`;
  const SECOND = v("other");
  const SECOND_EVERY = v("secondEvery");
  const MONTHLY = v("monthly");
  const ON_THE = v("onThe");
  const OF_EVERY = v("ofEvery");
  const ON_IN = v("onIn");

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
  const weekend = rx(`^${WEEKEND}s?$`);
  // The days as in the stored rule, or null if a word is not a weekday.
  function weekdays(text) {
    const found = new Set();
    // "Tot en met" holds "en", the Dutch "and", so ranges are joined first.
    const joined = text
      .replace(all(`(?:^|(?<=\\s))${RANGE_FROM}`), "")
      .replace(all(`\\s*[-–]\\s*|\\s+${RANGE_TO}\\s+`), "-");
    for (const part of joined.split(rx(AND))) {
      const word = part.replace(rx(`^${EVERY}\\s+`), "");
      if (rx(`^${WORKDAY}$`).test(word))
        [1, 2, 3, 4, 5].forEach((n) => found.add(n));
      else if (weekend.test(word)) found.add(6);
      else {
        const ends = word.split("-").map((w) => weekday(w));
        if (ends.includes(0)) return null;
        const [from, to] = ends;
        for (let n = from; found.add(n) && to && n !== to;) n = (n % 7) + 1;
      }
    }
    return [...found].sort().join(",");
  }
  const times = (word) =>
    !word ? 1 : rx(`^${SECOND}$`).test(word) ? 2 : number(word);
  const named = (pattern, rule) => [
    `(?:(?:repeats?|every|${v("again")})\\s+)?${pattern}`,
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
        if (
          g[0] &&
          what === "day" &&
          (n === 1 || /(?:st|nd|rd|th)$/i.test(g[0]))
        )
          return monthday(n) && { repeat: "monthly", on: String(n) };
        // "Every 3rd working day" counts within the month, see below.
        if (g[0] && what === "workday" && !rx(`^${SECOND_EVERY}`).test(g[0]))
          return null;
        return cycle(n, what);
      },
    ],
    [
      `${v("everyOther")}\\s+(?:(${COUNT})\\s+)?(${UNIT})`,
      (g) => cycle(g[0] ? number(g[0]) : 2, unit(g[1])),
    ],
    named(v("daily"), { repeat: "daily" }),
    named(v("weekly"), { repeat: "weekly" }),
    named(`(?:${MONTHLY}|${v("onceAMonth")})`, { repeat: "monthly" }),
    named(v("yearly"), { repeat: "yearly" }),
    named(v("hourly"), { repeat: "hourly" }),
    named(v("quarterly"), { repeat: "monthly", interval: 3 }),
    named(v("halfYearly"), { repeat: "monthly", interval: 6 }),
    named("bi(?:\\s|-)?daily", { repeat: "daily", interval: 2 }),
    named("(?:bi(?:\\s|-)?weekly|fortnightly|every\\s+fortnight)", {
      repeat: "weekly",
      interval: 2,
    }),
    named("bi(?:\\s|-)?monthly", { repeat: "monthly", interval: 2 }),
    named(v("twiceMonthly"), { repeat: "daily", interval: 15 }),
    named(v("twiceDaily"), { repeat: "hourly", interval: 12, twice: true }),
    [
      v("twiceWeekly"),
      (g, day) => ({
        repeat: "weekly",
        on: [iso(day), ((iso(day) + 2) % 7) + 1].sort().join(","),
      }),
    ],
    named(v("onWorkdays"), { repeat: "weekdays" }),
    named(
      `(?:(?:${v("onDays")}\\s+)?${WORKDAY}\\s+(?:of\\s+)?${EVERY}\\s+${THIS_MONTH}|(?:${MONTHLY}|${EVERY}\\s+${THIS_MONTH})\\s+${v("onDays")}\\s+${WORKDAY})`,
      { repeat: "weekdays" },
    ),
    named("(?:on\\s+)?weekends", { repeat: "weekly", on: "6" }),
    named("all\\s+weekend", { repeat: "weekly", on: "6,7" }),
    [
      `(${EVERY}\\s+)?(?:(${SECOND}|${SECOND_EVERY})\\s+|(${NEXT})\\s+)?(${RANGES})`,
      (g) => {
        const plural = `${START}\\S*${v("plural")}$`;
        const often = g[3].split(rx(AND)).every((w) => rx(plural).test(w));
        const range = rx(
          `^${RANGE_FROM}${WEEKDAY}(?:\\s*[-–]|\\s+${RANGE_TO}\\s)`,
        ).test(g[3]);
        const days = weekdays(g[3]);
        if (!days || (!g[0] && (g[1] || g[2] || !(often || range))))
          return null;
        return {
          ...onDays(days),
          interval: g[1] ? 2 : 1,
          skip: !!(g[1] || g[2]),
        };
      },
    ],
    [
      `(${RANGES})\\s+recurring`,
      (g) => (weekdays(g[0]) ? onDays(weekdays(g[0])) : null),
    ],
    [
      `${EVERY}\\s+(${WEEKDAY})\\s+(${ORDINAL})(?:\\s+${v("ofMonth")}\\s+(${MONTH}))?`,
      (g) => {
        const item = monthday(number(g[1]), g[0]);
        if (!item) return null;
        return g[2]
          ? { repeat: "yearly", on: month(g[2]) + "/" + item }
          : { repeat: "monthly", on: item };
      },
    ],
    [
      `${EVERY}\\s+(${RANGES})\\s+${v("ofMonth")}\\s+(${MONTH})`,
      (g, day) => {
        const m = month(g[1]),
          now = m === day.getMonth() + 1 ? day : monthStart(m, day),
          days = weekdays(g[0]);
        if (!days) return null;
        return {
          ...onDays(days),
          start: now,
          until: first("monthly:-1", now),
        };
      },
    ],
    [
      `${EVERY}\\s+(${SPECS})(\\s+(?:(?:${OF}|of\\s+each)\\s+(?:${ARTICLE}\\s+)?)?${THIS_MONTH})?`,
      (g, day, c) => {
        if (!g[1] && !rx(AND).test(g[0])) {
          // Only a number, as in "every 5 pages".
          if (rx(`^(?:\\d+|${ORDINAL_WORD})$`).test(g[0]) && !c.tail)
            return null;
          // "Every 3rd day" and "jeden zweiten Montag" are intervals.
          if (rx(`^${ORDINAL}\\s+${DAY}$`).test(g[0])) return null;
          if (rx(`^${SECOND_EVERY}\\S*\\s`).test(g[0])) return null;
        }
        const on = monthdays(g[0]);
        return on && { repeat: "monthly", on };
      },
    ],
    [
      `(?:${EVERY}\\s+(?:(${COUNT}|${ORDINAL}|${SECOND})\\s+)?${units.month}|${MONTHLY})\\s+${ON_THE}\\s+(${SPECS})`,
      (g) => {
        const on = monthdays(g[1]);
        return on && { repeat: "monthly", on, interval: times(g[0]) };
      },
    ],
    [
      `(?:${ON_THE}\\s+)?(${SPECS})\\s+(?:${OF_EVERY}\\s+)?(?:${EVERY}\\s+${THIS_MONTH}|recurring)`,
      (g) => {
        const on = monthdays(g[0]);
        return on && { repeat: "monthly", on };
      },
    ],
    [
      `(?:${ON_THE}\\s+)?(${SPECS})\\s+(?:${OF_EVERY}\\s+)?${EVERY}\\s+(${MONTH})`,
      (g) => {
        const on = monthdays(g[0]);
        if (!on) return null;
        const days = on.split(",").map((item) => month(g[1]) + "/" + item);
        return { repeat: "yearly", on: days.join(",") };
      },
    ],
    named(
      `(?:${EVERY}\\s+${v("monthLast")}|(?:${ON_THE}\\s+)?${v("endWord")}\\s+(?:(?:${v("partOf")}|${OF_EVERY})\\s+)?${EVERY}\\s+${THIS_MONTH})`,
      { repeat: "monthly", on: "-1" },
    ),
    [
      `(?:${EVERY}\\s+(?:(?:(${COUNT}|${ORDINAL}|${SECOND})\\s+)?${units.year}\\s+(?:${ON_IN}\\s+)?(?:${ARTICLE}\\s+)?)?|${v("yearly")}\\s+(?:(?:${ON_IN}|${v("startsOn")})\\s+)?(?:${ARTICLE}\\s+)?)(${several(YEARLY_DATE)})`,
      (g) => {
        const on = yearlyDays(g[1]);
        return on && { repeat: "yearly", on, interval: times(g[0]) };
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
    [
      `${EVERY}\\s+(${v("morningNoun")}|${PART})`,
      (g) => ({ repeat: "daily", part: g[0] }),
    ],
    [
      `${v("after")}\\s+(${COUNT})\\s*(${UNIT})`,
      (g) => {
        const rule = cycle(number(g[0]), unit(g[1]));
        return rule && { ...rule, fromDone: true };
      },
    ],
  ].map(([body, read]) => ({
    search: all(`${START}()${body}(?:\\s+${v("again")})?${END}`),
    read,
  }));

  const FROM = all(
    `${START}(?:${AND_WORD}\\s+)?${v("fromWord")}\\s+(?:${v("fromOn")}\\s+)?`,
  );
  const UNTIL = all(
    `${START}(?:(?:${AND_WORD}|${v("with")})\\s+)?${v("untilWord")}\\s+(?:${v("untilOn")}\\s+)?`,
  );
  const SPAN = `\\s+(?:${v("theNext")}\\s+)?(${COUNT})\\s*(${UNIT})${END}`;
  const FOR = rx(`${START}(?:${AND_WORD}\\s+)?${v("forWord")}${SPAN}`);
  const DURING = rx(`${START}${v("during")}${SPAN}`);
  // "From ... to ..." and "5 May to 10 May". "From" alone works with any date.
  const NAMED_DATE = `(?:(?:${ORDINAL}|\\d{1,2})\\s+${MONTH}|${MONTH}\\s+(?:${ORDINAL}|\\d{1,2}))`;
  const BETWEEN = all(
    `${START}(?:from\\s+|(?:${v("fromThe")}\\s+)?(?=${NAMED_DATE}\\s+${TO}\\s))`,
  );
  const UNTIL_NEXT = rx(`^\\s+${TO}\\s+`);
  const ENDING = all(`${START}ending\\s+`);

  // ---- Times

  const HOUR = "([01]?\\d|2[0-4])";
  const NOT_GERMAN_AM = `(?!\\s+${v("notAm")}(?:\\s|\\.|$))`;
  const CLOCK_AT = v("clockAt");
  const CLOCK_NEAR = v("clockNear");
  const clear = rx(`^${CLOCK_AT}$`);
  // "Over 3 uur" is in three hours, "9 uur" nine o'clock.
  const afterIn = rx(`(?:^|\\s)${IN}\\s*$`);
  const isUnit = rx(`^${UNIT}$`);
  // "Elke 2 uur" is every two hours, "elke dag om 2 uur" is at two.
  const afterEvery = rx(`(?:^|\\s)${EVERY}\\s*$`);
  // In French, Spanish, Italian and Dutch "à 9 euros" is an amount. After the
  // interface language's own word for "at" an hour alone is a time only before
  // the end, a capital, a word that starts a phrase or something the parser
  // reads as a date, a repetition or a part of the day. German and English
  // read it as a time anyway, as does "at" with any interface.
  const guarded = langs[0].afterTime ? rx(`^(?:${langs[0].clockAt})$`) : null;
  const wordAfter = /^\s+\p{Ll}/u;
  const amountAfter = /^\s*[\p{Sc}%‰]/u;
  const phraseAfter = rx(`^${v("afterTime")}(?=\\s|$)`);
  // Whether a rule matches right at the start of `rest`.
  const startsWith = (search, rest) => {
    search.lastIndex = 0;
    return search.exec(rest)?.index === 0;
  };
  function goesOn(rest) {
    return (
      phraseAfter.test(rest) ||
      dates.some((rule) => rule.here.test(rest)) ||
      repeatRules.some((rule) => startsWith(rule.search, rest)) ||
      startsWith(partRule, rest)
    );
  }
  const timeRules = [
    [
      `(?:(${EVERY})\\s+)?(?:(${CLOCK_AT}|${CLOCK_NEAR})\\s*)?${HOUR}(?:([:.h-])([0-5]\\d)m?|(h))?` +
        `(?:\\s*(${v("oclock")}|p\\.?\\s?m\\.?|(?<=\\d)a\\.?m\\.?|a\\.?\\s?m\\.?${NOT_GERMAN_AM}|o['’]?clock)|([ap]))?(?:\\s+sharp)?`,
      (g, day, c) => {
        const named = g[6] || (g[7] && (g[1] || /p/i.test(g[7])));
        if (g[7] && !named) return null;
        if (g[3] === "-" && !g[6]) return null;
        if (!named && g[3] !== ":" && !clear.test(g[1] || "")) return null;
        if (g[6] && isUnit.test(g[6])) {
          if (afterIn.test(c.before)) return null;
          if (!g[1] && !g[3] && (g[0] || afterEvery.test(c.before)))
            return null;
        }
        if (guarded?.test(g[1] || "") && !named && !g[3] && !g[5]) {
          if (amountAfter.test(c.after)) return null;
          if (wordAfter.test(c.after) && !goesOn(c.after.trimStart()))
            return null;
        }
        const half = /^[ap]/i.exec(g[6] || g[7] || "")?.[0].toLowerCase();
        return { h: +g[2], min: +(g[4] || 0), half, every: !!g[0] };
      },
    ],
    [
      `${CLOCK_AT}\\s*([01]\\d|2[0-3])([0-5]\\d)(?:\\s*${v("oclock")})?`,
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
    [
      `(?:(${CLOCK_AT}|${CLOCK_NEAR})\\s*)?${HOUR}\\s?${v("hMark")}(?:\\s?([0-5]\\d)(?!\\s+${MONTH}${END}))?`,
      (g, day, c) =>
        !g[0] &&
        (afterIn.test(c.before) || (!g[2] && afterEvery.test(c.before)))
          ? null
          : { h: +g[1], min: +(g[2] || 0) },
    ],
    [
      `(?:${CLOCK_AT}\\s+)?${v("halfBefore")}\\s+(1[0-2]|[1-9])`,
      (g) => ({ h: +g[0] - 1 || 12, min: 30 }),
    ],
  ].map(([body, read]) => ({
    // "Apr 11@12:30" has no space in front of the time.
    search: all(
      `(?:^|\\s|(?<=\\d)(?=@))()(?:${v("starting")}\\s+)?${body}${END}`,
    ),
    read,
  }));

  const partRule = rx(`${START}(?:(${v("partAt")})\\s+)?(${PART})${END}`);
  const partClear = rx(`^${v("partClear")}$`);
  const partTail = rx(`^${v("partTail")}$`);
  const isPart = (kind, also = "(?!)") => rx(`^(?:${parts[kind]}|${also})$`);
  const morning = isPart("morning", v("morningNoun")),
    noon = isPart("noon"),
    evening = isPart("evening"),
    night = isPart("night");
  function partHour(part) {
    if (morning.test(part)) return 9;
    if (evening.test(part)) return 19;
    return night.test(part) ? 22 : 12;
  }
  // "8 in the evening" is 20:00.
  function inPart(h, part) {
    const usual = partHour(part);
    if (h < 1 || h > 11 || usual === 9) return h;
    if (usual === 22) return h < 6 ? h : h + 12;
    return noon.test(part) && h > 3 ? h : h + 12;
  }

  const NO_DATE = rx(`${START}${v("noDate")}${END}`);
  const BANG = rx(`${START}${EVERY}!\\s`);

  return {
    dates,
    RELATIVE,
    BEFORE,
    repeatRules,
    FROM,
    UNTIL,
    FOR,
    DURING,
    BETWEEN,
    UNTIL_NEXT,
    ENDING,
    timeRules,
    partRule,
    partClear,
    partTail,
    partHour,
    inPart,
    NO_DATE,
    BANG,
    number,
    unit,
  };
}

export function parseTask(
  raw,
  projects,
  now = new Date(),
  sections = [],
  selectedProject = 0,
  people = [],
) {
  const {
    dates,
    RELATIVE,
    BEFORE,
    repeatRules,
    FROM,
    UNTIL,
    FOR,
    DURING,
    BETWEEN,
    UNTIL_NEXT,
    ENDING,
    timeRules,
    partRule,
    partClear,
    partTail,
    partHour,
    inPart,
    NO_DATE,
    BANG,
    number,
    unit,
  } = grammarFor(reading);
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
  const bang = BANG.exec(text);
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
      to = UNTIL_NEXT.exec(rest),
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
  let part = rule?.part;
  if (!start && !noDate) {
    let found = longest(dates, today);
    const m = RELATIVE.exec(text);
    const base =
      m &&
      dateHere(text.slice(m.index + m[0].length).replace(/^\s+/, ""), today);
    if (base && !/hour|minute/.test(unit(m[2]))) {
      const n = number(m[1]) * (BEFORE.test(m[3]) ? -1 : 1);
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
      part ||= meant.part;
    }
  }

  if (!part && !noDate) {
    const m = partRule.exec(text),
      where = m && place(m);
    if (
      m &&
      (where.strong ||
        partClear.test(m[2]) ||
        // "12pm Mittag" already says which half of the day it is.
        (!time?.half && (where.beside || (where.tail && partTail.test(m[2])))))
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
    // A rule that names no day is not stored.
    invalid ||= !fits(
      named,
      day.getFullYear(),
      day.getMonth() + 1,
      day.getDate(),
    );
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
