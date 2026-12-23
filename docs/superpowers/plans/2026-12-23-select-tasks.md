# Select Several Tasks (Android) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** In the Android app, pick any number of tasks in a list and complete, date, move or delete them in one step.

**Architecture:** First the backends learn to take subtasks along when a task moves to another project. Then pure functions and suspend functions in `TaskActions.kt` turn a set of tasks into one `Repo.writeAll`. The selection is a nullable set of ids in `PairModel`; `Main` switches its top row, bottom bar and rows while it is set, and a new file `Selection.kt` holds the bar, the two pickers, the question and the message.

**Tech Stack:** Kotlin, Jetpack Compose, Material 3, JUnit; JavaScript on Node and Cloudflare Workers for Task 1.

**Spec:** `docs/superpowers/specs/2026-12-23-select-tasks-design.md`

## Global Constraints

- The selection starts only from the menu entry "Select tasks". Holding a task keeps lifting it, nothing else.
- Deleting always asks once and offers no undo.
- Tabs for indentation in Kotlin, XML and CSS; JavaScript as Prettier formats it.
- No mention of any other product in code, comments, strings, docs, test names and commit messages.
- New strings go into all six `mobile/androidApp/src/main/res/values*/strings.xml` (en, de, es, fr, it, nl).
- Sizes only from `Tokens`. Touch targets are at least 48dp.
- Plain functions, no new abstractions beyond those named here.
- Commit on a feature branch, not on `main`. Commit messages end with the attribution line of the session.
- Android checks run in `mobile/`: `./gradlew :shared:testAndroidHostTest :androidApp:testDebugUnitTest :androidApp:lintDebug`. Web and server checks run in the root: `pnpm run check` and `pnpm run test:cloudflare`.

## Review Focus

- A completed parent and its open subtask are both selected: Complete still completes the subtask (Task 2).
- A selected subtask is moved to the project and section it is already in: it stays below its parent (Task 2).
- A selected task disappears or is folded away before the action: it leaves the selection, so nothing unseen is deleted (Task 3).
- The server refuses one task of several: an error is shown, no success message, and the others still go through (Task 2).
- A recurring task is among the completed ones: Undo reopens the others and does not fail because of it (Task 2).

---

### Task 1: Moving a task to another project takes its subtasks along

**Files:**
- Modify: `server/app.js` (branch `a === "save"`: the check at 1161-1165, the section cascade and `positions` at 1244-1255)
- Modify: `mobile/shared/src/commonMain/kotlin/app/pairlist/shared/local/Tasks.kt` (`save`: line 256 and lines 288-291)
- Modify: `public/offline.js` (the section cascade at 205-216 and `below` of a queued entry), `public/app.js` (`move`)
- Modify: `mobile/shared/src/commonMain/kotlin/app/pairlist/shared/Offline.kt` (`apply`, the `oldSection != task.section` block, and `below` in `enqueue`)
- Modify: `docs/user-guide.md` (the sentence on moving a task, line 24)
- Test: `mobile/shared/src/commonTest/resources/cases/tasks.json` (run by both `test/cases.test.js` and `CasesTest.kt`), `test/contract.test.js`, `test/offline.test.js`, `mobile/shared/src/commonTest/kotlin/app/pairlist/shared/OfflineTest.kt`

**Interfaces:**
- Produces: `save` on a task with another `p` succeeds with subtasks. On a changed `p` every descendant gets the task's `p`, `u` and `section`, `v + 1`, and keeps `assigned` only if that person may be assigned in the new project (the set the server already checks for `b.assigned`), otherwise `0`. A change of only the section keeps touching nothing but `section` and `v`. The reply stays `{ id, v }`.

- [ ] **Step 1: Write the failing tests**

