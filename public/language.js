export let lang =
  localStorage.getItem("language") ||
  (/^de/i.test(navigator.language) ? "de" : "en");
document.documentElement.lang = lang;
export function setLanguage(next) {
  lang = next === "de" ? "de" : "en";
  document.documentElement.lang = lang;
  localStorage.setItem("language", lang);
}
const de = {
  "Invalid recovery code":
    "Ungültiger oder abgelaufener Wiederherstellungscode",
  "File unavailable": "Datei nicht verfügbar",
  "Retry expired. Check the server copy before recreating this task.":
    "Synchronisierungsfrist abgelaufen. Prüfe vor dem erneuten Anlegen die Serverversion.",
  "Sync conflict": "Synchronisierungskonflikt",

  "Allow notifications in your browser settings, then tap here.":
    "Erlaube Benachrichtigungen in den Browsereinstellungen und tippe dann hier.",
  "Notifications could not be restored. Tap to retry.":
    "Benachrichtigungen konnten nicht wieder aktiviert werden. Tippe hier für einen neuen Versuch.",
  "Invalid time zone": "Ungültige Zeitzone",
  "Invalid date": "Ungültiges Datum",
  "Select a project for this section":
    "Wähle für den Abschnitt ein Projekt aus",
  Language: "Sprache",
  "Welcome back": "Willkommen zurück",
  "Create your account": "Konto erstellen",
  Username: "Benutzername",
  Password: "Passwort",
  "Invitation code": "Einladungscode",
  "Create account": "Konto erstellen",
  "Sign in": "Anmelden",
  "Already registered? Sign in": "Schon registriert? Anmelden",
  "Have an invitation? Create account": "Einladung erhalten? Konto erstellen",
  "Change server": "Server wechseln",
  Inbox: "Eingang",
  Upcoming: "Demnächst",
  Today: "Heute",
  Search: "Suche",
  Completed: "Erledigt",
  Projects: "Projekte",
  "Add task": "Aufgabe hinzufügen",
  Menu: "Menü",
  New: "Neu",
  Manage: "Verwalten",
  Share: "Teilen",
  "Search tasks, notes and projects": "Aufgaben, Notizen und Projekte suchen",
  Complete: "Erledigen",
  Reopen: "Wieder öffnen",
  Me: "Ich",
  "No matching tasks": "Keine passenden Aufgaben",
  "No completed tasks yet": "Noch keine erledigten Aufgaben",
  "All clear": "Alles erledigt",
  Close: "Schließen",
  Save: "Speichern",
  "New project": "Neues Projekt",
  "Project settings": "Projekteinstellungen",
  "Project name": "Projektname",
  "Share with": "Teilen mit",
  "Partner’s username": "Benutzername der anderen Person",
  "They can edit all tasks. Clear the username to revoke access.":
    "Die Person kann alle Aufgaben bearbeiten. Entferne den Namen, um den Zugriff zu entziehen.",
  "Share all project tasks with ": "Alle Projektaufgaben teilen mit ",
  "Remove access?": "Zugriff entfernen?",
  "No changes made": "Keine Änderungen",
  Delete: "Löschen",
  "New task": "Neue Aufgabe",
  "Edit task": "Aufgabe bearbeiten",
  "Task name": "Aufgabenname",
  Notes: "Notizen",
  Project: "Projekt",
  "Due date": "Fällig am",
  Priority: "Priorität",
  Urgent: "Dringend",
  High: "Hoch",
  Medium: "Mittel",
  Normal: "Normal",
  "Remind at": "Erinnerung am",
  "Assigned to": "Zugewiesen an",
  Both: "Beide",
  "Move task and change who can see it?":
    "Aufgabe verschieben und Sichtbarkeit ändern?",
  "Move cancelled": "Verschieben abgebrochen",
  "Delete task permanently?": "Aufgabe endgültig löschen?",
  "Delete project permanently?": "Projekt endgültig löschen?",
  "Enable reminders": "Benachrichtigungen aktivieren",
  "Invite partner": "Partner einladen",
  "Sign out": "Abmelden",
  "Share this one-use code privately. It expires in 24 hours. Once they register, share a project with their username.":
    "Teile den Einmalcode privat. Er gilt 24 Stunden. Nach der Registrierung kannst du Projekte über den Benutzernamen teilen.",
  "Allow notifications in a supported HTTPS browser.":
    "Erlaube Benachrichtigungen in einem unterstützten HTTPS-Browser.",
  "Reminders enabled": "Benachrichtigungen aktiviert",
  "Could not sync. Retrying…":
    "Synchronisierung fehlgeschlagen. Neuer Versuch …",
  Repeat: "Wiederholung",
  None: "Keine",
  Daily: "Täglich",
  Weekdays: "Mo–Fr",
  Weekly: "Wöchentlich",
  Monthly: "Monatlich",
  Yearly: "Jährlich",
  "Last matching weekday of the month": "Letzter gleicher Wochentag im Monat",
  Interval: "Intervall",
  "From completion": "Ab Erledigung",
  "From due date": "Ab Fälligkeit",
  Next: "Nächster Termin",
  Section: "Abschnitt",
  "Add section": "Abschnitt hinzufügen",
  "No section": "Ohne Abschnitt",
  "Remove empty section?": "Leeren Abschnitt entfernen?",
  "Parent task": "Übergeordnete Aufgabe",
  "Add subtask": "Unteraufgabe hinzufügen",
  Labels: "Etiketten",
  "Use exact title": "Als reinen Titel übernehmen",
  "Check date, time or interval": "Datum, Uhrzeit oder Intervall prüfen",
  "Enter a task name": "Aufgabennamen eingeben",
  "Tomorrow 8am Make tea": "Morgen 8 Uhr Tee aufstellen",
  "Additional details": "Weitere Angaben",
  Notifications: "Benachrichtigungen",
  "Mark as read": "Als gelesen markieren",
  "Assigned by": "Zugewiesen von",
  "No new assignments": "Keine neuen Zuweisungen",
  "Choose a future reminder": "Wähle eine zukünftige Erinnerung",
  "Choose a due date for repetition":
    "Wähle ein Fälligkeitsdatum für die Wiederholung",
  "Try again in a minute": "Versuche es in einer Minute erneut",
  "Use 2–32 letters, numbers, dots, underscores or dashes":
    "Verwende 2–32 Buchstaben, Ziffern, Punkte, Unter- oder Bindestriche",
  "Use 10–200 characters for your password":
    "Verwende 10–200 Zeichen für dein Passwort",
  "Invalid or expired invitation": "Ungültige oder abgelaufene Einladung",
  "Username taken": "Benutzername vergeben",
  "Incorrect username or password": "Benutzername oder Passwort falsch",
  "Sign in again": "Bitte erneut anmelden",
  "Only the first account can invite": "Nur das erste Konto kann einladen",
  "Project unavailable": "Projekt nicht verfügbar",
  "Owner only": "Nur für den Eigentümer",
  "Enter your partner’s registered username":
    "Gib den registrierten Benutzernamen der anderen Person ein",
  "Move or delete all tasks first, including completed tasks":
    "Verschiebe oder lösche zuerst alle Aufgaben, auch die erledigten",
  "Task unavailable": "Aufgabe nicht verfügbar",
  "Task changed. Reopen it to see the latest version.":
    "Die Aufgabe wurde geändert. Öffne sie erneut für die aktuelle Version.",
  "Invalid request": "Ungültige Eingabe",
  "Request failed": "Anfrage fehlgeschlagen",
  "Move or delete subtasks first":
    "Verschiebe oder lösche zuerst die Unteraufgaben",
  "Section contains tasks": "Der Abschnitt enthält noch Aufgaben",
  "Invalid parent task": "Ungültige übergeordnete Aufgabe",
};
export const L = (s) => (lang === "de" && Object.hasOwn(de, s) ? de[s] : s);
