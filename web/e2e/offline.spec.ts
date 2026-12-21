// Offline (sw.js): after a single visit, the site opens and records sets without network, like the phone app.
import { expect, test } from "@playwright/test";

test.use({ serviceWorkers: "allow" });

test("après une seule visite, l'app s'ouvre et enregistre hors ligne", async ({ page, context }) => {
  await page.goto("./");
  await page.locator("html[data-ready]").waitFor({ state: "attached" });
  // The worker is installed and has kept the files of this first visit (nothing reloaded).
  await expect.poll(() => page.evaluate(async () => {
    const keys = await (await caches.open("track-shell-v1")).keys();
    return keys.filter(k => k.url.includes("/assets/") && k.url.endsWith(".js")).length;
  }), { timeout: 10_000 }).toBeGreaterThan(0);

  await context.setOffline(true);
  await page.reload();
  await page.locator("html[data-ready]").waitFor({ state: "attached" });
  await expect(page.getByText("Bienvenue dans Track")).toBeVisible();

  // A first exercise and a set, recorded offline, are still there after another offline reload.
  await page.getByRole("button", { name: "Ajouter" }).click();
  const dialog = page.locator("dialog[open]");
  await dialog.getByRole("searchbox", { name: "Rechercher un exercice" }).fill("squat");
  await dialog.getByRole("button", { name: "Squat", exact: true }).click();
  await dialog.getByRole("button", { name: "Créer" }).click();
  await expect(page.locator("h1")).toHaveText("Squat");
  await page.getByRole("button", { name: "Nouvelle série" }).click();
  const log = page.locator("dialog[open]");
  await log.locator("input[name=weight]").fill("100");
  await log.locator("input[name=reps]").fill("5");
  await log.getByRole("button", { name: "Enregistrer" }).click();
  await expect(log).toBeHidden();

  await page.reload();
  await expect(page.locator("h1")).toHaveText("Squat");
  await expect(page.locator(".log, .daycard").first()).toContainText("100 kg");
});
