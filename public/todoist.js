import { tr, esc } from "./extras.js";

function encode(file) {
  return new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onload = () =>
      resolve({
        name: file.name,
        data: /** @type {string} */ (reader.result).split(",")[1],
      });
    reader.onerror = () => reject(reader.error);
    reader.readAsDataURL(file);
  });
}

const taskCount = (n) =>
  n + " " + (n === 1 ? tr("Aufgabe", "task") : tr("Aufgaben", "tasks"));
function projectRow(project) {
  const { name, tasks, sections, duplicate, people, comments } = project;
  const review = tasks.filter((t) => t.raw).length;
  return `<fieldset class="import-row">
 <label class="literal"><input type="checkbox" class="pick" ${duplicate ? "disabled" : "checked"}><strong>${esc(name)}</strong></label>
 <small>${taskCount(tasks.length)} · ${sections} ${sections === 1 ? tr("Abschnitt", "section") : tr("Abschnitte", "sections")}${comments ? " · " + comments + " " + tr("Projektkommentare", "project comments") : ""}</small>
 ${
   duplicate
     ? `<p>${tr("Bereits importiert", "Already imported")}</p>`
     : `
 <details><summary>${tr("Projekt & Freigabe", "Project & sharing")} · <span>${tr("Privat", "Private")}</span></summary>
 <label>${tr("Neuer Projektname", "New project name")}<input class="project-name" maxlength="100" required value="${esc(name)}"></label>
 <label>${tr("Teilen mit", "Share with")}<input autocomplete="off" class="guest" maxlength="32" placeholder="${tr("Pairlist-Benutzername (optional)", "Pairlist username (optional)")}"></label>
 <small>${tr("Diese Person kann alle Aufgaben sehen und bearbeiten.", "This person can view and edit every task.")}</small>
 ${people.map((person) => `<label>${esc(person.split(" (")[0])}<select><option value="">${tr("Nur in Notizen", "Notes only")}</option><option value="me">${tr("Mir zuweisen", "Assign to me")}</option><option value="guest" disabled>${tr("Partner zuweisen", "Assign to partner")}</option></select></label>`).join("")}
 </details>
 ${
   tasks.length
     ? `<details><summary>${review ? review + " " + (review === 1 ? tr("Termin prüfen", "date to review") : tr("Termine prüfen", "dates to review")) : tr("Aufgaben ansehen", "View tasks")}</summary>
 ${tasks
   .map(
     (
       t,
       i,
     ) => `<div class="import-task">${t.parent != null ? "↳ " : ""}${esc(t.title)} ${t.due ? "<small>" + esc(t.due + (t.time ? " " + t.time : "")) + "</small>" : ""}
 ${t.raw ? `<label>${esc(t.raw)} · ${t.repeat ? tr("Nächste Wiederholung", "Next occurrence") : tr("Datum", "Date")}<input type="date" data-index="${i}" value="${esc(t.next || "")}"></label>` : ""}</div>`,
   )
   .join("")}
 </details>`
     : ""
 }`
 }
 </fieldset>`;
}

