// A Track export dropped on the page (fileOpen.ts): same confirmation as the import from the settings.
import { expect, test, type JSHandle, type Page } from "@playwright/test";
import { demoExport } from "./helpers.ts";

async function dragged(page: Page, name: string, text: string) {
  return page.evaluateHandle(([name, text]) => {
    const data = new DataTransfer();
    data.items.add(new File([text], name, { type: "application/json" }));
    return data;
  }, [name, text]);
}

async function drop(page: Page, dataTransfer: JSHandle<DataTransfer>) {
  await page.dispatchEvent("main", "dragenter", { dataTransfer });
  await expect(page.locator(".drop-zone")).toBeVisible();
  // The page keeps the browser from leaving to show the file.
  const kept = await page.evaluate(data => {
    const over = new DragEvent("dragover", { dataTransfer: data, bubbles: true, cancelable: true });
    document.querySelector("main")!.dispatchEvent(over);
    return over.defaultPrevented;
  }, dataTransfer);
  expect(kept).toBe(true);
  await page.dispatchEvent("main", "drop", { dataTransfer });
  await expect(page.locator(".drop-zone")).toBeHidden();
}

test.beforeEach(async ({ page }) => {
  await page.goto("#");
  await page.locator("html[data-ready]").waitFor({ state: "attached" });
});

test("un export déposé sur la page est importé après confirmation", async ({ page }) => {
  await drop(page, await dragged(page, "track-export.json", demoExport().toString("utf8")));
  const dialog = page.locator("dialog[open]");
  await expect(dialog).toContainText("Fichier « track-export.json »");
  await dialog.getByRole("button", { name: "Remplacer" }).click();
  await expect(page.locator(".toast")).toContainText("importées");
  await expect(page.locator("main")).not.toContainText("Bienvenue dans Track");
});

test("le survol sans dépôt ne laisse rien à l'écran", async ({ page }) => {
  const data = await dragged(page, "track-export.json", "{}");
  await page.dispatchEvent("main", "dragenter", { dataTransfer: data });
  await expect(page.locator(".drop-zone")).toBeVisible();
  await page.dispatchEvent("main", "dragleave", { dataTransfer: data });
  await expect(page.locator(".drop-zone")).toBeHidden();
});

test("un fichier qui n'est pas un export Track est refusé sans rien changer", async ({ page }) => {
  await drop(page, await dragged(page, "notes.json", "ceci n'est pas du JSON"));
  await expect(page.locator(".toast")).toBeVisible();
  await expect(page.locator("dialog[open]")).toHaveCount(0);
});
