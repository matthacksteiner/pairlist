# User guide

How to use Pairlist in the browser and on Android. For running the server, see the [README](../README.md).

## Features

**Tasks and projects**

- On Android, the sheet for a new task starts small. Pull it up for a large view with room for a long title, the description and subtasks, and pull it down to make it small again or to close it.
- After you add a task, the list scrolls to it if it is not already on screen.
- Recurring tasks anchored to the original day across daylight saving changes, with quick input in English plus the interface language (German, French, Spanish, Italian or Dutch).
- Voice input: speak several tasks at once, review them and add them all, after setting up a speech service.
- Subtasks to any depth, completed, repeated and deleted together with their parent.
- Subprojects over four levels: fold them, search and manage them on the **Projects** page, and drag them into another place or another project.
- Comments and file attachments on every task (files up to 5 MiB each, stored in SQLite). In a shared project the members see them too.
- Paste images from the clipboard into new and existing tasks.
- Import from Todoist (backup ZIP or project CSVs).

**Views and interface**

- Tap a task's circle to complete it. The circle fills and the title is struck through, then the task leaves the list. A message at the bottom says **Completed**, and its **Undo** brings the task back. In the browser the message stays while the pointer or the keyboard focus is on it. Recurring tasks say their next date instead; in the browser that message offers **Undo** as well.
- Calendar view, filters, favourite projects, drag-to-reorder and an activity report, grouped by day with filters for project, person, kind and date.
- A project menu behind the three dots at the top of an open project: edit, favourite, add a section, share, copy the link, show its completed tasks or its activity, delete. The Inbox and Today have one for their completed tasks and activity, in Today those of the day. In the browser the same dots (or a right click) also sit next to each project in the sidebar, where they add a project above or below.
- A menu on every task with date, priority, reminder, move, duplicate, copy and delete: right-click it, use its three dots or press `.`. On selected tasks it changes all of them. On Android a tap opens the task as a sheet from below, with the menu behind its three dots. Tap the title or description on the sheet to change it right there; it is saved when you leave the field or close the sheet. Moving a task to another project takes its subtasks along. A subtask whose assignee is not in the new project becomes unassigned. The move asks nothing first; the message that follows offers **Undo**. To change several tasks at once on Android, choose **Select tasks** in the menu at the top of a list, tap the tasks and pick **Complete**, **Date**, **Move** or **Delete** below. The first three offer **Undo**; recurring tasks that moved on to their next date stay there.
- In the browser every view and project has its own address, so Back and Forward move between them, a reload stays where you are, and a view can be bookmarked. With a task or another dialog open, Back closes that first.
- Keyboard shortcuts in the browser: press `?` for the overview, or open it from the account menu. They act on the focused task, otherwise on the one under the mouse. `Z` undoes the last steps, except deleting.
- Interface in English, German, French, Spanish, Italian and Dutch, switchable in the account menu.
- Seven themes with their own colours and font (Lemon, Lime, Neon, Amethyst, Brass, Lagoon, Coral), each in light and dark. Pick one in the account menu; it syncs to the other devices of your account. Light or dark stays a choice per device. In the Android app the app icon takes the colours of the theme as well. It changes once you leave the app, and the app then drops out of the recent apps list; on some home screens the icon also moves off the home screen and has to be placed again.

**Reminders and sync**

- Offline mode in the browser with automatic re-sync and conflict detection (see [offline.md](offline.md)).
- Web push for browsers.
- Instant Android push through a foreground "Live" service, native alarms and two home-screen widgets (a task list and an add button).
- Reminders at places: when you arrive somewhere or leave. They are set and delivered by the Android app; the browser can reuse places you already have.

## Accounts and invitations

Signup needs a one-time invitation code, valid for 24 hours. The only exception is the first account on Cloudflare: while no account exists, the app shows **Set up Pairlist** and asks for the setup password, the `ADMIN_TOKEN` chosen when deploying. Create one on the server with `node server/index.js invite` (in Docker: `docker compose exec -T app node server/index.js invite`). The first account can also create codes in the app under **Invite partner** in the account menu; other accounts cannot. The app shows the whole code with **Copy code**, and **Share** sends it to another app where the device offers that. Passwords have 10 to 200 characters.