- `tasks.json`, case "moving a task to another project takes its subtasks along": create a project, a parent, a child and a grandchild in the inbox, save the parent with the project's id and `v: 1`. Expected state: all three have the new `p`, child and grandchild still have their `parent` and `v: 2`.
- `contract.test.js`, "moving a task out of a shared project frees subtasks of people who are not in the new one": parent and child in a shared project, the child assigned to the partner; the owner moves the parent to a private project. Assert `child.p === target.id`, `child.assigned === 0`, `child.v === 2`, and that the partner's `state` no longer lists either task.
- `offline.test.js` and `OfflineTest.kt`, next to the tests for section moves: after a queued move of the parent, the preview shows the child with the new `p`, `v` one higher and `assigned` 0 for a person outside the new project, and a following queued save of the child with that `v` is accepted. A second test: the move is refused with 400, and the queued save of the child is dropped with it while a save of an unrelated task stays.
- `contract.test.js`, "changing only the section keeps the assignee of subtasks": in a shared project, the child stays assigned to the partner, has the new section and `v: 2`.

- [ ] **Step 2: Run them to see them fail**

Run: `node --test test/cases.test.js test/contract.test.js test/offline.test.js`
Expected: the new tests fail, the first two with "Move or delete subtasks first".

Run in `mobile/`: `./gradlew :shared:testAndroidHostTest`
Expected: FAIL in `CasesTest` and `OfflineTest`.

- [ ] **Step 3: Implement**

- Remove the subtask check for a changed `p` in both backends. The check for `delete` stays, and so does its message.
- With a changed `p`, one statement sets `p`, `u`, `section`, `assigned` and `v=v+1` for the tree; `u` is the value the task itself was saved with. With only a changed `section`, the statement of today stays as it is. Never both, so `v` rises once.
- On a changed `p`, delete `positions` of the whole tree and the `assigned` notices of subtasks that lost their assignee.
- Give the two previews the same rule, with the people of the target project from the state.
- Both queues record the subtasks in the entry's `below` when a `save` changes `p`, so that `independentQueue` drops later writes to them if the move is refused.
- `move` in `public/app.js` keeps the subtasks as they were. Its undo restores the roots first and then `assigned` of every subtask that lost its assignee, on top of the subtask as it is by then.

- [ ] **Step 4: Run the checks**

Run: `pnpm run check && pnpm run test:cloudflare`, and in `mobile/` `./gradlew :shared:testAndroidHostTest`
Expected: PASS

- [ ] **Step 5: Add "Its subtasks go along." to the sentence on moving a task in `docs/user-guide.md` and commit**

`Take subtasks along when a task moves to another project`

---

### Task 2: Actions on several tasks

**Files:**
- Modify: `mobile/androidApp/src/main/kotlin/app/pairlist/TaskActions.kt`
- Modify: `mobile/androidApp/src/main/kotlin/app/pairlist/ui/TaskSheet.kt` (`dates()` uses `onDay`, `projects()` moves and undoes with `moveAll` and `unmoveAll`, so a single move restores the assignees of subtasks too)
- Test: `mobile/androidApp/src/test/kotlin/app/pairlist/TaskActionsTest.kt`, `mobile/androidApp/src/test/kotlin/app/pairlist/RepoTest.kt`

**Interfaces:**
- Consumes: `taskPayload`, `movedTo`, `deletion`, `descendants`, `Repo.writeAll`; Task 1 for moves with subtasks.
- Produces:
  - `fun topmost(all: List<Task>, picked: List<Task>): List<Task>`: `picked` without tasks that have an ancestor in `picked`, in the same order.
  - `fun onDay(task: Task, day: String): Task`: sets `due`; an empty day also clears `repeat` and `until`.
  - `suspend fun completeAll(ids: Set<Long>): List<Long>`: completes the topmost of the open tasks, returns the ids Undo can reopen.
  - `suspend fun reopenAll(ids: List<Long>)`
  - `suspend fun changeAll(ids: Set<Long>, next: Task.() -> Task): List<Task>`: saves every task that `next` changes, returns them as they were.
  - `suspend fun moveAll(ids: Set<Long>, to: Project?, section: String): List<Task>`: moves the topmost tasks that are not already in that project and section, returns them and their subtasks as they were.
  - `suspend fun undateAll(before: List<Task>)`: puts back `due`, `repeat` and `until`.
  - `suspend fun unmoveAll(before: List<Task>)`: puts back `p`, `section`, `parent` and `assigned`.
  - `fun deletions(state: State, ids: Set<Long>): List<JsonObject>` and `suspend fun deleteAll(payloads: List<JsonObject>)`