export function importTodoist({ api, dialog, modal, refresh, me }) {
  const title = tr("Aus Todoist importieren", "Import from Todoist");
  dialog(
    title,
    `<div class="todoist">
 <p>${tr("Wähle ein Todoist-Backup (ZIP) oder exportiere einzelne Projekte über „Import und Export“ als CSV.", "Choose a Todoist backup (ZIP) or export individual projects as CSV using “Import & export”.")}</p>
 <label>${tr("Dateien auswählen", "Choose files")}<input type="file" accept=".zip,.csv" multiple required></label>
 <small>${tr("Bis 5 MiB. Pairlist liest die Dateien auf deinem Server. Erst nach der Vorschau werden Projekte angelegt.", "Up to 5 MiB. Pairlist reads files on your server. Projects are created only after preview.")}</small></div>`,
    null,
    `<button class="primary">${tr("Vorschau", "Preview")}</button>`,
  );
  const form = modal.querySelector("form"),
    box = form.querySelector(".todoist"),
    submit = form.querySelector(".primary");
  const status = document.createElement("p");
  status.setAttribute("role", "status");
  form.querySelector("footer").before(status);
  const payload = {
    accountId: me.id,
    zone: Intl.DateTimeFormat().resolvedOptions().timeZone,
  };
  modal.addEventListener(
    "close",
    () => {
      if (form.isConnected && !modal.open) form.remove();
    },
    { once: true },
  );
  let projects;
  const rows = () => [...box.querySelectorAll("fieldset")];
  function update() {
    let count = 0;
    for (const row of rows()) {
      const picked = row.querySelector(".pick").checked;
      count += Number(picked);
      for (const el of row.querySelectorAll("input:not(.pick),select"))
        el.disabled = !picked;
      const guest = row.querySelector(".guest")?.value.trim();
      if (!row.querySelector("summary")) continue;
      row.querySelector("summary span").textContent =
        guest || tr("Privat", "Private");
      for (const select of row.querySelectorAll("select")) {
        select.lastElementChild.disabled = !guest;
        if (!guest && select.value === "guest") select.value = "";
      }
    }
    const toggle = box.querySelector(".import-toggle");
    if (toggle)
      toggle.textContent = box.querySelector(".pick:enabled:not(:checked)")
        ? tr("Alle auswählen", "Select all")
        : tr("Alle abwählen", "Deselect all");
    submit.disabled = !count;
    submit.textContent = tr("Importieren", "Import") + " (" + count + ")";
  }
  form.addEventListener(
    "invalid",
    (e) => {
      const panel = e.target.closest("details");
      if (panel) panel.open = true;
    },
    true,
  );
  form.onsubmit = async (e) => {
    e.preventDefault();
    if (submit.disabled) return;
    submit.disabled = true;
    status.textContent = tr("Bitte warten …", "Please wait …");
    try {
      if (!projects) {
        const files = [...box.querySelector("input").files];
        if (files.reduce((sum, f) => sum + f.size, 0) > 5 * 1024 * 1024)
          throw Error(tr("Maximal 5 MiB", "5 MiB maximum"));
        payload.files = await Promise.all(files.map(encode));
        const result = await api("todoistPreview", payload);
        if (!modal.open || !form.isConnected) return;
        projects = result.projects;
        box.innerHTML = `<p>${tr("Jedes gewählte Projekt wird neu und privat angelegt, sofern du es nicht ausdrücklich teilst.", "Each selected project is created separately and stays private unless you share it.")}</p>
 <small>${tr("Uhrzeiten werden zu Erinnerungen. Offene Termine, Todoist-Erinnerungen und Aufgabenkommentare bleiben als Notizen erhalten. Für Wiederholungen bitte das vorgeschlagene nächste Datum prüfen. Anhänge werden nicht heruntergeladen.", "Times become reminders. Unresolved dates, Todoist reminders and task comments are kept in notes. Check the suggested next date of each recurrence. Attachments are not downloaded.")}</small>
 ${projects.map(projectRow).join("")}`;
        if (projects.filter((p) => !p.duplicate).length > 1) {
          const toggle = document.createElement("button");
          toggle.type = "button";
          toggle.className = "import-toggle";
          toggle.textContent = tr("Alle abwählen", "Deselect all");
          toggle.onclick = () => {
            const picks = [...box.querySelectorAll(".pick:enabled")];
            const select = picks.some((p) => !p.checked);
            for (const pick of picks) pick.checked = select;
            update();
          };
          box.querySelector("fieldset").before(toggle);
        }
        box.oninput = update;
        const back = document.createElement("button");
        back.type = "button";
        back.textContent = tr("Zurück", "Back");
        back.onclick = () => importTodoist({ api, dialog, modal, refresh, me });
        submit.before(back);
        status.textContent = "";
        modal.scrollTop = 0;
        update();
        return;
      }
      const selected = [];
      rows().forEach((row, i) => {
        if (!row.querySelector(".pick").checked) return;
        const dates = {};
        for (const input of row.querySelectorAll("[data-index]"))
          if (input.value) dates[input.dataset.index] = input.value;
        selected.push({
          key: projects[i].key,
          name: row.querySelector(".project-name").value.trim(),
          guest: row.querySelector(".guest").value.trim(),
          people: [...row.querySelectorAll("select")].map((s) => s.value),
          dates,
        });
      });
      const shared = selected.filter((p) => p.guest);
      if (
        shared.length &&
        !confirm(
          tr("Diese Projekte teilen?", "Share these projects?") +
            "\n" +
            shared.map((p) => p.name + " → " + p.guest).join("\n"),
        )
      ) {
        status.textContent = "";
        update();
        return;
      }
      box.inert = true;
      form.querySelector("footer").inert = true;
      const { imported, batch } = await api("todoistImport", {
        ...payload,
        selected,
      });
      if (form.isConnected && modal.open) {
        dialog(
          tr("Import abgeschlossen", "Import complete"),
          `<p>${imported.length} ${imported.length === 1 ? tr("Projekt", "project") : tr("Projekte", "projects")} · ${taskCount(imported.reduce((n, p) => n + p.count, 0))}</p>
          <small role="status">${tr("Du kannst den Import hier 15 Minuten lang rückgängig machen, solange niemand die Projekte ändert.", "You can undo this import here for 15 minutes if the projects remain unchanged.")}</small>`,
          null,
          `<button type="button" class="undo">${tr("Rückgängig", "Undo")}</button><button type="button" class="primary" data-a="close">${tr("Fertig", "Done")}</button>`,
        );
        const undo = modal.querySelector(".undo"),
          hint = modal.querySelector("small");
        undo.onclick = async () => {
          if (
            !confirm(
              tr(
                "Alle Projekte dieses Imports wieder entfernen?",
                "Remove all projects from this import?",
              ),
            )
          )
            return;
          undo.disabled = true;
          try {
            await api("todoistUndo", { accountId: me.id, batch });
            if (undo.isConnected) modal.close();
            await refresh(true);
          } catch (error) {
            hint.textContent =
              error.status === 409
                ? tr(
                    "Die Projekte wurden geändert oder die Zeit ist abgelaufen. Es wurde nichts entfernt.",
                    "Projects changed or time expired. Nothing was removed.",
                  )
                : error.message;
            undo.disabled = error.status === 409;
          }
        };
      }
      await refresh(true);
    } catch (error) {
      box.inert = false;
      form.querySelector("footer").inert = false;
      submit.disabled = false;
      const messages = new Map([
        [
          "No projects",
          tr(
            "Keine Projekte in diesem Export gefunden.",
            "No projects found in this export.",
          ),
        ],
        [
          "Check file names and sizes",
          tr(
            "Bitte höchstens 100 verschiedene CSV-Dateien mit insgesamt maximal 8 MiB entpackter Größe wählen.",
            "Choose up to 100 distinct CSV files totalling at most 8 MiB uncompressed.",
          ),
        ],
        [
          "Duplicate or missing project",
          tr(
            "Bitte jedes Projekt nur einmal auswählen und den Dateinamen prüfen.",
            "Choose each project once and check file names.",
          ),
        ],
        [
          "Too many rows",
          tr(
            "Bitte den Export aufteilen. Maximal 15.000 Zeilen pro Import.",
            "Split the export into batches of up to 15,000 rows.",
          ),
        ],
        [
          "Invalid subtask",
          tr(
            "Die Einrückung einer Unteraufgabe ist ungültig.",
            "Invalid subtask indentation.",
          ),
        ],
        [
          "Notes exceed 4000 characters",
          tr(
            "Eine Notiz überschreitet 4.000 Zeichen. Bitte die CSV prüfen.",
            "A note exceeds 4,000 characters. Check the CSV.",
          ),
        ],
        [
          "Invalid task or field too long",
          tr(
            "Bitte Aufgabentitel, Prioritäten und Etiketten prüfen. Titel dürfen maximal 300 Zeichen enthalten.",
            "Check task titles, priorities and labels. Titles can contain up to 300 characters.",
          ),
        ],
        [
          "Invalid section",
          tr(
            "Ein Abschnittsname ist leer oder länger als 80 Zeichen.",
            "A section name is empty or longer than 80 characters.",
          ),
        ],
        [
          "Unsupported row type",
          tr(
            "Die CSV enthält einen unbekannten Zeilentyp.",
            "The CSV contains an unknown row type.",
          ),
        ],
        [
          "Invalid Todoist export",
          tr(
            "Ungültiger Todoist-Export. Bitte ZIP oder CSV prüfen.",
            "Invalid Todoist export. Check your ZIP or CSV.",
          ),
        ],
        [
          "Project name taken",
          tr(
            "Projektname bereits vergeben. Bitte den Namen ändern.",
            "Project name taken. Choose a new name.",
          ),
        ],
        [
          "Already imported",
          tr(
            "Bereits importiert. Bitte Vorschau neu laden.",
            "Already imported. Reload the preview.",
          ),
        ],
        [
          "Check partner name",
          tr(
            "Bitte den Pairlist-Benutzernamen prüfen.",
            "Check the Pairlist username.",
          ),
        ],
        [
          "Server unreachable",
          tr(
            "Verbindung unterbrochen. Bitte vor einem neuen Versuch die Projekte prüfen.",
            "Connection lost. Check your projects before retrying.",
          ),
        ],
      ]);
      if (error.message === "Project name taken") {
        for (const panel of box.querySelectorAll("details:first-of-type"))
          panel.open = true;
      }
      status.textContent = messages.get(error.message) || error.message;
      status.scrollIntoView({ block: "nearest" });
    }
  };
}
