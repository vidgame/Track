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

test("the end rings in the tab whose sound was allowed by a tap, not in one that would ring silently", async ({ context }) => {
  // Sound needs a tap in the tab (autoplay rules): a fake AudioContext, suspended until resumed, counts the beeps.
  await context.addInitScript(() => {
    const w = window as unknown as { beeps: number; rings: number };
    w.beeps = 0;
    w.rings = 0;
    navigator.vibrate = () => { w.rings++; return true; };
    class FakeAudio {
      state = "suspended";
      currentTime = 0;
      destination = {};
      resume() { this.state = "running"; return Promise.resolve(); }
      createGain() { return { gain: { setValueAtTime() {}, exponentialRampToValueAtTime() {} }, connect: (x: unknown) => x }; }
      createOscillator() {
        return { frequency: {}, connect: (x: unknown) => x, start: () => { if (this.state === "running") w.beeps++; }, stop() {} };
      }
    }
    (window as unknown as { AudioContext: unknown }).AudioContext = FakeAudio;
  });
  const a = await context.newPage(), b = await context.newPage();
  await a.goto("./#t");
  await a.evaluate(() => localStorage.setItem("track.timer", JSON.stringify({ total: 2, endAt: null, pausedLeft: 2, rang: false })));
  await a.reload();
  await b.goto("./#t");
  await expect(b.locator(".time span")).not.toHaveText("En cours");
  // Started by a tap in the first tab only: the second one has never been touched.
  await a.getByRole("button", { name: "Démarrer" }).click();
  await expect(b.locator(".time span")).toHaveText("En cours");
  // The untouched tab sees the end first: the tab with sound is kept busy across it, as a tab whose clock ticks later.
  await a.evaluate(() => { const until = (JSON.parse(localStorage.getItem("track.timer")!) as { endAt: number }).endAt + 600; while (Date.now() < until) { /* busy */ } });
  await expect(a.locator(".time span")).toHaveText("Terminé", { timeout: 8000 });
  await expect(b.locator(".time span")).toHaveText("Terminé");
  await a.waitForTimeout(2500);
  const count = (p: typeof a, key: "beeps" | "rings") => p.evaluate(k => (window as unknown as Record<string, number>)[k], key);
  expect(await count(a, "beeps")).toBe(3);
  expect(await count(b, "beeps")).toBe(0);
  expect((await count(a, "rings")) + (await count(b, "rings"))).toBe(1);
});

test("data erased in one tab: the other tab shows it at once and never writes its old data back", async ({ context }) => {
  // Without reloading the page: a reload would read the data again and hide the problem.
  const create = async (page: Page, search: string, name: string) => {
    if (!page.url().endsWith("/") && !page.url().endsWith("#")) await page.goto("./#");
    await page.getByRole("button", { name: "Ajouter" }).click();
    const dialog = page.locator("dialog[open]");
    await dialog.getByRole("searchbox", { name: "Rechercher un exercice" }).fill(search);
    await dialog.getByRole("button", { name, exact: true }).click();
    await dialog.getByRole("button", { name: "Créer" }).click();
    await expect(page).toHaveURL(/#e\/\d+$/);
  };
  const a = await context.newPage();
  await a.goto("./");
  await create(a, "squat", "Squat");
  const b = await context.newPage();
  await b.goto("./");
  await expect(b.getByText("Squat", { exact: true })).toBeVisible();

  await a.goto("./#p/s");
  await a.getByRole("button", { name: "Effacer les données de ce navigateur" }).click();
  await a.locator("dialog[open]").getByRole("button", { name: "Effacer" }).click();
  // The other tab follows at once.
  await expect(b.getByText("Bienvenue dans Track")).toBeVisible();
  // Everything is erased, the agreement to the terms too: the page that starts again asks for it.
  await a.locator("dialog[data-terms]").getByRole("checkbox").check();
  await a.locator("dialog[data-terms]").getByRole("button", { name: "Continuer" }).click();
  await a.goto("./#");
  await expect(a.getByText("Bienvenue dans Track")).toBeVisible();

  // As many changes after the erase as before it: the tab left open must not take its old data for the current one.
  await create(a, "dips", "Dips Poids de corps");
  await create(b, "tractions", "Tractions Poids de corps");
  await a.goto("./");
  await expect(a.getByText("Dips", { exact: true })).toBeVisible();
  await expect(a.getByText("Tractions", { exact: true })).toBeVisible();
  await expect(a.getByText("Squat", { exact: true })).toHaveCount(0);
});
