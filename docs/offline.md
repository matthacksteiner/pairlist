# Offline mode

How the web app queues changes while offline and synchronizes them later, for contributors who touch `public/offline.js`, `public/sw.js` or the code that calls them.

## Integration

Wrap each API call in `offlineApi(action, data, request)` from `/offline.js`.
The raw request must reject with a numeric `error.status` for HTTP failures
and a TypeError for a network failure. Register `/sw.js` at the origin root
over HTTPS or localhost. All shell routes, including `/extras.js` and
`/extras.css`, must return 200 for installation to finish. The worker uses
network-first GETs with cached fallback for the listed shell only. It retains
the existing push, notification click and subscription renewal handlers.

## Synchronization

Call `state` on startup, periodically and on reconnect. A successful response
identifies the account before any queued requests are sent. Replay runs in
the page, so closing the app delays synchronization until the next open.
Read `offlineStatus()` after each refresh, even if the task list is unchanged.

- `pending` counts unsent or unacknowledged writes, including the blocked head.
- `offline` indicates a network failure or a temporarily unavailable write API.
- `conflict` is null or a message to render as plain text. Show the server
  version while replay is blocked. After confirmation, await `resolveOffline()`
  and refresh. This discards the failed operation, dependent versions of
  that task and of the subtasks it took along, and writes requiring a discarded
  local parent. Independent operations resume on refresh. Immediate online validation errors are
  returned directly to the form. When the Android app sends several writes of
  one action at once, a refused one is dropped with what depends on it, the
  others are still sent, and the first error is shown.

Each save, toggle or delete is written to localStorage before transmission.
Retries preserve the UUID, accountId and original version. New tasks get
negative IDs until acknowledged. Pending edits and parent links are then
rewritten to the server ID. The server retains receipts for 90 days. After
89 days the client requires manual reconciliation to avoid duplicate writes.
Completing a task takes its open subtasks along, deleting it needs all of them
in `below`, a list of ids. With `below` a toggle takes along exactly those.
Moving a task to another project takes all its subtasks along.
Recurring completions display as done offline. The server determines the next
date, alarm, history and which subtasks it reopens on synchronization. Until
then the task and its subtasks cannot be changed, nor a task above it deleted. Other actions require connectivity.

## Device and account boundaries

Use trusted devices. Browser storage contains unencrypted task snapshots and
pending changes. The last active snapshot remains readable during an outage
until logout or a known session failure. An offline device cannot detect
remote revocation. Login, registration, password reset and HTTP 401 detach
the active snapshot. Pending changes can resume after the server authenticates
that account again. Authentication payloads never enter the queue.

Successful logout or explicit `forgetOffline()` **deletes the current local
snapshot and unsynced changes**. Warn before logging out with pending work.
Clearing site data also deletes all local queues. Storage quota failures
propagate to the caller. Web Locks serialize tabs when available. Use a single
window on platforms without Web Locks.

Run `pnpm exec node --test test/offline.test.js test/push.test.js` for the isolated
queue, service worker and push tests. For a device check, wait for the worker
to activate, reload offline, create a parent and child, edit the child, then
reconnect. Verify both tasks and their relationship after another reload.
