// "Rewind des fêtes": the year's advent calendar, offered once from December 25 to January 30, before the monthly
// rewind, and kept at the top of "Mes rewinds".
import { expect, test, type Page } from "@playwright/test";
import AxeBuilder from "@axe-core/playwright";
import { importDemo } from "./helpers.ts";

const calendar = (page: Page) => page.locator("dialog.winter-dialog[open]");
const closeCalendar = (page: Page) => calendar(page).getByRole("button", { name: "Fermer le rewind" }).click();

/** The demo data, then the site opened again on another day. */
async function openOn(page: Page, time: string) {
  await page.clock.setSystemTime(time);
  await page.goto("./");
  await page.reload();
  await page.locator("html[data-ready]").waitFor({ state: "attached" });
}

test("offered once from December 25, before the rewind of the month, and kept in Mes rewinds", async ({ page }) => {
  await importDemo(page, { rewindSeen: false });
  await openOn(page, "2026-12-24T15:00:00+01:00");
  // The day before: only the rewind of November.
  await expect(page.locator("dialog.rewind-dialog[open]")).toBeVisible();
  await expect(calendar(page)).toHaveCount(0);

  await openOn(page, "2026-12-26T15:00:00+01:00");
  await expect(calendar(page).getByRole("heading", { name: "Le rewind des fêtes 2026" })).toBeVisible();
  await expect(calendar(page)).toContainText("Du 1er janvier au 26 décembre 2026.");
  await expect(page.locator("dialog.rewind-dialog")).toHaveCount(0);
  await closeCalendar(page);
  await expect(calendar(page)).toHaveCount(0);
  await page.locator("dialog.rewind-dialog[open]").getByRole("button", { name: "Fermer le rewind" }).click();

  // Seen: neither opens again.
  await openOn(page, "2026-12-27T15:00:00+01:00");
  await page.waitForTimeout(300);
  await expect(page.locator("dialog[open]")).toHaveCount(0);

  await page.goto("./#p");
  await page.getByRole("button", { name: "Mes rewinds" }).click();
  const cards = page.locator("dialog[open] .rewind-months > button");
  await expect(cards.first()).toContainText("Rewind des fêtes");
  await expect(cards.first()).toHaveClass(/featured/);
  await cards.first().click();
  await closeCalendar(page);
  await expect(page.locator("dialog[open] .rewind-library")).toBeVisible();
});

test("never opens over the terms to accept: it follows the agreement", async ({ page }) => {
  await importDemo(page);
  await page.evaluate(() => localStorage.removeItem("track.legalGuest"));
  await openOn(page, "2026-12-26T15:00:00+01:00");
  const terms = page.locator("dialog[data-terms]");
  await expect(terms).toBeVisible();
  await expect(calendar(page)).toHaveCount(0);
  await terms.getByRole("checkbox").check();
  await terms.getByRole("button", { name: "Continuer" }).click();
  await expect(calendar(page)).toBeVisible();
});

test("not offered after January 30, but the finished year stays in Mes rewinds", async ({ page }) => {
  await importDemo(page);
  await openOn(page, "2027-01-31T15:00:00+01:00");
  await page.waitForTimeout(300);
  await expect(calendar(page)).toHaveCount(0);
  await page.evaluate(() => document.querySelector<HTMLDialogElement>("dialog[open]")?.close());
  await page.goto("./#p");
  await page.getByRole("button", { name: "Mes rewinds" }).click();
  await page.locator("dialog[open] [data-year='2026']").click();
  await expect(calendar(page)).toContainText("Du 1er janvier au 31 décembre, d’après tes séries enregistrées.");
});