An account created in the browser starts with a few tasks in the inbox that explain the basics: completing tasks, typing a whole task in one line and, where they apply, speaking tasks, inviting someone and turning on reminders. Complete or delete them when you are done; they do not come back.

There is no email-based password reset. If someone forgets their password, they select **Forgot password?** on the sign-in screen and enter a recovery code with a new password. Two ways to get such a code:

- A signed-in user creates one under **Recovery code** in the account menu. It asks for the password, is valid for one year, and a new code replaces the old one. **Copy code** puts it on the clipboard; keep it in a password manager.
- The operator issues one on the server with `node server/index.js recover USERNAME`. It is valid for 15 minutes.

A reset signs the account out everywhere.

## Sharing and projects

Every project has one owner and any number of members. Create a project with **New** beside Projects. Open it, choose **Share** and enter the exact usernames of the people to share it with, separated by commas. Everyone you name needs an account on your server (see above). Below the field, Pairlist offers the people from your other projects that match what you type; tap a name to add it.

- Every member can add, edit, complete, move and delete tasks, comment, attach files and add sections.
- Only the owner renames the project, deletes it and changes the members. **Manage** revokes access when you remove a name. A removed member loses access at once. A task they have open closes on their next sync, and tasks assigned to them become unassigned.
- Assign a task to the owner or any member. **Both** (with two people) or **Everyone** (with more) means nobody in particular.
- **Notifications** (the bell) lists tasks someone else assigned to you and tasks someone else completed that you created or that are assigned to you. Each also arrives as a notification on devices with reminders enabled. Reopening the task removes its completion notice, and **Mark as read** clears the list. Subtasks completed along with their parent count as completed too.
- The inbox is private. Moving a task into your inbox removes it and its subtasks from the shared list.
- The activity belongs to the project, so new members also see its entries from before they joined, for up to 180 days. That includes the titles of tasks you deleted or moved out of the project.

An Android app from before members shows only the first member and can change the members only of a project with at most one; update it to manage more.

To create a subproject, pick a **Parent project** in the project dialog. In the browser, drag a project in the sidebar or on the **Projects** page (click the heading above the list). In the Android app, open **Lists → Manage projects** and drag the handle. Moving sideways changes the level. Each person arranges the projects for themselves, so a shared project can sit in a different place for each member. Deleting a project moves its subprojects up one level.

## Quick input

Type a date, a project or a priority into the task title and Pairlist sets them for you. The input always understands English, plus the interface language: German with a German or English interface, otherwise French, Spanish, Italian or Dutch. **Use exact title** keeps the wording unchanged.

- `tomorrow 8am Make tea p1 #Home /Kitchen @early`
- `every Monday at 9am Review notes p3 @work`
- `jeden letzten Freitag im Monat Abrechnung` repeats on the last Friday of every month.
- `alle 3 Tage Pflanzen gießen` keeps the planned rhythm.
- `jeden! 3 Tage Pflanzen gießen` counts from the day you complete it.
- `jeden Werktag um 7:30 Uhr Tasche packen` applies Monday to Friday, without a holiday calendar.
- `in 3 Monaten Zahnarzt`, `in two weeks`, `Ende des Monats`, `next weekend` and `übermorgen Abend` count from today.
- `every 3rd Monday and last workday until 31 Dec Report` repeats on the named days. The end date itself still counts.
- `every 2 hours Drink water`, `every Mon, Wed at 5pm Gym` and `jeden 15. und letzten Tag im Monat Miete` work as well.
- `no date` or `kein Datum` removes the date.
- With a French interface `demain 9h Appeler Marie` or `tous les lundis Réunion`, with Spanish `pasado mañana por la tarde Dentista` or `cada 2 semanas Riego`, with Italian `domani alle 15 Chiamare Luca` or `ogni venerdì Spesa`, with Dutch `morgenochtend Bakker` or `om de week Planten`.

Recognized parts are highlighted while you type. After `#`, `/` and `@` a list of projects, sections or labels appears. Tap an entry or choose it with the arrow keys and Enter. `#Inbox` (or the inbox name of the interface language) puts the task into the inbox.

