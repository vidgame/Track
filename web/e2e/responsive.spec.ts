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
      const overflow = await page.evaluate(() => document.documentElement.scrollWidth - innerWidth);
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

test("computers: the welcome message spans the whole list", async ({ page }) => {
  await page.setViewportSize({ width: 1920, height: 1080 });
  await page.goto("./");
  const empty = (await page.locator(".exercise-list > .empty").boundingBox())!;
  const list = (await page.locator(".exercise-list").boundingBox())!;
  expect(empty.width).toBeGreaterThan(list.width - 2);
});