test("the calendar works with the keyboard alone, window by window", async ({ page }) => {
  await importDemo(page);
  await openOn(page, "2026-12-26T15:00:00+01:00");
  const windows = calendar(page).locator("[data-door]"), sheet = calendar(page).locator(".winter-page");
  await expect(windows.first()).toHaveAccessibleName("Fenêtre 1, à ouvrir");
  await page.keyboard.press("Tab");
  await expect(windows.first()).toBeFocused();
  await page.keyboard.press("ArrowRight");
  await page.keyboard.press("ArrowDown");
  await expect(windows.nth(4)).toBeFocused();
  await page.keyboard.press("ArrowUp");
  await page.keyboard.press("Enter");
  await expect(sheet.getByRole("heading", { level: 2 })).toBeFocused();
  await expect(sheet).toContainText("Statistique loufoque");
  await page.keyboard.press("ArrowRight");
  await expect(sheet).toContainText("Statistique sérieuse");
  // Échap: back to the calendar, on the window just read, now open.
  await page.keyboard.press("Escape");
  await expect(sheet).toBeHidden();
  await expect(windows.nth(2)).toBeFocused();
  await expect(windows.nth(2)).toHaveAccessibleName(/^Une année bien chargée\. .+ tonnes de volume$/);
  await expect(windows.nth(3)).toHaveAccessibleName("Fenêtre 4, à ouvrir");

  // To the end: the verdict closes the calendar.
  await page.keyboard.press("Enter");
  for (let left = await windows.count() - 3; left > 0; left--) await sheet.getByRole("button", { name: "Fenêtre suivante" }).click();
  await expect(sheet.getByRole("heading", { level: 2 })).toHaveText("Le verdict du Père Noël");
  await page.keyboard.press("ArrowRight"); // Nothing after the last window: only its button closes.
  await sheet.getByRole("button", { name: "Bonne année !" }).click();
  await expect(calendar(page)).toHaveCount(0);
});

/** Opens each window in turn (at once, without animations) and runs `check` on its page. */
async function eachWindow(page: Page, check: (label: string) => Promise<void>) {
  await page.emulateMedia({ reducedMotion: "reduce" });
  await importDemo(page);
  await openOn(page, "2026-12-26T15:00:00+01:00");
  await calendar(page).waitFor();
  await check("calendrier fermé");
  const doors = calendar(page).locator("[data-door]"), count = await doors.count();
  expect(count).toBeGreaterThan(5);
  for (let i = 0; i < count; i++) {
    await doors.nth(i).click();
    await check(`fenêtre ${i + 1}`);
    await page.keyboard.press("Escape");
  }
  await check("calendrier ouvert");
}

test("no accessibility problem in the calendar and its windows", async ({ page }) => {
  const found: string[] = [];
  await eachWindow(page, async label => {
    const { violations } = await new AxeBuilder({ page }).include("dialog.winter-dialog").analyze();
    found.push(...violations.map(v => `${label} ${v.id}: ${v.nodes.slice(0, 3).map(n => `${n.target.join(" ")} ${n.failureSummary}`).join(" | ")}`));
  });
  expect(found, found.join("\n")).toEqual([]);
});

test("nothing overflows, on phones and computers", async ({ page }) => {
  // Sideways: a scrollable part wider than its box, or a text cut by its window.
  const overflowing = (width: number) => page.evaluate(width => document.querySelector("dialog.winter-dialog")!.clientWidth !== width ? [`not ${width} px wide yet`] : [...document.querySelectorAll(".winter-calendar, .winter-panel, .winter-page, .winter-page-scroll, .winter-page-body, .open .winter-inside, .winter-page-nav, .winter-stats p, .winter-podium li")]
    .filter(e => e.getClientRects().length && e.scrollWidth > e.clientWidth + 1).map(e => `${e.className} ${e.textContent} ${e.scrollWidth} > ${e.clientWidth}`), width);
  await eachWindow(page, async label => {
    for (const [width, height] of [[320, 568], [844, 390], [1440, 900], [412, 839]]) {
      await page.setViewportSize({ width, height });
      // Polled: the emulated phone applies a new size in several steps, and shows the old one at first.
      await expect.poll(() => overflowing(width), `${width}×${height}, ${label}`).toEqual([]);
    }
  });
});
