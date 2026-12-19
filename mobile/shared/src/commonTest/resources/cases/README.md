# Shared test cases

The Node server runner and the Android host test runner read the same JSON files. Each API case starts with a fresh account and runs its steps in order.

An API case file is an array of objects with these fields:

- `name` (string) is the test name.
- `zone` (optional string) is the time zone for date tokens. It defaults to `Europe/Vienna`.
- `targets` (optional array of `server` and/or `app`) selects the runners. It defaults to both.
- `project` (optional string) creates a private project with that name before the steps. Refer to its ID with `$project.id`. Use this fixture when testing tasks in a project independently of project actions.
- `steps` is an array of requests. Each has an `action` (string) and optional `data` (object), `as` (string), `status` (number, default `200`), and `reply` (any JSON value). The runner sends `{ ...data, action }`, checks the status and any expected `reply`, and stores the actual response under `as` when supplied.
- `state` (optional object) is matched against the reply to a final `state` request made by the runner. Use explicit `state` steps to check intermediate results.

Tokens can replace whole values in `data`, `reply`, and `state`, including nested values.

| Token                            | Meaning                                                                                                                                                               |
| -------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `$me`                            | The current account's ID.                                                                                                                                             |
| `$<as>.<field>`                  | A field in an earlier reply saved under `as`. Dotted paths such as `$saved.task.id` can reach nested fields.                                                          |
| `$today`, `$today+N`, `$today-N` | The calendar date in the case's zone, in `YYYY-MM-DD` form, with an optional offset of `N` days. The runner resolves these against the date at the start of the case. |
| `$any`                           | Matches any present value, including `null`. Use it in expected replies and state.                                                                                    |
| `$base64:N`                      | Generates `N` bytes for attachment tests and encodes them as base64. Each byte is its index modulo 251.                                                               |

An expected object lists the properties to check. The actual object can have additional properties. Expected arrays match element by element in order and require the same length. To check for elements in any order, use `{ "$includes": [...] }`. Each listed expectation must match some element of the actual array. Match an API error with `{ "error": "message" }`. The Android runner reads the message from `ApiError.message`.

Keep each API file to at most 25 cases and split larger files. The Node runner starts a fresh server per file, registers the first account with a CLI invitation, and registers a new invited account for each case. It runs the cases in a file sequentially to stay within the server's authentication limits.

## Function cases

A file named `fn-*.json` contains an array of `{ "name": string, "function": string, "args": any[], "result": any }` cases. The runners call the named function with `args` and match its return value against `result`.
For a function that throws, use `"error": { "status": number, "message": string }` in place of `result`.

| Function         | Server export                                                                                                                 |
| ---------------- | ----------------------------------------------------------------------------------------------------------------------------- |
| `nextOccurrence` | `server/recurrence.js`, called with a task object and the current epoch milliseconds.                                         |
| `shifted`        | `server/recurrence.js`, called with an object containing `due`, `alarm` and `zone`, followed by the old and new parent dates. |
| `parseExport`    | `server/todoist.js`, called with an array of files containing a `name` and base64 `data`.                                     |
| `voicePrompt`    | `server/voice.js`, called with the voice context of the recording.                                                              |
| `readReply`      | `server/voice.js`, called with the task model's response text.                                                                  |
| `taskLines`      | `server/voice.js`, called with the parsed task array and the voice context.                                                     |
