# Repeat Picker Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task.

**Goal:** Choose the repetition inside the date picker, from suggestions or a custom view, on Android and in the browser; choose the priority from a short list.

**Architecture:** A few pure functions turn a stored rule into choices and back, once in JavaScript and once in the shared Kotlin module. The date picker of each client shows them. Server, parser and stored format stay as they are.

**Tech Stack:** Plain JavaScript and CSS without a build step, Kotlin with Compose.

**Spec:** `docs/superpowers/specs/2026-12-17-repeat-picker-design.md`

## Global Constraints

- Tabs in Kotlin, the Prettier style in JavaScript and CSS, rem in CSS, no inline styles.
- Texts in German and English through `tr`.
- No new dependency and no new icon: the icon bundle is versioned.
- Not committed until the user asks.

## Review Focus

- Saturday with "weekdays": the due day moves to Monday.
- The 31st with "monthly": stays the plain rule, so the server keeps the 31st.
- A rule only the title can express: survives opening and saving the custom view.
- An end before the due day: cannot be saved.
- Taking the date away from a repeating task: the rule goes too.

### Task 1: Rules in JavaScript

**Files:** Create `public/repeat.js`, `repeat.test.js`

**Produces:** `named(repeat, due)`, `readRule(repeat, interval, due)` → `{ unit, interval, days, on }`, `settle(rule, due)` → `{ repeat, due }`, `onChoices(unit, due, current)` → rules, `onText(rule, due, lang)`, `presets(due, lang)` → `{ repeat, name, detail }`

- [x] Tests for the lines in Review Focus and for each unit, then the functions. `node --test repeat.test.js` passes.

### Task 2: Picker in the browser

**Files:** Create `public/when.js`, `public/when.css`. Modify `public/app.js`, `public/compose.css`, `public/index.html`, `public/sw.js`, `server.js`

**Produces:** `openWhen(host, from, value, options)` and `openList(host, from, label, items)`

- [x] Hidden fields carry `due`, `priority`, `repeat`, `interval`, `basis` and `until`, so the title parser and saving stay untouched.
- [x] `pnpm check` passes. Checked in Chrome for Testing: light and dark, desktop and phone width, keyboard only.

### Task 3: Rules in Kotlin

**Files:** Create `mobile/shared/src/commonMain/kotlin/app/pairlist/shared/Repeat.kt` and `commonTest/.../RepeatTest.kt`

**Produces:** the same functions as Task 1, with dates as ISO strings

- [x] Same cases as in Task 1. `./gradlew :shared:testAndroidHostTest` passes.

### Task 4: Picker on Android

**Files:** Create `ui/Repeat.kt`. Modify `ui/When.kt`, `ui/Chips.kt`, `ui/Editor.kt`, `ui/TaskSheet.kt`, `ScheduleTask.kt`, `WhenTest.kt`, `ANDROID.md`

- [x] `typedWhen` reads a repetition when the picker offers one.
- [x] `./gradlew :androidApp:testDebugUnitTest :androidApp:assembleDev` passes. Checked on the emulator.
