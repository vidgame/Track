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

test("the rest timer is the same in every tab, and its end rings once", async ({ context }) => {
  // Each ring vibrates the phone: counted in each tab.
  await context.addInitScript(() => {
    (window as unknown as { rings: number }).rings = 0;
    navigator.vibrate = () => { (window as unknown as { rings: number }).rings++; return true; };
  });
  const a = await context.newPage(), b = await context.newPage();
  await a.goto("./#t");
  await b.goto("./#t");
  await a.getByRole("button", { name: "2 min" }).click();
  await a.getByRole("button", { name: "Démarrer" }).click();
  await expect(b.locator(".time span")).toHaveText("En cours");
  await expect(b.locator(".time b")).toHaveText(/^0[12]:\d\d$/);
  // Paused in the other tab: paused everywhere.
  await b.getByRole("button", { name: "Pause" }).click();
  await expect(a.locator(".time span")).toHaveText("En pause");
  await expect(a.locator(".time b")).toHaveText(await b.locator(".time b").textContent() ?? "");

  // A run of 3 seconds, open in both tabs: one ring, not two.
  await a.evaluate(() => localStorage.setItem("track.timer", JSON.stringify({ total: 3, endAt: Date.now() + 3000, pausedLeft: 0, rang: false })));
  await a.reload();
  await expect(b.locator(".time span")).toHaveText("En cours");
  await expect(a.locator(".time span")).toHaveText("Terminé", { timeout: 8000 });
  await expect(b.locator(".time span")).toHaveText("Terminé");
  await a.waitForTimeout(1500);
  const rings = (p: typeof a) => p.evaluate(() => (window as unknown as { rings: number }).rings);
  expect((await rings(a)) + (await rings(b))).toBe(1);
});
