// Runs in the head before the first paint, so a saved theme never flashes.
// app.js calls applyTheme() again after a change in the account dialog.
function applyTheme() {
  const root = document.documentElement;
  const mode = localStorage.getItem("appearance") || "system";
  root.dataset.theme =
    mode === "system"
      ? matchMedia("(prefers-color-scheme: dark)").matches
        ? "dark"
        : "light"
      : mode;
  root.dataset.palette = localStorage.getItem("palette") || "lemon";
  // The bars of the browser and the installed app take the page color.
  const { backgroundColor } = getComputedStyle(root);
  for (const meta of document.querySelectorAll(
    /** @type {"meta"} */ ('meta[name="theme-color"]'),
  ))
    meta.content = backgroundColor;
}
applyTheme();
matchMedia("(prefers-color-scheme: dark)").addEventListener(
  "change",
  applyTheme,
);
addEventListener("storage", applyTheme);
