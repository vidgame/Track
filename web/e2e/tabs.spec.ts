// Two tabs on the same data (or the installed app next to a browser tab): a change made in one is never erased by
// the next change made in the other, and the other tab shows it without a reload.
import { expect, test, type Page } from "@playwright/test";

async function logSet(page: Page, weight: string, reps: string) {
  await page.getByRole("button", { name: "Nouvelle série" }).click();
  const log = page.locator("dialog[open]");
  await log.locator("input[name=weight]").fill(weight);
  await log.locator("input[name=reps]").fill(reps);
  await log.getByRole("button", { name: "Enregistrer" }).click();
  await expect(log).toBeHidden();
}

test("sets logged in two tabs are all kept, and each tab shows the other's", async ({ context }) => {
  const a = await context.newPage();
  await a.goto("./");
  await a.getByRole("button", { name: "Ajouter" }).click();
  const dialog = a.locator("dialog[open]");
  await dialog.getByRole("searchbox", { name: "Rechercher un exercice" }).fill("squat");
  await dialog.getByRole("button", { name: "Squat", exact: true }).click();
  await dialog.getByRole("button", { name: "Créer" }).click();
  await expect(a).toHaveURL(/#e\/\d+$/);

  // The second tab opens on the same exercise, then each tab logs a set.
  const b = await context.newPage();
  await b.goto(a.url());
  await expect(b.locator("h1")).toHaveText("Squat");
  await logSet(a, "100", "5");
  await expect(b.locator(".log")).toContainText("100 kg");
  await logSet(b, "110", "3");
  await expect(a.locator(".daycard-head")).toContainText("2 séries");

  // After a reload, both sets are there.
  await a.reload();
  await a.locator(".daycard-head").click();
  await expect(a.locator(".setrow")).toHaveCount(2);
  await expect(a.locator(".setrow", { hasText: "100 kg x 5" })).toBeVisible();
  await expect(a.locator(".setrow", { hasText: "110 kg x 3" })).toBeVisible();
});
