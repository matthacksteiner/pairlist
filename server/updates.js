import own from "../public/release-notes.json" with { type: "json" };

// The release notes on main, which is what an update installs.
export const SOURCE =
  "https://raw.githubusercontent.com/matthacksteiner/pairlist/main/public/release-notes.json";

/** The newest entry this server has. The web app compares it with its own. */
export const RELEASE = own[0].id;

const HOUR = 3600000,
  DAY = 24 * HOUR;

/** Only what the web app shows, newest first. @param {any} list @returns {Note[]} */
function checked(list) {
  const text = (x) => typeof x === "string" && x.length > 0 && x.length <= 300;
  if (
    !Array.isArray(list) ||
    !list.every((x) => Number.isSafeInteger(x?.id) && text(x.en) && text(x.de))
  )
    throw new Error("Unexpected release notes");
  return list
    .map(({ id, en, de }) => ({ id, en, de }))
    .sort((a, b) => b.id - a.id);
}

// Finds the entries this server lacks. It asks at most once a day, an hour after a failure, and keeps the answer.
// An empty address turns it off.
/** @param {Db} db @param {string} url */
export function setup({ exec, run, one }, url, notes = own) {
  exec(
    "CREATE TABLE IF NOT EXISTS published(id INTEGER PRIMARY KEY CHECK(id=1),next INTEGER,notes TEXT)",
  );
  const newest = notes[0].id;
  const saved = () =>
    /** @type {{ next: number, notes: string } | undefined} */ (
      one("SELECT next,notes FROM published")
    );
  /** @param {number} next @param {string} list */
  const save = (next, list) =>
    run("INSERT OR REPLACE INTO published VALUES(1,?,?)", next, list);
  /** @param {number} now @returns {Promise<Note[]>} */
  return async function look(now) {
    if (!url) return [];
    const last = saved();
    // A time further away than a day comes from a clock that was wrong.
    if (!last || now >= last.next || last.next > now + DAY) {
      // Saved first, so a second question does not ask as well.
      save(now + HOUR, last?.notes ?? "[]");
      try {
        // Workers know no redirect "error".
        const response = await fetch(url, {
          redirect: "manual",
          signal: AbortSignal.timeout(5000),
        });
        if (!response.ok) throw new Error("Status " + response.status);
        save(now + DAY, JSON.stringify(checked(await response.json())));
      } catch {
        // Offline, or no release notes at this address. The next try is in an hour.
      }
    }
    return JSON.parse(saved().notes).filter((x) => x.id > newest);
  };
}