- [ ] **Step 1: Write the failing pure tests in `TaskActionsTest`**

```kotlin
@Test fun subtasksOfPickedTasksAreNotHandledTwice() {
	val all = listOf(Task(1), Task(2, parent = 1), Task(3, parent = 2), Task(4))
	assertEquals(listOf(1L, 4L), topmost(all, listOf(all[0], all[2], all[3])).map { it.id })
	assertEquals(listOf(3L), topmost(all, listOf(all[2])).map { it.id })
}

@Test fun noDayEndsTheRepetition() {
	val weekly = task.copy(due = "2026-12-23", repeat = "weekly:3", until = "2027-01-31")
	assertEquals(weekly.copy(due = "2026-12-24"), onDay(weekly, "2026-12-24"))
	assertEquals(weekly.copy(due = "", repeat = "", until = ""), onDay(weekly, ""))
}

@Test fun deletionsNameEverySubtaskOnce() {
	val state = State(Me(1, "Me"), tasks = listOf(Task(1, v = 2), Task(2, parent = 1), Task(3, v = 5)))
	assertEquals(listOf("""{"id":1,"v":2,"below":[2]}""", """{"id":3,"v":5,"below":[]}"""), deletions(state, setOf(1, 2, 3)).map { it.toString() })
}
```

- [ ] **Step 2: Write the failing tests in `RepoTest`**

Give these tests a server of their own, `start(state: State)`, that keeps a `State` and answers each write with the shared rules: it puts the write through `enqueue` on an empty `Record` with that state as `base`, which checks versions and named subtasks, and takes over the `preview`. That way subtasks, versions and removed assignees behave as in Task 1. A toggle of an open task with a `repeat` whose `until` is not reached moves `due` on instead and replies with `next`. It lists every write in `sent`, and `refuse: Long?` makes it answer 409 "Task changed. Reopen it to see the latest version." for that id. The existing tests and their server stay as they are.

- `completingSeveralSendsEachTopmostOpenTaskOnce`: completed parent A with open child B, open parent C with open child D, all four picked. Toggles sent: B and C. Returned: B, C.
- `aRecurringTaskThatMovedOnIsNotOfferedForUndo`: one plain and one daily task. Returned: only the plain one.
- `theLastDateOfARecurringTaskCanBeUndone`: a daily task whose `until` is its `due`, so the reply has no `next`. Returned, and `reopenAll` opens it.
- `aRecurringTaskWaitingOfflineIsNotOfferedForUndo`: the same daily task with `fail = 503`. Not returned.
- `changingSeveralLeavesUnchangedOnesOut`: two tasks, one already on the day. One save sent, one task returned; `undateAll` puts `due`, `repeat` and `until` back and keeps a title that was changed in between.
- `movingToTheSamePlaceKeepsSubtasksWhereTheyAre`: a picked subtask already in the target project and section. No save sent, `parent` unchanged.
- `movingSeveralCanBeUndone`: a parent with a child assigned to someone outside the target. After `moveAll` and `unmoveAll`, parent and child have their old `p`, `section`, `parent` and `assigned`, and notes changed in between are kept. A second subtask that was assigned to someone else after the move keeps that person.
- `aRefusedTaskIsReportedAndTheOthersGoThrough`: three tasks, the second refused. `deleteAll` throws `ApiError`; after `Repo.refresh()` the first and third are gone, the second is still there and nothing is pending.
- `aSubtaskAddedAfterTheQuestionIsNotDeleted`: `deletions` are made, then the task gets a subtask. `deleteAll` throws `ApiError` and both are still there.
- `severalChangesWaitTogetherOffline`: with `fail = 503`, `deleteAll` for two tasks leaves two pending entries and both tasks gone from `Repo.state`.