Recognition is rule-based. Dates such as 31.12.2027 and 2027-12-31 work as well. It understands common date phrases in these languages, apart from durations such as `for 45 min` and relative reminders such as `!30 min before`. A bare number like `3.` or `24.12` counts as a date only at the end of the title or after a word such as `am` or `on`. A recognized time sets a reminder. Choose an existing project with `#` and an existing section of that project with `/`. Add new sections through the **Section** field. Unknown parts such as `#123` or `/milk` stay in the title. Search finds `@labels`. `p1` is the highest priority, `p4` the lowest.

An open task and the lists show the fields with the same signs you type: `#Home`, `/Kitchen`, `p1`, `@early`, `!08:00` for a reminder and `+Anna` for the person it is assigned to. Click or tap one in the open task to change it; in the browser you edit project, section and labels right in place. The ring of a task's circle shows the priority as well: it takes the color of the priority and gets thicker for `p2` and `p1`. Where you choose a priority, three bars show its level, all filled for `p1` and none for `p4`.

## Voice input

Speak freely, for example "call the dentist tomorrow at 9, pay the rent on Friday, it's urgent, and buy milk for home", and Pairlist turns it into separate tasks with date, priority and project.

- Tap the microphone next to the save button when you add a task, or hold the plus button on a phone. In the browser, `Shift+Q` starts it as well; in the Android app, long-press the app icon and choose **Speak tasks**. Allow the microphone when asked.
- Speak, then select **Done** or press `Enter`. `Escape` drops the recording. A recording stops by itself after 5 minutes. In the Android app the recording fills the screen and shows an example of what you can say; the arrow button is **Done**, the cross drops the recording. When you started it by holding the plus button, you can keep holding while you speak: letting go sends the recording, and sliding your finger off the button drops it. If you let go within a second of the recording starting, it stays open and you finish with the buttons.
- **Review tasks** shows one line per task, written as [quick input](#quick-input) with the recognized parts highlighted. Change a line by typing, remove one with the cross, and see what was understood under **Transcript**. **Add 3 tasks** adds them all. Nothing is saved before that. If nothing to do was heard, for example only a date, the review says so and shows the transcript; try again with what is to be done.
- Tasks go into the open project unless you name another one. Names of projects, sections, people and labels count only if they already exist. People can be assigned in shared projects.

In local mode on Android, open **Lists → Settings → Voice input**. Enter the HTTPS address of an OpenAI-compatible speech service, your API key and a task model. Add a transcription model if the task model needs text input. The microphone appears when the address, key and task model are saved. Pairlist sends recordings directly to that service over the network. The key is stored on the device. Enter it again after restoring or importing local data.

When you use a Pairlist server, the first account configures the speech service under **Voice input** in the account menu. Your Pairlist server forwards recordings to the service. Other accounts see **Voice input** in their settings as a status line. It says whether the server has it set up, but they cannot change it. See [server configuration](configuration.md#voice-input).

## Recurring tasks and subtasks

Completing a recurring task keeps the finished date in the history and calculates the next future one. Missed dates are skipped. A repetition ends when you select **None**, or after its end date under **Ends**.

On Android you can type the subtasks along with a new task: pull the sheet for the new task up, or tap its handle, and select **Add subtask**. Each line understands dates, priorities and labels like a title does.

**Add subtask** in an open task lets you divide it to any depth; you type one after the other and tick them off right there. Subtasks inherit project and section. To make an existing task a subtask, indent it in the list or choose its **Parent task** in the open task. Lists show how many subtasks are done and fold them. Completing a task completes its open subtasks as well, and **Undo** in the message reopens exactly those. When a recurring task moves on, its subtasks are open again and their dates move by the same number of days. Subtasks with their own repetition keep their rhythm. Deleting a task deletes its subtasks.

## Reminders in the browser

A due date controls Today and Upcoming. Set **Remind at** separately for a one-time notification. Everyone in a shared project receives its unassigned reminders. Assigned reminders go to the assignee. Assignments and completions by others arrive as notifications too (see [Sharing and projects](#sharing-and-projects)). Reminder timestamps follow the device time zone. Due dates are calendar dates.

On each device open your account and select **Enable reminders**, then allow notifications.

- Web push needs HTTPS (or localhost) and a supported browser with permission. Pairlist accepts only the push services of Chrome, Firefox, Safari and Edge.
- The server checks for due reminders every ten seconds and attempts delivery once. Delivery depends on the browser's push provider, so reminders are best effort. Reminders missed during an interruption are not delivered later.
- Pairlist checks an enabled subscription when you sign in, open the app, return to the page and after a lost connection. If the permission is missing, the app shows a hint; allow notifications in the browser settings and tap it. Signing out removes the local activation.

## New versions in the browser

Pairlist tells you when something changed. **✕** hides the hint.

- **New version of Pairlist: reload** shows above your list in an open tab after the server was updated. Tap it to load the new version. Unsent changes stay.
- **New in Pairlist** shows above your list once in each browser after an update. Tap it to read what is new. **What’s new** in the account menu lists everything again.
- **Update your server** shows at the bottom of the sidebar when there is a newer version for the server, only to the first account, who runs it. Click it to read what is new and to copy the commands for the update. Nothing is updated until you run them. After you hide it, it stays away until a later version has more to tell. The entry in the account menu stays. Phones have no sidebar and show only that entry.

A version with only small fixes shows no hint.

## Android app

The native app needs Android 8 or later. On first start, a short introduction shows the main features: typing a whole task in one line, speaking tasks, sharing and reminders. Swipe through it or tap **Skip**. Then the app asks how you want to use Pairlist: **Only on this phone** or **With my server**. With a server, enter its address; **Skip, use only on this phone** starts without one, and **How to set one up** opens the ways to run a server. With a server, you then sign in or create your account. To see it again, open **Lists**, tap **Settings** (with a server, your username) and choose **Show introduction**. Download the app from the [releases page](https://github.com/matthacksteiner/pairlist/releases), or build it yourself as described in [android.md](android.md).

Share a link or text from another app and choose **Pairlist**: the new-task sheet opens over that app with the text filled in. A page title becomes the task name. **Use exact title** starts ticked, so words in the shared text do not set a date, project or labels; untick it to read them. The task goes to the Inbox unless you pick another project before saving. Saving or closing the sheet takes you back to the app you shared from. After saving, a short message there names the project the task went to, or says so if not all images or subtasks could be added.

When the shared text starts or ends with a link, the app reads that page and adds a card to the task: the site or author, a short text and the address. Without a title from the other app, the page also names the task; for a post on X that is its first sentence. **Loading preview…** shows meanwhile. You can already send the task, it is saved as soon as the page is read, after six seconds at the latest. Tap the card in the open task, on the phone or in the browser, to open the link. If the page cannot be read, for example offline or behind a login, the link stays in the name or description as text. With a server, cards need its current version.

### Updating the Android app

When a new version has something new for you, a line above your list says **New version available**. Tap **View** to read what is new and **Update** to install it. Nothing is installed until you tap. The first time, Android asks you to allow Pairlist to install apps: tap **Open settings**, allow it and come back. Depending on the Android version and phone, the system asks once more. Pairlist closes for the update; open it again afterwards. Your tasks, unsent changes and settings stay.

- **✕** and **Later** hide the line until a later version has more to tell. **Update available** in **Lists → Settings** (with a server, your username) stays, also for versions with only small fixes.
- If the new version needs a newer server than yours, the app says so instead of offering **Update**. Update the server first.
- **What’s new** in the same place lists the changes in the version you have.
- **Look for updates now** in the same place asks GitHub at once and opens the new version if there is one. It works with **Look for updates** switched off too.
- On its own, the app asks GitHub at most once a day, when you open it. Switch off **Look for updates** if you do not want that, or if another app such as Obtainium keeps Pairlist up to date.

This works in the releases from the [releases page](https://github.com/matthacksteiner/pairlist/releases). A version you built or signed yourself does not look for updates. Versions from before this feature need one more update by hand.

### Using the app without a server

**Only on this phone** opens your inbox without an account. Tasks, projects, reminders, comments and attachments are stored on your phone. Repeating tasks, calendars, filters, activity, widgets and the Todoist import work in this mode too. Opening the local database removes activity older than 180 days.

Sharing, task assignment, the **Assigned to** filter, invitations, sync between devices and Live notifications require a server. To switch, open **Lists → Settings → Connect to a server**. Your local tasks stay on your phone when you connect. To return to them, choose **Only on this phone** from **Change server**.

### Backing up and restoring local data

When Android backup is enabled on your phone, Android can back up the local Pairlist database to your Google account and include it in a device transfer. After restoring to a new phone, choose **Only on this phone** to open the restored tasks. The automatic cloud backup has a 25 MiB limit. Pairlist shows a reminder in Settings when your database exceeds that limit.

To save a copy yourself, open **Lists → Settings → Export data** and choose where Android should save the `pairlist-YYYY-MM-DD.pairlist` file. It contains your local data, including attachments. Keep the file somewhere private.

To restore a file, choose **Only on this phone**, then open **Lists → Settings → Import data**. Pick the file and confirm that you want to replace the current local data. If the file needs a newer version of Pairlist, update the app before trying again. If Pairlist cannot open your local database, it shows the error and keeps the database file. Choose **Import data** beneath the error to restore a saved export.

### Using the app with a server

Enter the full HTTPS origin without a path, for example `https://tasks.example.org`. Use **Change server** on the sign-in screen or under your username to switch servers. Accounts on different servers are separate.

**Before upgrading from the old WebView app, open it online and let all pending changes sync.** The new app can reuse your server and session on an in-place update. It cannot import unsent edits from browser storage.

While open, the app waits for server changes using long polling. Pull down at the top of a list to sync at once. WorkManager requests background sync every 15 minutes. Battery saving, connectivity and Android scheduling can delay it. Open the app after urgent changes. A previously scheduled alarm can still fire before a cancellation syncs.

### Reminders and touch feedback

- Android schedules alarms locally and refreshes the list on boot from the last saved schedule.
- From **Lists**, open **Settings** or tap your username, select **Enable reminders**, and allow notifications and, for precise timing, alarms and reminders. If notifications are allowed but alarms and reminders are not, the button reads **Allow on-time reminders**. With both, a reminder rings like an alarm clock: on time, and while one is planned Android shows the alarm icon in the status bar and lists the next reminder as the next alarm. A time picked together with the date sets the reminder too.
- A reminder shows the task, its project and when it is due, with three buttons: **Complete**, **Schedule** (pick another date without opening the app) and **Snooze**. Snoozing only affects this device and leaves the task as it is. Choose the length, from 5 minutes to a day, under **When snoozed**. A reminder that came due while the phone was off is marked as missed.
- For a reminder at a place, open a task, tap **Reminder** and then **At a place**. Android needs the precise location **all the time** and **Location Accuracy** switched on. Google Play services watches the places on the device; your position is never sent to the Pairlist server. The chosen place (name, coordinates, radius) is stored with the task, so in a shared project the other members see it. Searching an address uses Android's geocoder, usually Google's. Up to 100 places are watched, the newest first. Android may report an arrival a few minutes late, and devices without Google Play services do not report it.
- The app answers important moments with a short vibration: completing a task, the main button of a screen, pulling far enough to sync and how the sync ended, and the result of voice input. Holding the plus button builds up a rising vibration until voice input starts. Everything follows Android's **Touch feedback** setting; switch that off to keep the app silent.

## Import from Todoist

Open your account menu and select **Import from Todoist**. Choose a Todoist backup ZIP or one or more UTF-8 project CSVs. With a server connection, preview sends the files to your own Pairlist server without saving the archive or creating projects. In local mode, the app reads the files on your device. The limits per import are 5 MiB of input files, 100 CSVs, 8 MiB for CSV files after unpacking and 15,000 rows.

- Select projects, review dates and rename any conflicting projects. Each selection creates a new private project, including a nonempty Todoist Inbox. On Android in local mode, you can rename projects in the preview. Projects stay private and original assignee names are kept in task notes. With a server connection, use **Project & sharing** to add an existing Pairlist user and map assignees to yourself or that person. Unmapped names stay in notes. You can add more members afterwards with **Share**.
- Sections, nested tasks, descriptions, priorities and inline labels are supported. Recognized dates are filled in. Check the suggested next occurrence of each supported recurrence. A time of day becomes a reminder, except a passed one on a single task. Todoist reminders, unresolved schedules and task comments stay in notes. Project comments appear in project settings, up to 50,000 characters per project. Attachment files are not copied.
- The import is atomic. Pairlist detects repeats by Todoist project ID in backup filenames or by project name and CSV contents. The confirmation dialog lets you undo the entire batch for 15 minutes while the projects remain unchanged.
