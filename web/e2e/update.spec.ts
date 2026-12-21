// A new version of the site goes live while the page stays open: a bar offers to reload.
import { expect, test } from "@playwright/test";

test("a new service worker taking over shows the reload bar", async ({ page }) => {
  await page.goto("./");
  await page.evaluate(() => navigator.serviceWorker.ready);
  await page.reload();
  await expect.poll(() => page.evaluate(() => !!navigator.serviceWorker.controller)).toBe(true);
  await page.locator("html[data-ready]").waitFor({ state: "attached" });
  // What the browser does when the next deployment's worker activates (skipWaiting, then clients.claim).
  await page.evaluate(() => navigator.serviceWorker.dispatchEvent(new Event("controllerchange")));
  const bar = page.locator("#update");
  await expect(bar).toContainText("Nouvelle version de Track disponible");
  await bar.getByRole("button", { name: "Plus tard" }).click();
  await expect(bar).toBeHidden();
});