- [ ] **Step 3: Run them to see them fail**

Run in `mobile/`: `./gradlew :androidApp:testDebugUnitTest --tests '*TaskActionsTest' --tests '*RepoTest'`
Expected: FAIL, unresolved references.

- [ ] **Step 4: Implement the functions**

- Each action is one `writeAll`, built from the state it hands in, except `deleteAll`: it sends the payloads made from the state the question was asked about, so a subtask added meanwhile makes the server refuse instead of being deleted unseen.
- `completeAll` filters open tasks before `topmost`. It returns the ids whose reply has no `next`. A task with a `repeat` counts only when nothing is pending afterwards: a reply made offline does not tell whether it moved on.
- `reopenAll` shares its body with `reopen`.
- `undateAll` and `unmoveAll` put only their own fields back on the task as it is by then, and skip tasks that are gone or have no difference. `unmoveAll` writes the moved tasks first and their subtasks in a second `writeAll`, because the first one raises the version of the subtasks. A subtask gets only its `assigned` back, and only while it has nobody assigned: someone assigned since the move stays.

- [ ] **Step 5: Run the tests and commit**

Run: the command of Step 3. Expected: PASS

`Add actions on several tasks to the Android app`

---

### Task 3: The selection in the list

**Files:**
- Modify: `mobile/androidApp/src/main/kotlin/app/pairlist/PairModel.kt`
- Modify: `mobile/androidApp/src/main/kotlin/app/pairlist/ui/Main.kt`, `ui/TaskRow.kt`, `ui/ProjectMenu.kt`
- Create: `mobile/androidApp/src/main/kotlin/app/pairlist/ui/Selection.kt`
- Create: `mobile/androidApp/src/main/res/drawable/ic_list_checks.xml` (24 grid, stroke 2 like `ic_check_check.xml`; paths `m3 17 2 2 4-4`, `m3 7 2 2 4-4`, `M13 6h8`, `M13 12h8`, `M13 18h8`)
- Modify: all six `strings.xml`
- Test: `mobile/androidApp/src/test/kotlin/app/pairlist/SelectionTest.kt`

**Interfaces:**
- Produces:
  - `PairModel.selected: Set<Long>?`, null while nothing is being selected. Setting `view` to another view and `account()` set it to null. It lives in the ViewModel, so it survives a rotation.
  - `fun toggled(selected: Set<Long>, id: Long): Set<Long>`, `fun allOrNone(selected: Set<Long>, listed: List<Long>): Set<Long>` and `fun kept(selected: Set<Long>, listed: List<Long>): Set<Long>` in `Selection.kt`
  - `TaskRow(…, picked: Boolean? = null, pick: () -> Unit = {})`, null outside a selection
  - `@Composable fun SelectionTitle(count: Int, all: () -> Unit, close: () -> Unit)`

- [ ] **Step 1: Write the failing tests**

```kotlin
class SelectionTest {
	@Test fun aTapAddsAndRemoves() {
		assertEquals(setOf(1L, 2L), toggled(setOf(1), 2))
		assertEquals(emptySet(), toggled(setOf(1), 1))
	}

	@Test fun allTakesTheListAndThenClearsIt() {
		assertEquals(setOf(1L, 2L), allOrNone(setOf(1), listOf(1, 2)))
		assertEquals(emptySet(), allOrNone(setOf(1, 2), listOf(1, 2)))
	}

	@Test fun whatLeavesTheListLeavesTheSelection() {
		assertEquals(setOf(2L), kept(setOf(1, 2), listOf(2, 3)))
	}
}
```

Run in `mobile/`: `./gradlew :androidApp:testDebugUnitTest --tests '*SelectionTest'`
Expected: FAIL, unresolved references.

