import test from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";

const read = (path) =>
  readFileSync(new URL(path, import.meta.url), "utf8").replaceAll("\r", "");
const css = read("../public/themes.css");
const kotlin = read(
  "../mobile/androidApp/src/main/kotlin/app/pairlist/ui/Themes.kt",
);

// { lemon: { bg: ["#ffffff", "#121726"], … }, … } as [light, dark]
const themes = Object.fromEntries(
  [...css.matchAll(/\[data-palette="(\w+)"\] \{([^}]+)\}/g)].map(
    ([, id, body]) => [
      id,
      Object.fromEntries(
        [...body.matchAll(/--([\w-]+): ([^;]*#[^;]+);/g)].map(
          ([, name, value]) => {
            const colors = value.match(/#[0-9a-f]{6}/g);
            return [name, [colors[0], colors.at(-1)]];
          },
        ),
      ),
    ],
  ),
);

const luminance = (hex) =>
  [1, 3, 5]
    .map((i) => parseInt(hex.slice(i, i + 2), 16) / 255)
    .map((v) => (v <= 0.04045 ? v / 12.92 : ((v + 0.055) / 1.055) ** 2.4))
    .reduce((sum, v, i) => sum + v * [0.2126, 0.7152, 0.0722][i], 0);
const contrast = (a, b) => {
  const [low, high] = [luminance(a), luminance(b)].sort((x, y) => x - y);
  return (high + 0.05) / (low + 0.05);
};

test("text stays readable in every theme, light and dark", () => {
  assert.equal(Object.keys(themes).length, 7);
  for (const [id, colors] of Object.entries(themes))
    for (const mode of [0, 1])
      for (const [text, back] of [
        ["ink", "bg"],
        ["ink", "surface"],
        ["muted", "bg"],
        ["muted", "surface"],
        ["danger", "bg"],
        ["on-accent", "accent"],
        ["on-partner", "partner"],
        ["on-brand", "brand"],
        ["high-muted", "high"],
      ]) {
        const ratio = contrast(colors[text][mode], colors[back][mode]);
        assert.ok(
          ratio >= 4.5,
          `${id} ${["light", "dark"][mode]}: ${text} on ${back} is ${ratio.toFixed(2)}`,
        );
      }
});

test("the circle to complete a task stands out in every theme", () => {
  for (const [id, colors] of Object.entries(themes))
    for (const mode of [0, 1])
      // Open tasks in the dark sit on the surface color.
      for (const back of ["bg", "surface"]) {
        const ratio = contrast(colors.check[mode], colors[back][mode]);
        assert.ok(
          ratio >= 3,
          `${id} ${["light", "dark"][mode]}: check on ${back} is ${ratio.toFixed(2)}`,
        );
      }
});

test("orange and the borders of text fields stand out in every theme", () => {
  const style = read("../public/style.css"),
    orange = style.match(/--p2: light-dark\(([^)]+)\)/)[1].split(", "),
    part = style.match(/var\(--field\) (\d+)%, var\(--check\)/)[1] / 100,
    mix = (a, b) =>
      "#" +
      [1, 3, 5]
        .map((i) =>
          Math.round(
            parseInt(a.slice(i, i + 2), 16) * part +
              parseInt(b.slice(i, i + 2), 16) * (1 - part),
          )
            .toString(16)
            .padStart(2, "0"),
        )
        .join("");
  for (const [id, colors] of Object.entries(themes)) {
    const edge = contrast(mix(colors.field[0], colors.check[0]), colors.bg[0]);
    assert.ok(edge >= 3, `${id} light: field border is ${edge.toFixed(2)}`);
    for (const mode of [0, 1])
      for (const back of ["bg", "surface"]) {
        const ratio = contrast(orange[mode], colors[back][mode]);
        assert.ok(
          ratio >= 3,
          `${id} ${["light", "dark"][mode]}: orange on ${back} is ${ratio.toFixed(2)}`,
        );
      }
  }
  const tokens = read(
    "../mobile/androidApp/src/main/kotlin/app/pairlist/ui/Tokens.kt",
  );
  assert.deepEqual(
    [...tokens.matchAll(/val p2(?:Light|Dark) = Color\(0xff(\w+)\)/g)].map(
      (m) => "#" + m[1],
    ),
    orange,
  );
});

test("due dates stay readable in every theme, light and dark", () => {
  const style = read("../public/style.css");
  for (const name of ["today", "tomorrow", "week"]) {
    const tones = style
      .match(new RegExp(`--${name}: light-dark\\(([^)]+)\\)`))[1]
      .split(", ");
    for (const [id, colors] of Object.entries(themes))
      for (const mode of [0, 1])
        for (const back of ["bg", "surface"]) {
          const ratio = contrast(tones[mode], colors[back][mode]);
          assert.ok(
            ratio >= 4.5,
            `${id} ${["light", "dark"][mode]}: ${name} on ${back} is ${ratio.toFixed(2)}`,
          );
        }
  }
});

test("every theme can be picked and its font is served and kept offline", () => {
  const picker = read("../public/extras.js").match(
    /const themes = \[(.+?)\n\]/s,
  );
  assert.deepEqual(
    [...picker[1].matchAll(/\["(\w+)"/g)].map((m) => m[1]),
    Object.keys(themes),
  );
  const fonts = css.match(/\/fonts\/[\w.]+\.woff2/g);
  assert.equal(fonts.length, 7);
  for (const path of [...fonts, "/themes.css", "/theme.js"]) {
    assert.ok(read("../server/index.js").includes(`"${path}"`), path);
    assert.ok(read("../public/sw.js").includes(`"${path}"`), path);
  }
});

test("Android has the same themes", () => {
  const android = [
    ...kotlin.matchAll(
      /"(\w+)", "\w+", variable\(.+?brand = (.+?), onBrand = (.+?),\n\s+light = Palette\((.+?)\n\t\t\),\n\s+dark = Palette\((.+?)\n\t\t\)/gs,
    ),
  ];
  assert.deepEqual(
    android.map((m) => m[1]),
    Object.keys(themes),
  );
  const hex = (color) => "#" + color.match(/0xff([0-9a-f]{6})/)[1];
  for (const [, id, brand, onBrand, ...modes] of android) {
    assert.equal(hex(brand), themes[id].brand[0]);
    assert.equal(hex(onBrand), themes[id]["on-brand"][0]);
    modes.forEach((body, mode) => {
      const colors = [...body.matchAll(/(\w+) = (Color\(\w+\))/g)];
      assert.equal(colors.length, 13);
      for (const [, name, color] of colors) {
        const token = name.replace(/[A-Z]/g, (c) => "-" + c.toLowerCase());
        assert.equal(hex(color), themes[id][token][mode], `${id} ${name}`);
      }
    });
  }
});
