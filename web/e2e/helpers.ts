// Shared steps of the end-to-end tests.
import { execFileSync } from "node:child_process";
import { expect, type Page } from "@playwright/test";

/** The deterministic demo data (src/domain/demo.ts) as a Track JSON export. */
export const demoExport = () => execFileSync(process.execPath, ["--experimental-strip-types", "--no-warnings", "scripts/demo-export.ts"]);

/** Imports the demo data from the profile screen, as a user importing the phone's export would. */
export async function importDemo(page: Page) {
  await page.goto("#p/s");
  await page.locator("html[data-ready]").waitFor({ state: "attached" });
  await page.locator("input[type=file]").setInputFiles({ name: "track-export.json", mimeType: "application/json", buffer: demoExport() });
  // The browser always asks before replacing its data (the dialog opens once the file is read).
  await page.locator("dialog[open]").getByRole("button", { name: "Remplacer" }).click();
  await expect(page.locator(".toast")).toContainText("importées");
}