- [ ] **Step 2: Implement the three functions and `PairModel.selected`; run the test again**

Expected: PASS

- [ ] **Step 3: Add the menu entry**

`ProjectMenu` and `ViewMenu` take `select: (() -> Unit)?` and show "Select tasks" with `ic_list_checks` when it is not null. In `ViewMenu`, `DoneAndHistory` stays limited to Inbox and Today. Upcoming, Calendar, Filters and Search get a `ViewMenu` too, but only while `select` is not null, so the menu is never empty. `select` is null while the list shows no task. It clears the focus and sets `model.selected = emptySet()`.

- [ ] **Step 4: Switch the list while selecting**

In `Main`, `listed` is the ids of the task rows the list shows: `live` plus the shown part of `finished`, both after folding. An effect on `listed` applies `kept`.

- Top row: `SelectionTitle` replaces title, avatars, star, bell and menu: cross, count as a polite live region, "All". The line below and the search field stay.
- Rows: `picked` is `task.id in selected`. The row is `toggleable` with `Role.Checkbox`, and a Material `Checkbox` without its own click takes exactly the space of the check button, so titles do not shift. The fold arrow keeps working.
- No `reorderable`, no `movable` actions, no plus button, and no add and delete buttons in section headings.
- `BackHandler` closes the selection before any other back action.

- [ ] **Step 5: Add the strings**

| Name | en | de | es | fr | it | nl |
| --- | --- | --- | --- | --- | --- | --- |
| `ui_select_tasks` | Select tasks | Aufgaben auswählen | Seleccionar tareas | Sélectionner des tâches | Seleziona attività | Taken selecteren |
| `ui_all` | All | Alle | Todas | Toutes | Tutte | Alle |
| `ui_count_selected` (plurals, one / other) | %d selected | %d ausgewählt | %d seleccionada / %d seleccionadas | %d sélectionnée / %d sélectionnées | %d selezionata / %d selezionate | %d geselecteerd |

- [ ] **Step 6: Run the Android checks, try it and commit**

Run: the Android checks from Global Constraints. Expected: PASS

On a device or emulator: start from the menu of a project, Today, Upcoming and Search; tap rows, fold a parent with a selected subtask (the count drops), rotate (the selection stays), press Back (it ends), hold a row (nothing lifts).

`Select several tasks from the list menu on Android`

---

### Task 4: The action bar

**Files:**
- Modify: `mobile/androidApp/src/main/kotlin/app/pairlist/ui/Selection.kt`, `ui/Main.kt`, `ui/TaskSheet.kt`, `PairModel.kt`
- Modify: all six `strings.xml`, `docs/user-guide.md`

**Interfaces:**
- Consumes: everything Task 2 and Task 3 produce.
- Produces:
  - In `TaskSheet.kt`: `@Composable internal fun DayChoices(due: String, clear: Boolean, set: (String) -> Unit)`, the four days and "No date", used by `DateChoices`; `@Composable internal fun PlaceChoices(state: State, here: Task?, move: (Project?, String) -> Unit)`, the list from `projects()`, used by the task sheet.
  - In `PairModel`: `class Done(val text: (Resources) -> String, val undo: (suspend () -> Unit)?)`, `var done by mutableStateOf<Done?>(null)`, consumed once like `completed`, and `var acting by mutableStateOf(false)`.
  - In `Selection.kt`: `SelectionBar(…)` and `DoneMessage(model, host, message)`.

- [ ] **Step 1: Extract `DayChoices` and `PlaceChoices`; the task sheet looks and behaves as before**

Run in `mobile/`: `./gradlew :androidApp:testDebugUnitTest`. Expected: PASS

- [ ] **Step 2: Build the bar and its sheets**

