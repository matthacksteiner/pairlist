import { esc } from "./extras.js";
import { L, plural } from "./language.js";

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

const taskCount = (n) => plural(n, "{n} task", "{n} tasks");
function projectRow(project) {
  const { name, tasks, sections, duplicate, people, comments } = project;
  const review = tasks.filter((t) => t.raw).length;
  return `<fieldset class="import-row">
 <label class="literal"><input type="checkbox" class="pick" ${duplicate ? "disabled" : "checked"}><strong>${esc(name)}</strong></label>
 <small>${taskCount(tasks.length)} · ${plural(sections, "{n} section", "{n} sections")}${comments ? " · " + plural(comments, "{n} project comment", "{n} project comments") : ""}</small>
 ${
   duplicate
     ? `<p>${L("Already imported")}</p>`
     : `
 <details><summary>${L("Project & sharing")} · <span>${L("Private")}</span></summary>
 <label>${L("New project name")}<input class="project-name" maxlength="100" required value="${esc(name)}"></label>
 <label>${L("Share with")}<input autocomplete="off" class="guest" maxlength="32" placeholder="${L("Pairlist username (optional)")}"></label>
 <small>${L("This person can view and edit every task.")}</small>
 ${people.map((person) => `<label>${esc(person.split(" (")[0])}<select><option value="">${L("Notes only")}</option><option value="me">${L("Assign to me")}</option><option value="guest" disabled>${L("Assign to partner")}</option></select></label>`).join("")}
 </details>
 ${
   tasks.length
     ? `<details><summary>${review ? plural(review, "{n} date to review", "{n} dates to review") : L("View tasks")}</summary>
 ${tasks
   .map(
     (
       t,
       i,
     ) => `<div class="import-task">${t.parent != null ? "↳ " : ""}${esc(t.title)} ${t.due ? "<small>" + esc(t.due + (t.time ? " " + t.time : "")) + "</small>" : ""}
 ${t.raw ? `<label>${esc(t.raw)} · ${t.repeat ? L("Next occurrence") : L("Date")}<input type="date" data-index="${i}" value="${esc(t.next || "")}"></label>` : ""}</div>`,
   )
   .join("")}
 </details>`
     : ""
 }`
 }
 </fieldset>`;
}

export function importTodoist({ api, dialog, modal, refresh, me }) {
  const title = L("Import from Todoist");
  dialog(
    title,
    `<div class="todoist">
 <p>${L("Choose a Todoist backup (ZIP) or export individual projects as CSV using “Import & export”.")}</p>
 <label>${L("Choose files")}<input type="file" accept=".zip,.csv" multiple required></label>
 <small>${L("Up to 5 MiB. Pairlist reads files on your server. Projects are created only after preview.")}</small></div>`,
    null,
    `<button class="primary">${L("Preview")}</button>`,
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
      row.querySelector("summary span").textContent = guest || L("Private");
      for (const select of row.querySelectorAll("select")) {
        select.lastElementChild.disabled = !guest;
        if (!guest && select.value === "guest") select.value = "";
      }
    }
    const toggle = box.querySelector(".import-toggle");
    if (toggle)
      toggle.textContent = box.querySelector(".pick:enabled:not(:checked)")
        ? L("Select all")
        : L("Deselect all");
    submit.disabled = !count;
    submit.textContent = L("Import") + " (" + count + ")";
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
    status.textContent = L("Please wait …");
    try {
      if (!projects) {
        const files = [...box.querySelector("input").files];
        if (files.reduce((sum, f) => sum + f.size, 0) > 5 * 1024 * 1024)
          throw Error(L("5 MiB maximum"));
        payload.files = await Promise.all(files.map(encode));
        const result = await api("todoistPreview", payload);
        if (!modal.open || !form.isConnected) return;
        projects = result.projects;
        box.innerHTML = `<p>${L("Each selected project is created separately and stays private unless you share it.")}</p>
 <small>${L("Times become reminders. Unresolved dates, Todoist reminders and task comments are kept in notes. Check the suggested next date of each recurrence. Attachments are not downloaded.")}</small>
 ${projects.map(projectRow).join("")}`;
        if (projects.filter((p) => !p.duplicate).length > 1) {
          const toggle = document.createElement("button");
          toggle.type = "button";
          toggle.className = "import-toggle";
          toggle.textContent = L("Deselect all");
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
        back.textContent = L("Back");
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
          L("Share these projects?") +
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
          L("Import complete"),
          `<p>${plural(imported.length, "{n} project", "{n} projects")} · ${taskCount(imported.reduce((n, p) => n + p.count, 0))}</p>
          <small role="status">${L("You can undo this import here for 15 minutes if the projects remain unchanged.")}</small>`,
          null,
          `<button type="button" class="undo">${L("Undo")}</button><button type="button" class="primary" data-a="close">${L("Done")}</button>`,
        );
        const undo = modal.querySelector(".undo"),
          hint = modal.querySelector("small");
        undo.onclick = async () => {
          if (!confirm(L("Remove all projects from this import?"))) return;
          undo.disabled = true;
          try {
            await api("todoistUndo", { accountId: me.id, batch });
            if (undo.isConnected) modal.close();
            await refresh(true);
          } catch (error) {
            hint.textContent =
              error.status === 409
                ? L("Projects changed or time expired. Nothing was removed.")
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
        ["No projects", L("No projects found in this export.")],
        [
          "Check file names and sizes",
          L(
            "Choose up to 100 distinct CSV files totalling at most 8 MiB uncompressed.",
          ),
        ],
        [
          "Duplicate or missing project",
          L("Choose each project once and check file names."),
        ],
        [
          "Too many rows",
          L("Split the export into batches of up to 15,000 rows."),
        ],
        ["Invalid subtask", L("Invalid subtask indentation.")],
        [
          "Notes exceed 4000 characters",
          L("A note exceeds 4,000 characters. Check the CSV."),
        ],
        [
          "Invalid task or field too long",
          L(
            "Check task titles, priorities and labels. Titles can contain up to 300 characters.",
          ),
        ],
        [
          "Invalid section",
          L("A section name is empty or longer than 80 characters."),
        ],
        ["Unsupported row type", L("The CSV contains an unknown row type.")],
        [
          "Invalid Todoist export",
          L("Invalid Todoist export. Check your ZIP or CSV."),
        ],
        ["Project name taken", L("Project name taken. Choose a new name.")],
        ["Already imported", L("Already imported. Reload the preview.")],
        ["Check partner name", L("Check the Pairlist username.")],
        [
          "Server unreachable",
          L("Connection lost. Check your projects before retrying."),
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
