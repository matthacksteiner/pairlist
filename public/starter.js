// A new account made in the browser starts with a few tasks in the inbox that
// explain the basics. They are ordinary tasks: complete or delete them.

/** The username a registration in this browser just created. */
export const STARTER = "pairlist-starter";

/**
 * Whether to add the starter tasks now. The marker is removed on every call,
 * so an interruption can lose the starter tasks but never add them twice.
 * @param {Pick<Storage, "getItem" | "removeItem">} storage
 * @param {string} name The signed-in account.
 * @param {number} taskCount Tasks the account has, open and completed.
 * @param {number} pending Changes still waiting in the offline queue.
 */
export function takeStarter(storage, name, taskCount, pending) {
  const marked = storage.getItem(STARTER);
  if (marked === null) return false;
  storage.removeItem(STARTER);
  return marked === name && taskCount === 0 && pending === 0;
}

/**
 * The starter tasks, top first.
 * @param {(text: string, values?: Record<string, string | number>) => string} L
 * @param {{ voice: boolean, first: boolean, push: boolean }} o What this
 *   account and browser can use: voice input, invitations (only the first
 *   account invites) and reminders.
 * @returns {{ title: string, notes: string }[]}
 */
export function starterTasks(L, { voice, first, push }) {
  const tasks = [
    {
      title: L("Complete a task by clicking its circle"),
      notes: L(
        "Starter tasks do not come back once you complete or delete them.",
      ),
    },
    {
      title: L("Type a whole task in one line"),
      notes: L(
        "Try “{example}”: the day sets the date, the time sets a reminder, p1 makes it urgent and the rest is the title. Add # and the name of a project to file it there.",
        { example: L("tomorrow 8am Buy milk p1") },
      ),
    },
  ];
  if (voice)
    tasks.push({
      title: L("Speak several tasks at once"),
      notes: L(
        "Hold the plus button on your phone or click the microphone, say everything, check the list and add it all.",
      ),
    });
  if (first)
    tasks.push({
      title: L("Invite someone and share a project"),
      notes: L(
        "Open your account and choose Invite partner. Once they have registered, share a project with their username.",
      ),
    });
  if (push)
    tasks.push({
      title: L("Turn on reminders"),
      notes: L(
        "Open your account and choose Enable reminders, so reminders reach this browser. A task reminds you when it has a time.",
      ),
    });
  return tasks;
}
