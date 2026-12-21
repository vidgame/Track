// Browser storage failures (storage.ts): a connection dropped by the browser, and a full storage.
import { expect, test, type Page } from "@playwright/test";

async function createExercise(page: Page, name: string) {
  await page.getByRole("button", { name: "Ajouter" }).click();
  const dialog = page.locator("dialog[open]");
  await dialog.getByRole("button", { name: "Saisie libre" }).click();
  await dialog.locator("input[name=name]").fill(name);
  await dialog.getByRole("button", { name: "Créer" }).click();
}

test.beforeEach(async ({ page }) => {
  await page.goto("./");
  await expect(page.getByText("Bienvenue dans Track")).toBeVisible();
});

test("a connection dropped by the browser (iOS, back from the background): the change is saved anyway", async ({ page }) => {
  await page.evaluate(() => {
    const transaction = IDBDatabase.prototype.transaction;
    let lost = true;
    IDBDatabase.prototype.transaction = function (this: IDBDatabase, ...args: Parameters<typeof transaction>) {
      if (lost && args[1] === "readwrite") { lost = false; throw new DOMException("The database connection is closing.", "InvalidStateError"); }
      return transaction.apply(this, args);
    } as typeof transaction;
  });
  await createExercise(page, "Tractions");
  await expect(page.locator("h1")).toHaveText("Tractions");
  await page.reload();
  await expect(page.locator("h1")).toHaveText("Tractions");
});

test("a full storage says so in plain words, and nothing is shown as saved", async ({ page }) => {
  await page.evaluate(() => {
    IDBObjectStore.prototype.put = () => { throw new DOMException("Quota exceeded", "QuotaExceededError"); };
  });
  await createExercise(page, "Tractions");
  await expect(page.locator("dialog[open] .error")).toHaveText("Le stockage du navigateur est plein : libère de la place sur l’appareil, puis réessaie.");
  await page.reload();
  await expect(page.getByText("Bienvenue dans Track")).toBeVisible();
});
