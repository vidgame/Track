// The terms are accepted before using Track without an account, as on the phone (ui/terms.ts).
import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { demoExport } from "./helpers.ts";

test.use({ storageState: { cookies: [], origins: [] } }); // a browser that never opened Track

const terms = (page: Page) => page.locator("dialog[data-terms]");
const ready = (page: Page) => page.locator("html[data-ready]").waitFor({ state: "attached" });
const accept = async (page: Page) => {
  await terms(page).getByRole("checkbox").check();
  await terms(page).getByRole("button", { name: "Continuer" }).click();
  await expect(terms(page)).toHaveCount(0);
};

test("first visit: Track opens once the terms are accepted, and does not ask again", async ({ page }) => {
  await page.goto("./");
  await ready(page);
  await expect(terms(page)).toBeVisible();
  await expect(terms(page).getByRole("checkbox")).not.toBeChecked();
  await expect(terms(page).getByRole("button", { name: "Continuer" })).toBeDisabled();
  await expect(terms(page).getByRole("link", { name: "conditions d’utilisation" })).toHaveAttribute("href", /terms\.html$/);
  await expect(terms(page).getByRole("link", { name: "politique de confidentialité" })).toHaveAttribute("href", /privacy\.html$/);
  // Neither Escape, a click outside, another page nor a reload goes past it.
  for (let i = 0; i < 3; i++) await page.keyboard.press("Escape");
  await expect(terms(page)).toBeVisible();
  await page.mouse.click(5, 5);
  await expect(terms(page)).toBeVisible();
  await page.goto("./#t");
  await expect(terms(page)).toBeVisible();
  await page.reload();
  await expect(terms(page)).toHaveCount(1);

  await accept(page);
  const kept = await page.evaluate(() => JSON.parse(localStorage.getItem("track.legalGuest")!));
  expect(kept).toMatchObject({ terms: expect.stringMatching(/^\d/), privacy: expect.stringMatching(/^\d/), acceptedAtMillis: expect.any(Number) });
  await page.reload();
  await ready(page);
  await expect(terms(page)).toHaveCount(0);
});

test("fits small phones and computers, without accessibility problem", async ({ page }) => {
  for (const [width, height] of [[320, 568], [844, 390], [1440, 900]] as const) {
    await page.setViewportSize({ width, height });
    await page.goto("./");
    await ready(page);
    const box = (await terms(page).boundingBox())!;
    expect(box.x, `${width}`).toBeGreaterThanOrEqual(0);
    expect(box.x + box.width, `${width}`).toBeLessThanOrEqual(width);
    expect(box.height, `${width}`).toBeLessThanOrEqual(height);
    const { violations } = await new AxeBuilder({ page }).analyze();
    expect(violations.map(v => `${width} ${v.id}: ${v.nodes[0].target}`)).toEqual([]);
  }
});

test("data already in the browser can be exported without accepting, and is still there afterwards", async ({ page }) => {
  await page.goto("./#p/s");
  await expect(terms(page).getByRole("button", { name: "Exporter mes données" })).toHaveCount(0); // nothing to export
  await accept(page);
  await page.locator("main input[type=file]").setInputFiles({ name: "track-export.json", mimeType: "application/json", buffer: demoExport() });
  await page.locator("dialog[open]").getByRole("button", { name: "Remplacer" }).click();
  await expect(page.locator(".toast")).toContainText("importées");
  // A browser used before this screen existed: data, but no agreement.
  await page.evaluate(() => localStorage.removeItem("track.legalGuest"));
  await page.reload();
  const download = page.waitForEvent("download");
  await terms(page).getByRole("button", { name: "Exporter mes données" }).click();
  expect((await download).suggestedFilename()).toMatch(/^track-donnees-.*\.json$/);
  await expect(terms(page)).toBeVisible();
  await accept(page);
  await page.goto("./#");
  await expect(page.locator(".exercise-card").first()).toBeVisible();
});

test("accepted in one tab: the other tab follows", async ({ context }) => {
  const a = await context.newPage(), b = await context.newPage();
  for (const page of [a, b]) { await page.goto("./"); await expect(terms(page)).toBeVisible(); }
  await accept(a);
  await expect(terms(b)).toHaveCount(0);
});
