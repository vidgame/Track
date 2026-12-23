// Accessibility: axe-core on every screen and dialog with the demo data, and on the empty first visit. Any problem
// fails the test, minor ones included (none is left).
import { expect, test } from "@playwright/test";
import AxeBuilder from "@axe-core/playwright";
import { importDemo } from "./helpers.ts";

const SCREENS = ["#", "#e/1", "#e/3", "#r", "#r/best", "#t", "#p", "#p/s"];

async function problems(page: import("@playwright/test").Page, label: string) {
  const { violations } = await new AxeBuilder({ page }).analyze();
  return violations
    .map(v => `${label} ${v.id}: ${v.help}\n    ${v.nodes.slice(0, 4).map(n => `${n.target.join(" ")} — ${n.failureSummary?.split("\n").slice(1, 2).join("")}`).join("\n    ")}`);
}

test("no accessibility problem on the first visit", async ({ page }) => {
  await page.goto("./");
  await page.locator("html[data-ready]").waitFor({ state: "attached" });
  const found = await problems(page, "# (vide)");
  expect(found, found.join("\n")).toEqual([]);
});

// Three tests rather than one: together they ran for almost 30 s, the limit of a test.
test("no accessibility problem with data", async ({ page }) => {
  await importDemo(page);
  const found: string[] = [];
  for (const screen of SCREENS) {
    await page.goto(`./${screen}`);
    await page.waitForTimeout(300);
    found.push(...await problems(page, screen));
  }
  expect(found, found.join("\n")).toEqual([]);
});

test("no accessibility problem in the dialogs", async ({ page }) => {
  await importDemo(page);
  const found: string[] = [];
  // Each one the screens open.
  const dialogs: [string, string, string][] = [
    ["#", "main [data-add]", "nouvel exercice"],
    ["#e/1", "main [data-add]", "nouvelle série"],
    ["#e/1", "main [data-edit]", "modifier l’exercice"],
    ["#e/1", "main [data-analysis]", "analyse IA"],
    ["#e/1", "main [data-methods]", "méthodes de calcul"],
    ["#e/1", "main .setrow", "actions d’une série"],
    ["#r", "main [data-add-goal]", "nouvel objectif"],
    ["#r", "main [data-levels]", "niveaux"],
    ["#r", "main [data-goal-menu]", "options d’un objectif"],
  ];
  for (const [screen, opener, label] of dialogs) {
    await page.goto(`./${screen}`);
    if (opener.includes("setrow")) await openLatestDay(page);
    await page.locator(opener).first().click();
    found.push(...await dialogProblems(page, `${screen} ${label}`));
  }
  expect(found, found.join("\n")).toEqual([]);
});

test("no accessibility problem in the searches and the actions of a set", async ({ page }) => {
  await importDemo(page);
  const found: string[] = [];
  // The search for the exercise of a goal, and the search of the home screen.
  await page.goto("./#r");
  await page.locator("main [data-add-goal]").click();
  await page.locator("dialog[open] [data-search]").first().click();
  await page.locator("dialog[open]").last().getByRole("searchbox").fill("s");
  found.push(...await problems(page, "#r recherche d’exercice d’un objectif"));
  await page.goto("./");
  await page.reload();
  await page.locator("main [data-search]").click();
  await page.keyboard.type("dev");
  await page.waitForTimeout(200);
  found.push(...await problems(page, "# recherche"));
  // Reached from the actions of a set: sharing it, editing it.
  for (const [action, label] of [["[data-share]", "partage"], ["[data-edit-set]", "modifier la série"]]) {
    await page.goto("./#e/1");
    await openLatestDay(page);
    await page.locator("main .setrow").first().click();
    await page.locator(`dialog[open] ${action}`).click();
    found.push(...await dialogProblems(page, `#e/1 ${label}`));
  }
  expect(found, found.join("\n")).toEqual([]);
});

