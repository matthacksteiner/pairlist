// The language of the interface. The code holds the English text, which is
// also what shows when a translation is missing. Every other language has a
// file in lang/ that maps the English text to its own; only the one in use is
// loaded.

import { setInputLanguage } from "./input.js";

/** The languages to choose from, each named in its own words. */
export const languages = {
  en: "English",
  de: "Deutsch",
  fr: "Français",
  es: "Español",
  it: "Italiano",
  nl: "Nederlands",
};

/** @param {string | null | undefined} code */
const known = (code) => !!code && Object.hasOwn(languages, code);

export let lang = "en";
/** @type {Words} */
let words = {};
let rules = new Intl.PluralRules("en");
let ordinals = new Intl.PluralRules("en", { type: "ordinal" });

let asked = 0;
// True when this language applied, false when a later choice came first.
/** @param {string | null | undefined} next */
async function use(next) {
  const turn = ++asked;
  let code = next && known(next) ? next : "en";
  /** @type {Words} */
  let loaded = {};
  // A file that cannot be loaded, offline before it was cached, leaves the
  // app in English instead of stopping it.
  if (code !== "en")
    loaded = await import(`./lang/${code}.js`).then(
      (/** @type {{ default: Words }} */ file) => file.default,
      () => ((code = "en"), {}),
    );
  // Only the language chosen last applies.
  if (turn !== asked) return false;
  words = loaded;
  rules = new Intl.PluralRules(code);
  ordinals = new Intl.PluralRules(code, { type: "ordinal" });
  lang = code;
  // Dates typed into a title are read in this language too.
  setInputLanguage(code);
  if (globalThis.document) document.documentElement.lang = lang;
  return true;
}

/** Switches the interface and remembers the choice. @param {string} next */
export async function setLanguage(next) {
  if ((await use(next)) && known(next)) localStorage.setItem("language", next);
}

// The saved choice, otherwise the first language of the browser that is here.
await use(
  globalThis.localStorage?.getItem("language") ||
    (navigator.languages?.length ? navigator.languages : [navigator.language])
      .map((tag) => tag.slice(0, 2).toLowerCase())
      .find(known),
);

/** @param {string} text @param {Record<string, string | number>} [values] */
const fill = (text, values) =>
  values
    ? text.replace(/\{(\w+)\}/g, (all, name) =>
        Object.hasOwn(values, name) ? String(values[name]) : all,
      )
    : text;

/**
 * The text in the language of the app. `{name}` in the text takes the value of
 * that name. When the same English words mean two things, the key names the
 * meaning first in lowercase words, "repeat|Never"; that part does not show.
 * Other text with "|", such as a project name in a finished message, stays.
 * @param {string} text @param {Record<string, string | number>} [values]
 */
export function L(text, values) {
  const own = Object.hasOwn(words, text) ? words[text] : null;
  return fill(
    typeof own === "string" ? own : text.replace(/^[a-z ]+\|/, ""),
    values,
  );
}

/**
 * A count with its noun, "{n} tasks". A language file gives the forms of its
 * language under the English plural, so languages with more than two forms
 * get them all.
 * @param {number} n @param {string} one @param {string} other
 * @param {Record<string, string | number>} [values]
 */
export function plural(n, one, other, values) {
  const own = Object.hasOwn(words, other) ? words[other] : null;
  const text =
    own && typeof own === "object"
      ? (own[rules.select(n)] ?? own.other)
      : n === 1
        ? one
        : other;
  return fill(text, { n, ...values });
}

/**
 * A number as an ordinal, "3rd". A language file gives its forms under "{n}th",
 * one per ordinal form of the language; most need only `other`. A day of the
 * month asks with `date` for "date|{n}th", because some languages write it as a
 * plain number there: "le 15", but "le 3e jeudi".
 * @param {number} n @param {"date"} [kind]
 */
export function ordinal(n, kind) {
  const key = kind ? kind + "|{n}th" : "{n}th";
  const own = Object.hasOwn(words, key)
    ? words[key]
    : Object.hasOwn(words, "{n}th")
      ? words["{n}th"]
      : null;
  const forms =
    own && typeof own === "object"
      ? own
      : { one: "{n}st", two: "{n}nd", few: "{n}rd", other: "{n}th" };
  return fill(forms[ordinals.select(n)] ?? forms.other, { n });
}
