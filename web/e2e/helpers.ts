// Shared steps of the end-to-end tests.
import { execFileSync } from "node:child_process";
import { expect, type Page } from "@playwright/test";

/**
 * "Now" in the tests that use the demo data. The demo trains on Mondays, Wednesdays, Fridays (bench press, pull-ups…)
 * and Saturdays, early in the morning: with the real date, tests failed on some weekdays, and at night, when today's
 * demo sets were still in the future. This is a Wednesday afternoon.
 */
export const TODAY = "2026-12-16T15:00:00+01:00";

/** The deterministic demo data (src/domain/demo.ts), ending on TODAY, as a Track JSON export. */
export const demoExport = () => execFileSync(process.execPath,
  ["--experimental-strip-types", "--no-warnings", "scripts/demo-export.ts", TODAY], { env: { ...process.env, TZ: "Europe/Paris" } });

/** Sets the browser's clock to TODAY; it runs on from there, timers included. */
export const setToday = (page: Page) => page.clock.install({ time: TODAY });

/**
 * Imports the demo data from the profile screen, as a user importing the phone's export would. The rewind of the month
 * just finished is marked as seen unless asked otherwise: it would open at the next page load. The browser's date
 * becomes TODAY, the last day of the data.
 */
export async function importDemo(page: Page, { rewindSeen = true } = {}) {
  await setToday(page);
  await page.goto("#p/s");
  await page.locator("html[data-ready]").waitFor({ state: "attached" });
  await page.locator("input[type=file]").setInputFiles({ name: "track-export.json", mimeType: "application/json", buffer: demoExport() });
  // The browser always asks before replacing its data (the dialog opens once the file is read).
  await page.locator("dialog[open]").getByRole("button", { name: "Remplacer" }).click();
  await expect(page.locator(".toast")).toContainText("importées");
  if (rewindSeen) await page.evaluate(() => {
    const d = new Date();
    d.setDate(1);
    d.setMonth(d.getMonth() - 1);
    localStorage.setItem("track.rewind.viewed.guest", JSON.stringify([`${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}`]));
  });
}
