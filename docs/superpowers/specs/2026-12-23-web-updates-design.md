# Updates and release notes in the web app

## Intent

The Android app tells people about new versions and what is in them. The web app should do the same. There is nothing to install in a browser, so two things are missing: an open tab does not notice that the server is newer, and the person who runs the server does not learn that there is a newer version of Pairlist. Both get a quiet line. Nothing updates on its own.

## Goals

- An open tab notices a newer server and offers to reload.
- After an update, everyone can read once what is new, and again later from the account menu.
- The first account, who runs the server, learns about a newer version, reads what is in it and gets the commands to update.
- Release notes list only what users of the web app notice, in German and English.

## Non-goals

- Updating the server from the browser, or automatically.
- Telling other accounts that the server is behind.
- Hints for versions without a new entry in the release notes.
- Server releases or version numbers.

## Approaches

1. **Update the server with one click.** The easiest for the operator. Rejected: the container would need access to Docker, which is root on the host. A flaw in Pairlist would then take over the whole server.
2. **A hint with the commands to copy (chosen).** The operator does the update, with a snapshot first, as the README describes.
3. **Only release notes on GitHub.** No code, but nobody learns about them.

The browser cannot ask GitHub itself, because the content security policy allows only the own server. So the server asks.

## Design

### Release notes file

`public/release-notes.json`, newest first, same shape and rules as the file of the Android app: `id` counts up and is never reused, `en` and `de` have at most 120 characters. It is a file of its own, because the two apps get different features at different times. `AGENTS.md` says when to add an entry.

The newest `id` is the version, for the server and for a tab:

- The server names the newest `id` of its file as `release` in `state`.
- A tab loads the file when it starts and keeps it. So it knows which version it runs, even when the server changes later.

### Lines above the list

At most one line shows, the first that applies. Each has a button to dismiss it.

| Line | When | Tap | Dismissed |
| --- | --- | --- | --- |
| New version of Pairlist: reload | `release` is higher than what the tab loaded, and it is online | Reloads | Until the next version, in this tab |
| New in Pairlist | The tab has entries this browser has not shown | Dialog with these entries | For good, opening the dialog also counts |
| New version for your server | First account, and GitHub has entries the server lacks | Dialog with these entries and the commands | Until there is a newer entry |

A browser that opens Pairlist for the first time sees no "New in Pairlist". Unsent changes are kept in the browser and survive the reload.

The account menu has **What’s new** with all entries, and for the first account **Update your server** while there is one, also after the line was dismissed.

### Asking GitHub

- New action `updates`, only for the first account. It answers with the entries the server lacks and whether it runs on Cloudflare.
- The server reads `public/release-notes.json` on `main`, because `main` is what an update installs. It asks at most once a day after a success and once an hour after a failure, only when the first account has the web app open, and keeps the answer in the database.
- The request takes at most five seconds and carries no data about the server or its users. While it runs, nothing else waits. A failure shows nothing.
- What comes back is checked: a list of entries with a whole number and two short texts. The browser escapes the texts. The commands come from the installed version, never from GitHub.
- `UPDATE_URL` sets the address. Empty turns it off. On Node and Docker it is an environment variable, on Cloudflare a value in `vars` of `wrangler.jsonc`.
- As long as the repository is private, GitHub answers 404 and there is no hint.
