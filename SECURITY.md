# Security policy

## Supported versions

Only the latest commit on `main` is supported. Pairlist has no release branches. Update to the current `main` before you report a problem.

## Reporting a vulnerability

Report vulnerabilities privately through GitHub: open the **Security** tab of the repository and choose **Report a vulnerability**. Please do not open a public issue or pull request for a security problem.

Include:

- What is affected and what an attacker can do.
- Steps to reproduce, or a proof of concept.
- The commit or version, and how you run Pairlist (Docker with Caddy, behind nginx, Cloudflare Workers or local development).
- Whether you want to be credited.

## Security model

Pairlist is built for a few people who trust each other, such as a couple, a family or flatmates, and for a server or Cloudflare account that its operator controls. It is not a multi-tenant service. The points below describe what the code does today.

- **Hosting.** On Node, the SQLite database lives on your server. On Cloudflare Workers, Cloudflare hosts the database, including accounts, tasks, sessions and attachments, in a SQLite-backed Durable Object in your Cloudflare account.
- **Cloudflare administration.** `POST /admin` requires the `ADMIN_TOKEN` Worker secret as a bearer token. It can issue signup and password recovery codes and restore the whole database. Keep the token private. Missing or incorrect credentials return 404. Requests count toward a per-address rate limit before authorization.
- **Accounts.** Signup is by one-time invitation code only. The exception is the first account on Cloudflare: while the database has no account, `ADMIN_TOKEN` works as the setup password for it. Until then, anyone who can reach the Worker can see that it is waiting for setup and can try setup passwords, limited by the signup rate limits. A code is valid for 24 hours and is stored as a SHA-256 hash. Only the first account can create codes in the app; the operator can create more on the server. The owner and every member can read and change the tasks of a shared project; only the owner adds or removes members, and removed members lose access at once. The inbox is private.
- **Passwords.** Passwords have 10 to 200 characters and are hashed with scrypt (N = 2^17, r = 8, p = 1) with a per-user salt. Older hashes are upgraded on a successful sign-in. A password reset signs the account out everywhere. Recovery codes are stored as hashes.
- **Sessions.** The session cookie `pair` is `HttpOnly`, `SameSite=Strict` and `Secure` (the `Secure` flag is dropped only with `INSECURE=1` on `127.0.0.1`), and lasts 90 days. The server stores only a hash of the session token.
- **CSRF.** The API accepts only `POST /api` with the header `X-Pairlist: 1`. Together with `SameSite=Strict`, other sites cannot make a browser send such requests.
- **Response headers.** The app sends a Content Security Policy (`default-src 'self'`, no framing, no objects), `X-Content-Type-Options: nosniff`, `Referrer-Policy: no-referrer` and, when cookies are secure, `Strict-Transport-Security`. Do not add them again in the proxy.
- **Rate limits.** Per minute: 30 sign-in, signup and reset attempts per client address (IPv6 addresses count per /64), 3 failed attempts per account and address, 20 Todoist import requests (preview, import or undo) per account, 6 voice recognitions per account, and at most two password calculations at once. Over the limit the server answers 429.
- **One trusted proxy.** With `TRUST_PROXY=1` the server takes the client address from the last `X-Forwarded-For` entry. This is correct only with exactly one proxy in front of the app that overwrites the header, and only if the app cannot be reached any other way. Otherwise a client can choose its own address and avoid the rate limits.
- **Attachments.** Files (up to 5 MiB) are stored inside the SQLite database and can be read only through the access check of their task. Large request bodies are accepted only from signed-in sessions; other requests are limited to 32 kB.
- **Voice input.** Off until the first account enters a speech service in the app; only that account can see or change the settings. The API key is stored in plain text in the database (and in backups), is sent only to the configured address and never to a client. Changing the address without entering a key again deletes the saved key. A recognition sends the recording or its transcript, the current date and the names of the account's projects, sections, people and labels to that service. The address may point into the server's own network, so treat the first account like an operator.
- **Web push.** Subscriptions are accepted only for the push services of Chrome, Firefox, Safari and Edge.
- **Backups.** Docker snapshots in the `backups` volume are plain, unencrypted copies of the database, including sessions and attachments. Protect Docker access to the host and copy snapshots to encrypted storage. Cloudflare deployments use the Durable Object's [point-in-time recovery](docs/operations.md#restore-cloudflare-data).
- **Android local data.** Local mode keeps its data in a SQLite database in the app's private storage. Android can back up this database to the device's Google account or copy it during device transfer. Only the local database and its SQLite recovery files are eligible. Pairlist preserves these files when SQLite reports corruption. An interrupted import’s temporary copy stays in private app storage and is removed when the next import starts. Server cookies, server snapshots, device preferences and the speech service key stay outside the backup. A manual Pairlist export is an unencrypted copy of the local database, including attachments. The speech service key stays outside the export.
- **Voice input on Android in local mode.** The app stores the speech service key as AES-GCM ciphertext in its no-backup directory and keeps the encryption key in the Android Keystore. It uses the service key only for requests to the configured speech service and rejects redirects. Changing the service origin or importing local data clears the saved key. The app sends recordings to the service directly, along with the transcript where applicable, the current date and the names of projects, sections and labels. Backups and exports can include the service address and model settings.
- **Updates of the Android app.** While it is open, the published app reads `update.json` of the latest release from GitHub, at most once a day after a success and once an hour after a failure. The request carries no cookie, account or server address; GitHub sees the IP address, as with any request. **Look for updates** in the settings turns it off. The app downloads and installs a release only when the user asks for it. It checks size and SHA-256 against `update.json`, and Android accepts only an APK with the same package name and signing certificate. So whoever controls the GitHub repository can offer an update, but not install one without the signing key. The app needs the permissions to install packages and to update itself without another question; the user grants the first in the Android settings.
- **New versions of the server.** While the first account uses the browser, the server reads the release notes on `main` from GitHub, at most once a day after a success and once an hour after a failure. The request carries no data about the server or its accounts; GitHub sees the IP address, as with any request. An empty `UPDATE_URL` turns it off. The answer is checked and shown as plain text, and the update commands come from the installed version. The server has no way to update itself, because that would need control over Docker on the host.
- **Browser storage.** The offline queue keeps unencrypted task snapshots in the browser's local storage until sign-out. Use trusted devices only. See [docs/offline.md](docs/offline.md).
- **Containers.** The Compose services run with a read-only root file system, no Linux capabilities (Caddy keeps only the one that binds ports 80 and 443) and `no-new-privileges`. The backup service has no network.

Out of scope: attacks that need access to the host, the Docker daemon or the database file; denial of service by someone who is already signed in; and findings that depend on running the app without a TLS proxy outside development.
