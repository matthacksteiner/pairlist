# Select several tasks (Android)

Status: approved on 2026-12-23.

## Intent

Deleting, completing, rescheduling or moving many tasks takes several taps per task in the Android app. The user wants to do it once for all of them, above all when deleting many tasks. The browser already has such a selection; the app gets its own way into it.

## Goals

- Pick any number of tasks in a list and complete, date, move or delete them in one step.
- Works with a server and in local mode, online and offline.

## Non-goals

- Starting the selection by holding a task. Holding keeps lifting it for moving, nothing else.
- Swiping a row. That is a separate change after this one.
- Priority, labels and assignment for several tasks. They can follow in the same bar.
- The browser on phones.

## Anti-goals

- Deleting without a question: a deleted task cannot be brought back.
- A tap that completes or opens a task while tasks are being selected.

## Approaches

1. **Menu entry only (chosen by the user).** "Select tasks" in the three-dot menu of the list. Easy to find, and no gesture gets a second meaning.
2. **Menu entry and holding a task.** Letting go without moving would select it. Faster, but holding would then mean two things. Rejected by the user.
3. **Delete button behind a swipe.** Swipe, tap and confirm for every single task, so it does not help with many.

## Design

```
┌─────────────────────────────────────┐
│ ✕  3 selected                   All │
│ [✓] Buy milk                        │
│ [✓] Return the bottles              │
│ [ ] Call grandma                    │
│ [✓] Pay the bill                    │
├─────────────────────────────────────┤
│ Complete    Date    Move    Delete  │
└─────────────────────────────────────┘
```

**Start.** "Select tasks" is an entry in the menu of a project, the Inbox and Today. Upcoming, Calendar, Filters and Search have no menu yet and get one with this entry. It is missing while the list is empty.

**While selecting**

- The top row shows a cross, the number of selected tasks and "All". "All" takes every task the list shows; when all are selected it clears them.
- A square box takes the place of the check circle, so selected does not look like completed. A tap anywhere on the row toggles it. The fold arrow keeps working.
- The action bar replaces the navigation bar. The plus button is hidden and holding a task does nothing.
- With nothing selected the actions are disabled.
- The cross, Back and a change of view end the selection. So does an action once it has been carried out; a cancelled question or picker keeps it.
- Tasks that leave the list, for example through a sync, leave the selection.

**Actions.** A subtask whose parent is selected too is not handled twice.

| Action | What happens | Afterwards |
| --- | --- | --- |
| Complete | Completes the open tasks with their subtasks. Recurring ones move to their next date. Disabled if only completed tasks are selected. | Message with **Undo**, which reopens the completed tasks. Recurring ones stay on their next date, as today. |
| Date | The date choices of the task sheet, including no date. Every selected task gets the day. | Message with **Undo** |
| Move | The project and section list of the task sheet. Subtasks go along. | Message with **Undo** |
| Delete | Asks once: "Delete 12 tasks permanently?", or with the number of subtasks that go along. | No undo |

Completed tasks can be selected as well, so they can be cleared out together.

**Moving with subtasks.** (Added while planning.) The server, the app's local backend and both offline previews refuse to move a task with subtasks to another project today, also from the task sheet and the browser. They have to take the subtasks along first: same project and section, and an assignee who is not in the new project is removed, like for the task itself.

**Writing.** Each action goes through one `Repo.writeAll`, so all changes are queued together and also work offline. Moving uses `movedTo`, deleting uses `deletion` for every topmost task.

**Accessibility.** Rows are announced as checkboxes with their state, and the number of selected tasks is announced when it changes. Touch targets are 48dp.

## Left to the builder

- Where the selection lives, as long as it survives a rotation.
- How the date and project pages of the task sheet are shared with the bar.
- What the message says if the server refuses some of the changes. It must not claim success for those.

## Done when

- Unit tests cover the topmost tasks of a selection, the payloads of all four actions and undo.
- The new strings exist in all six languages.
- `docs/user-guide.md` describes the selection.
- The Android tests and lint, `pnpm run check` and `pnpm run test:cloudflare` pass.