- `SelectionBar` stands in a `NavigationBar` container in place of the tabs. Four buttons with `Role.Button`, icon above label: Complete (`ic_check`), Date (`ic_calendar`), Move (`ic_folder_input`), Delete (`ic_trash2`, `Tokens.danger`). All are disabled with nothing selected, Complete also when every selected task is completed.
- Date opens a sheet with `DayChoices(due = the day all share or "", clear = any has a day)` and "Another day…", which opens `WhenPicker` with `AskTime.No`.
- Move opens a sheet with `PlaceChoices(here = null)`.
- Delete shows `ConfirmEdit`. Opening it makes the `deletions` once and remembers them; the question counts these payloads and the subtasks they name, and confirming sends exactly them. After a rotation the question is made anew from the state by then, count included.
- Which sheet or question is open is `rememberSaveable`. Closing one without a choice keeps the selection.

- [ ] **Step 3: Run the actions**

An action runs through `model.change`, so an error is shown and the list refreshes either way. Meanwhile `model.acting` is true and the bar is disabled, so a second tap cannot repeat it. Once it returns, it sets `model.selected = null` and `model.done`; an action that changed nothing sets no `done`. The effect that applies `kept` pauses while `acting`, because the list already hides tasks whose write is still on its way. So after an error the tasks still in the list stay selected. `DoneMessage` shows the text with Undo, which runs through `model.change` too. Complete without anything to reopen has no Undo. Delete shows no message. Complete gives the same haptic as the check circle.

- [ ] **Step 4: Add the strings (plurals one / other)**

| Name | en | de |
| --- | --- | --- |
| `ui_another_day` | Another day… | Anderer Tag … |
| `ui_count_completed` | Task completed / %d tasks completed | Aufgabe erledigt / %d Aufgaben erledigt |
| `ui_count_dated` | Date changed / Date of %d tasks changed | Datum geändert / Datum von %d Aufgaben geändert |
| `ui_count_moved` | Task moved to %2$s / %1$d tasks moved to %2$s | Aufgabe wurde in %2$s verschoben / %1$d Aufgaben wurden in %2$s verschoben |
| `ui_delete_count` | Delete task permanently? / Delete %d tasks permanently? | Aufgabe endgültig löschen? / %d Aufgaben endgültig löschen? |
| `ui_delete_count_with` | Delete task with %2$s permanently? / Delete %1$d tasks with %2$s permanently? | Aufgabe mit %2$s endgültig löschen? / %1$d Aufgaben mit %2$s endgültig löschen? |

| Name | es | fr | it | nl |
| --- | --- | --- | --- | --- |
| `ui_another_day` | Otro día… | Autre jour… | Altro giorno… | Andere dag… |
| `ui_count_completed` | Tarea completada / %d tareas completadas | Tâche terminée / %d tâches terminées | Attività completata / %d attività completate | Taak voltooid / %d taken voltooid |
| `ui_count_dated` | Fecha cambiada / Fecha de %d tareas cambiada | Date modifiée / Date de %d tâches modifiée | Data modificata / Data di %d attività modificata | Datum gewijzigd / Datum van %d taken gewijzigd |

For `ui_count_moved`, `ui_delete_count` and `ui_delete_count_with` take es, fr, it and nl from the entries "{n} tasks moved to {place}", "Delete {n} tasks permanently?" and "Delete {n} tasks with {subtasks} permanently?" in `public/lang/`.

- [ ] **Step 5: Describe it in `docs/user-guide.md`**

In the line on the task menu, after the sentences on Android: "To change several tasks at once on Android, choose **Select tasks** in the menu at the top of a list, tap the tasks and pick **Complete**, **Date**, **Move** or **Delete** below. The first three offer **Undo**; recurring tasks that moved on to their next date stay there."

- [ ] **Step 6: Run all checks, try it and commit**

Run: the Android checks, `pnpm run check` and `pnpm run test:cloudflare`. Expected: PASS

On a device or emulator, once with a server and once in local mode: every action with three tasks including a parent with subtasks and a recurring one, Undo for the first three, delete in airplane mode and reconnect, TalkBack reads rows as checkboxes and says the count.

`Complete, date, move and delete several tasks at once on Android`
