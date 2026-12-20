# Share text and links to Pairlist (Android)

## Intent

Pairlist should show up in Android's share sheet. Sharing a link or a piece of text from any app opens the new-task sheet over that app, already filled in. One tap on save adds the task, and the user is back in the app they shared from. Date, project or title can still be changed before saving.

## Goals

- Pairlist appears in the share sheet for `text/plain` (links and plain text).
- The new-task sheet opens over the sharing app, not the full Pairlist app.
- Shared content is split into a title and notes.
- After save or cancel, the user is back in the sharing app.
- Works with a server account and in local mode, online and offline (the save goes through the existing queue).

## Non-goals

- Images, files and other MIME types. They come later and need attachments on a new task.
- Adding shared content as a comment to an existing task.
- Saving without the sheet.
- `ACTION_SEND_MULTIPLE`, direct-share targets or shortcuts in the share sheet.

## Anti-goals

- Words in a shared page title must not silently turn into a due date, project or label.
- Opening the full app, or leaving Pairlist in the recent apps list after a share.

## Approaches

1. **Own translucent activity with the existing editor (chosen).** A new exported activity, `ShareTask`, styled like `ScheduleTask` (sheet theme, own task affinity, excluded from recents). It reads the intent, builds a draft task and shows the existing `Editor` composable for a new task. Reuses title parsing, chips, project and date pickers, saving and the offline queue. The sheet sits over the sharing app, as requested.
2. **Route through `PairActivity` with a new `Launch` kind.** Least new code, but it opens the whole app and the user lands in Pairlist after saving instead of the app they shared from. Rejected: the user picked the sheet over the other app.
3. **A separate small form.** Duplicates the editor and loses date and project choices. Rejected.

## Design

Manifest: `ShareTask` with an intent filter for `android.intent.action.SEND`, category `DEFAULT`, `mimeType="text/plain"`. Label is the app name, so the share sheet shows "Pairlist" with the current launcher icon. Attributes as `ScheduleTask`: `taskAffinity=""`, `excludeFromRecents="true"`, theme `Theme.Pairlist.Sheet`.

Activity: reads appearance and theme like `ScheduleTask`, initialises `Repo`, gets its own `PairModel` via `viewModels()`, sets `model.draft` to the shared draft and renders `Editor(model, state, null, draft, ::finish, …)` inside `PairTheme`. The editor already closes itself once its save is done, so the activity finishes after the save, not before.

Splitting the shared content (a pure function, unit tested):

- Inputs: `EXTRA_SUBJECT` and `EXTRA_TEXT`, both trimmed; missing counts as empty.
- If the subject is non-empty: title = subject, notes = text, unless the text equals the subject.
- Else if the text has one line: title = text, notes empty.
- Else: title = first non-blank line, notes = the rest, trimmed.
- Title whitespace is collapsed to single spaces.
- A title longer than 300 characters (the limit on both backends) is cut to 300, and the uncut title (the whole subject, or the whole line it came from) goes to the top of the notes, above the rest, so a long URL, subject or paragraph is kept whole.
- Notes are cut to 4000 characters (the limit on both backends).
- Nothing usable (both empty): finish at once without a sheet.

Target: a new Inbox task with no due date (`newTaskFor(View.Inbox, today)`).

Exact title: the sheet opens with "Use exact title" already ticked, so a one-tap save keeps the shared words as they are and does not read them as date, project or labels. Unticking it parses the title as usual. The project, section and label chips type a token into the title and switch to normal parsing, as they do in the regular sheet; the marks in the title and the "Use exact title" box then show what was read. This needs `Editor` to accept the initial value of `literal` for a new task.

The rest of the editor stays as it is, including pasting an image into the notes.

No data to show: after `Repo.init`, if `Repo.state` is still empty and the user is signed in (`Repo.status.signedIn`), call `Repo.refresh()` once. If there is still no state (no account set up yet, server not reachable without a cached snapshot, or a startup error), a toast says to open Pairlist first, and the activity finishes. The shared text is not kept. This covers both a server account and local mode, since `Repo.init` already refreshes local mode.

## Docs and tests

- Unit test for the split function in `mobile/androidApp/src/test/kotlin/app/pairlist/`, including the 300-character title and the 4000-character notes.
- Manual check on a device or emulator, sharing from Chrome and from a plain-text app (for example a notes app): Pairlist appears in the share sheet; with Pairlist not running (cold start) and running; the sheet opens over the sharing app; one-tap save adds the task to the Inbox; changing project and date before saving works; cancel adds nothing; after save and after cancel the sharing app is in front again and Pairlist does not show up as an extra entry in recent apps.
- `docs/user-guide.md`: one line in the Android part about sharing text and links to Pairlist.
- `README.md` feature list if it names Android entry points; check when building.
- New UI string (the sign-in toast) in all `values*` locales.

## Left to the builder

- Exact name of the split function and where it lives (next to `Launch.kt` is fine).
- How `Editor` gets the initial `literal` value (a parameter with a default keeps other callers unchanged).
- Whether `ShareTask` shares helpers with `ScheduleTask` or repeats the few lines (repeating is fine).
