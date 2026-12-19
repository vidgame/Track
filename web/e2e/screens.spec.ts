// The screens with the demo data (24 weeks of training): home, exercise charts, records, goals.
import { expect, test } from "@playwright/test";
import { importDemo } from "./helpers.ts";

test.beforeEach(async ({ page }) => { await importDemo(page); });

test("home: progress cards filter the list, search replaces the filter", async ({ page }) => {
  await page.goto("./");
  await expect(page.locator(".exercise-card")).toHaveCount(8);
  await expect(page.locator(".count")).toHaveText("8 exercices");
  await page.locator(".stat-card", { hasText: "Jambes" }).click();
  await expect(page.locator(".exercise-card")).toHaveCount(2);
  await page.getByRole("button", { name: "Rechercher" }).click();
  await page.getByRole("searchbox", { name: "Rechercher un exercice" }).fill("devel");
  // The search ignores the category filter and accents, as on the phone.
  await expect(page.locator(".exercise-card")).toHaveCount(2);
  await expect(page.locator(".results")).toHaveText("2 résultat(s)");
  await page.keyboard.press("Escape");
  await expect(page.locator(".exercise-card")).toHaveCount(2);
});

test("exercise: Progression and Rep Max charts, point selection", async ({ page }) => {
  await page.goto("#e/1");
  const chart = page.getByTestId("workout-progression-chart");
  await expect(chart).toContainText("Dernière séance");
  await expect(chart).toContainText("kg sur la période");
  await page.getByRole("button", { name: "1 an" }).click();
  await expect(page.getByRole("button", { name: "1 an" })).toHaveAttribute("aria-pressed", "true");
  // Keyboard: the arrows walk the sessions, the header follows.
  await chart.locator("svg").focus();
  await page.keyboard.press("Home");
  await expect(chart).toContainText("Séance du");
  await page.getByRole("button", { name: "Rep Max" }).click();
  const repMax = page.getByTestId("workout-repmax-chart");
  await expect(repMax).toContainText("1 répétition");
  await repMax.locator("svg").focus();
  await page.keyboard.press("End");
  await expect(repMax).toContainText("20 reps");
  await page.getByRole("button", { name: "plus récent" }).click();
  await expect(page.getByRole("button", { name: "plus récent" })).toHaveAttribute("aria-pressed", "true");
  // A tap on the progression curve opens the session's best set.
  await page.getByRole("button", { name: "Progression" }).click();
  const box = (await page.getByTestId("workout-progression-chart").locator("svg").boundingBox())!;
  await page.mouse.click(box.x + box.width / 2, box.y + 60);
  await expect(page.locator("dialog[open]")).toContainText("Modifier");
});

test("records: progression card, levels, goals and personal records", async ({ page }) => {
  await page.goto("#r");
  await expect(page.locator(".level-card")).toContainText("TA PROGRESSION");
  await expect(page.locator(".section-title")).toContainText("1 / 3 atteints");
  await page.getByRole("button", { name: /Détails/ }).click();
  await expect(page.locator("dialog[open]")).toContainText("Ta progression");
  await page.locator("dialog[open]").getByRole("button", { name: "Fermer" }).click();
  await page.locator(".goal-card", { hasText: "Squat 120 kg" }).getByRole("button", { name: "Marquer l’objectif comme atteint" }).click();
  await expect(page.locator(".section-title")).toContainText("2 / 3 atteints");
  await page.getByRole("link", { name: "Mes records" }).click();
  await expect(page.locator(".count")).toHaveText("8 records · par groupe musculaire");
  await page.getByRole("button", { name: "Dos", exact: true }).click();
  await expect(page.locator(".pr-card")).toHaveCount(2);
  await page.locator(".pr-card", { hasText: "Tractions" }).click();
  await expect(page.locator("dialog[open]")).toContainText("RECORD PERSONNEL");
  await expect(page.locator("dialog[open]")).toContainText("PDC");
});

test("timer: presets wait for play, ±10 s and the tab shows the time left", async ({ page }) => {
  await page.goto("#t");
  await page.getByRole("button", { name: "2 min" }).click();
  await expect(page.locator(".time b")).toHaveText("02:00");
  await expect(page.locator(".time span")).toHaveText("En pause");
  await page.getByRole("button", { name: /Plus 10 secondes/ }).click();
  await expect(page.locator(".time b")).toHaveText("02:10");
  await page.getByRole("button", { name: "Démarrer" }).click();
  await expect(page.locator(".time span")).toHaveText("En cours");
  await expect(page.locator("nav.bottom a[data-tab='#t'] span")).toHaveText(/^0[12]:\d\d$/);
  await page.getByRole("button", { name: "Pause" }).click();
  await expect(page.locator(".time span")).toHaveText("En pause");
  await page.getByRole("button", { name: "Réinitialiser" }).click();
  await expect(page.locator(".time b")).toHaveText("02:10");
});

test("profile: bodyweight and settings", async ({ page }) => {
  // A second import replaces data: the previous data is kept as a copy that can be restored.
  await importDemo(page);
  await page.goto("#p");
  await expect(page.locator(".profile-name")).toHaveText("Mode Invité");
  await expect(page.locator(".bodyweight-panel b")).toHaveText("78,2 kg");
  await page.getByRole("button", { name: "Modifier" }).click();
  await page.locator("dialog[open] input[name=kg]").fill("80,5");
  await page.locator("dialog[open]").getByRole("button", { name: "Enregistrer" }).click();
  await expect(page.locator(".bodyweight-panel b")).toHaveText("80,5 kg");
  await page.getByRole("link", { name: "Paramètres" }).click();
  await expect(page.getByRole("heading", { name: "Paramètres" })).toBeVisible();
  await expect(page.getByRole("button", { name: "Exporter mes données" })).toBeVisible();
  await expect(page.locator(".copies")).toContainText("Restaurer");
  await page.getByRole("link", { name: "Retour" }).click();
  await expect(page).toHaveURL(/#p$/);
});