test("no accessibility problem on tablets and computers", async ({ page }) => {
  const found: string[] = [];
  await page.setViewportSize({ width: 1440, height: 900 });
  for (const screen of ["#", "#e", "#r", "#r/best"]) {
    await page.goto(`./${screen}`);
    await page.locator("html[data-ready]").waitFor({ state: "attached" });
    found.push(...await problems(page, `${screen} (vide)`));
  }
  await importDemo(page);
  for (const [width, height] of [[768, 1024], [1440, 900]]) {
    await page.setViewportSize({ width, height });
    for (const screen of ["#", "#e", "#e/1", "#e/3", "#r", "#r/best", "#t", "#p"]) {
      await page.goto(`./${screen}`);
      await page.waitForTimeout(200);
      found.push(...await problems(page, `${width} ${screen}`));
    }
  }
  expect(found, found.join("\n")).toEqual([]);
});

async function openLatestDay(page: import("@playwright/test").Page) {
  await page.locator("main [data-day]").first().waitFor();
  if (!await page.locator("main .setrow").count()) await page.locator("main [data-day]").first().click();
}

async function dialogProblems(page: import("@playwright/test").Page, label: string) {
  await page.locator("dialog[open]").last().waitFor();
  await page.waitForTimeout(200);
  const found = await problems(page, label);
  await page.keyboard.press("Escape");
  return found;
}

test("with the system's reduce motion, nothing moves on any screen", async ({ page }) => {
  await page.emulateMedia({ reducedMotion: "reduce" });
  await importDemo(page);
  const moving = () => page.evaluate(() => [...document.querySelectorAll("*")].map(e => getComputedStyle(e))
    .filter(c => parseFloat(c.transitionDuration) > 0.01 || (c.animationName !== "none" && parseFloat(c.animationDuration) > 0.01)).length);
  for (const screen of SCREENS) {
    await page.goto(`./${screen}`);
    await page.locator("main h1").first().waitFor({ state: "attached" });
    expect(await moving(), screen).toBe(0);
  }
  // The same screens move without it: the test sees animations.
  await page.emulateMedia({ reducedMotion: "no-preference" });
  await page.goto("./#r");
  await page.locator("main h1").waitFor();
  expect(await moving()).toBeGreaterThan(0);
});

// Windows contrast themes (forced colors) drop gradients and author colours: a dialog with a gradient-only background
// became see-through, and the selected tab, filter or tile looked like the others.
test("with a contrast theme, dialogs are opaque and the selected choice stands out", async ({ page }) => {
  await page.emulateMedia({ forcedColors: "active" });
  await page.goto("./");
  await importDemo(page);
  const highlight = await page.evaluate(() => {
    const probe = document.body.appendChild(document.createElement("i"));
    probe.style.cssText = "forced-color-adjust: none; background: Highlight";
    const colour = getComputedStyle(probe).backgroundColor;
    probe.remove();
    return colour;
  });
  const background = (selector: string) => page.locator(selector).first().evaluate(e => getComputedStyle(e).backgroundColor);

  await page.goto("./#r");
  expect(await background('.underline-tabs a[aria-current="page"]')).toBe(highlight);
  expect(await background('nav.bottom a[aria-current="page"]')).toBe(highlight);

  await page.goto("./#t");
  const preset = page.locator(".presets .btn").first();
  expect(await preset.evaluate(e => parseFloat(getComputedStyle(e).borderTopWidth))).toBeGreaterThan(0);

  await page.goto("./#");
  await page.locator("[data-add]").click();
  const dialog = page.locator("dialog[open]");
  expect(await dialog.evaluate(e => getComputedStyle(e).backgroundColor)).not.toBe("rgba(0, 0, 0, 0)");
  await dialog.locator("[data-mode=custom]").click();
  expect(await background("dialog[open] [data-mode=custom]")).toBe(highlight);
  expect(await background("dialog[open] [data-mode=catalog]")).not.toBe(highlight);
});
