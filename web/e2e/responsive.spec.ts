// The site fits every screen: phones (small and large, upright or sideways), tablets and computers.
import { expect, test } from "@playwright/test";
import { importDemo } from "./helpers.ts";

const SCREENS = [[320, 568], [390, 844], [844, 390], [768, 1024], [1024, 768], [1440, 900], [1920, 1080]] as const;
const ROUTES = ["#", "#e/1", "#r", "#r/best", "#t", "#p", "#p/s"];

test("no screen scrolls sideways; wide or sideways screens get the side rail", async ({ page }) => {
  await importDemo(page);
  for (const [width, height] of SCREENS) {
    await page.setViewportSize({ width, height });
    for (const route of ROUTES) {
      await page.goto(route);
      await page.locator("html[data-ready]").waitFor({ state: "attached" });
      // clientWidth, not innerWidth: on a phone, content wider than the screen widens the layout viewport (and
      // innerWidth with it), so the difference with innerWidth stays at 0 however far the page overflows.
      const overflow = await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth);
      expect(overflow, `${width}×${height} ${route}`).toBeLessThanOrEqual(0);
    }
    const nav = (await page.locator("nav.bottom").boundingBox())!;
    const rail = width >= 1000 || (width > height && height <= 540);
    if (rail) expect(nav.height, `${width}×${height}`).toBeGreaterThan(nav.width);
    else expect(nav.width, `${width}×${height}`).toBe(width);
  }
});

test("computers: the exercises sit side by side, the FAB stays inside the content", async ({ page }) => {
  await importDemo(page);
  await page.setViewportSize({ width: 1440, height: 900 });
  await page.goto("./");
  const cards = page.locator(".exercise-card");
  const [a, b] = [(await cards.nth(0).boundingBox())!, (await cards.nth(1).boundingBox())!];
  expect(Math.abs(a.y - b.y)).toBeLessThan(2);
  const fab = (await page.locator(".fab").boundingBox())!;
  const list = (await page.locator(".exercise-list").boundingBox())!;
  expect(fab.x + fab.width).toBeLessThanOrEqual(list.x + list.width + 1);
  await expect(page.locator(".fab .fab-label")).toBeVisible();
  // The six muscle groups fit on one row.
  const stats = page.locator(".stat-card");
  const [first, last] = [(await stats.first().boundingBox())!, (await stats.last().boundingBox())!];
  expect(Math.abs(first.y - last.y)).toBeLessThan(2);
});

test("computers: the profile button sits in the top right corner of every page", async ({ page }) => {
  await importDemo(page);
  for (const width of [1100, 1920]) {
    await page.setViewportSize({ width, height: 900 });
    for (const route of ROUTES) {
      await page.goto(route);
      await page.locator("html[data-ready]").waitFor({ state: "attached" });
      const corner = page.getByRole("link", { name: "Profil et données" });
      await expect(corner, `${width} ${route}`).toHaveCount(1);
      const box = (await corner.boundingBox())!;
      expect(box.width, `${width} ${route}`).toBeGreaterThanOrEqual(56);
      expect(width - (box.x + box.width), `${width} ${route}`).toBeLessThan(40);
      expect(box.y, `${width} ${route}`).toBeLessThan(40);
      // Nothing of the page lies under it.
      const covered = await page.evaluate(({ x, y }) => document.elementsFromPoint(x, y).some(e => e.tagName !== "MAIN" && e.closest("main")), { x: box.x + box.width / 2, y: box.y + box.height / 2 });
      expect(covered, `${width} ${route}`).toBe(false);
    }
  }
  await page.setViewportSize({ width: 390, height: 844 });
  await page.goto("./");
  await expect(page.locator(".corner-avatar")).toBeHidden();
  await expect(page.locator(".home-top .avatar")).toBeVisible();
});

test("computers: the welcome message spans the whole list", async ({ page }) => {
  await page.setViewportSize({ width: 1920, height: 1080 });
  await page.goto("./");
  const empty = (await page.locator(".exercise-list > .empty").boundingBox())!;
  const list = (await page.locator(".exercise-list").boundingBox())!;
  expect(empty.width).toBeGreaterThan(list.width - 2);
});

test("a long name or note without spaces does not widen any screen", async ({ page }) => {
  const long = (start: string) => start + "x".repeat(150);
  const day = Date.now() - 3_600_000;
  const data = {
    exercises: [{ id: 1, name: long("Développé"), category: "Pecs", isBodyweight: false, bodyweightKg: 0 }],
    records: [1, 2].map(id => ({ id, exerciseId: 1, date: day - id * 86_400_000 * 3, weight: 80 + id, reps: 5, bodyweightKg: 0,
      note: long("Note"), rir: null, rpe: null })),
    goals: [{ id: "g", name: long("Objectif"), targetWeight: 100, targetReps: 1, isCompleted: false, linkedExerciseId: 1,
      autoValidate: true, exactMatch: false }],
    currentBodyweightKg: 0, favoriteRecordIds: [1],
  };
  await page.goto("#p/s");
  await page.locator("html[data-ready]").waitFor({ state: "attached" });
  await page.locator("input[type=file]").setInputFiles({ name: "track.json", mimeType: "application/json", buffer: Buffer.from(JSON.stringify(data)) });
  await page.locator("dialog[open]").getByRole("button", { name: "Remplacer" }).click();
  await expect(page.locator(".toast")).toContainText("importées");
  for (const width of [320, 390]) {
    await page.setViewportSize({ width, height: 800 });
    for (const route of ["#", "#e/1", "#r", "#r/best"]) {
      await page.goto(route);
      await page.locator("html[data-ready]").waitFor({ state: "attached" });
      const overflow = await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth);
      expect(overflow, `${width} ${route}`).toBeLessThanOrEqual(0);
    }
  }
});
