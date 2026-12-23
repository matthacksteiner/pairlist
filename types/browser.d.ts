// Globals of the web app that come from classic scripts, not from modules.

/**
 * `public/icons.min.js`, the bundled Lucide icons. Finished icons are drawn
 * again as well, so `root` names the part that changed.
 */
declare const lucide: { createIcons(options?: { root?: Element }): void };

/** The bridge the Android WebView app adds as `window.PairAndroid`. */
interface PairAndroid {
  changeServer(): void;
  enable(): void;
  invalidate?(): void;
  isLive?(): boolean;
  live?(on: boolean): void;
  language?(lang: string): void;
  sync(tasks: string): void;
}

/**
 * A language file in `public/lang/`: the English text of the code mapped to
 * the translation. A plural gives one text per plural form of the language.
 */
type Words = Record<
  string,
  string | ({ other: string } & Partial<Record<Intl.LDMLPluralRule, string>>)
>;

/** An event whose target is known, for listeners on a whole area. */
type Targeted<E extends Event = Event, T = HTMLElement> = E & { target: T };

interface Window {
  PairAndroid?: PairAndroid;
}

// The app looks up only HTML elements by CSS selector, so a selector that is
// not a tag name gives an HTMLElement instead of an Element. Tag names keep
// their own types; these overloads come first, so they are repeated here.
interface ParentNode {
  querySelector<K extends keyof HTMLElementTagNameMap>(
    selectors: K,
  ): HTMLElementTagNameMap[K] | null;
  querySelector<K extends keyof SVGElementTagNameMap>(
    selectors: K,
  ): SVGElementTagNameMap[K] | null;
  querySelector<E extends Element = HTMLElement>(selectors: string): E | null;
  querySelectorAll<K extends keyof HTMLElementTagNameMap>(
    selectors: K,
  ): NodeListOf<HTMLElementTagNameMap[K]>;
  querySelectorAll<K extends keyof SVGElementTagNameMap>(
    selectors: K,
  ): NodeListOf<SVGElementTagNameMap[K]>;
  querySelectorAll<E extends Element = HTMLElement>(
    selectors: string,
  ): NodeListOf<E>;
}

interface Element {
  closest<K extends keyof HTMLElementTagNameMap>(
    selectors: K,
  ): HTMLElementTagNameMap[K] | null;
  closest<E extends Element = HTMLElement>(selectors: string): E | null;
}
