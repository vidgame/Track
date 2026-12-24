// The everyday path on an empty browser: create an exercise from the catalogue, log sets, see them in the history,
// the chart and the records, then edit and delete them.
import { expect, test } from "@playwright/test";
import { demoExport, importDemo, setToday, TODAY } from "./helpers.ts";

test("create an exercise, log sets, edit and delete one", async ({ page }) => {
  await page.goto("./");
  await expect(page.getByText("Bienvenue dans Track")).toBeVisible();

  await page.getByRole("button", { name: "Ajouter" }).click();
  const dialog = page.locator("dialog[open]");
  await expect(dialog.getByRole("button", { name: "Créer" })).toBeDisabled();
  await dialog.getByRole("searchbox", { name: "Rechercher un exercice" }).fill("squat");
  await expect(dialog.locator(".list-hint")).toHaveText("Résultats par muscle");
  await dialog.getByRole("button", { name: "Squat", exact: true }).click();
  await dialog.getByRole("button", { name: "Créer" }).click();
  await expect(page).toHaveURL(/#e\/\d+$/);
  await expect(page.locator("h1")).toHaveText("Squat");
  await expect(page.getByText("Aucune série enregistrée").first()).toBeVisible();

  for (const [weight, reps] of [["100", "5"], ["105", "5"]]) {
    await page.getByRole("button", { name: "Nouvelle série" }).click();
    const log = page.locator("dialog[open]");
    await log.locator("input[name=weight]").fill(weight);
    await log.locator("input[name=reps]").fill(reps);
    await log.getByRole("button", { name: "Enregistrer" }).click();
    await expect(log).toBeHidden();
  }
  // Two sets on the same day: one day card, the best set first, with the gold medal.
  await expect(page.locator(".daycard")).toHaveCount(1);
  await expect(page.locator(".daycard-head")).toContainText("2 séries");
  await expect(page.locator(".daycard-head")).toContainText("105 kg");
  await expect(page.locator(".daycard-head .medal-text")).toHaveText("PR 🏆");
  await expect(page.getByTestId("workout-progression-chart")).toContainText("122,5");

  await page.locator(".daycard-head").click();
  await expect(page.locator(".setrow")).toHaveCount(2);
  await page.locator(".setrow", { hasText: "100 kg x 5" }).click();
  const actions = page.locator("dialog[open]");
  await actions.getByRole("button", { name: "Ajouter aux Favoris" }).click();
  await expect(actions.getByRole("button", { name: "Retirer des Favoris" })).toBeVisible();
  await actions.getByRole("button", { name: "Modifier" }).click();
  const edit = page.locator("dialog[open]");
  await edit.locator("input[name=reps]").fill("8");
  await edit.getByRole("button", { name: "Valider" }).click();
  await expect(page.locator(".setrow", { hasText: "100 kg x 8" })).toBeVisible();
  await expect(page.locator(".setrow", { hasText: "100 kg x 8" }).locator(".flag.fav")).toBeVisible();

  await page.locator(".setrow", { hasText: "105 kg x 5" }).click();
  await page.locator("dialog[open]").getByRole("button", { name: "Supprimer" }).click();
  await page.locator("dialog[open]").getByRole("button", { name: "Supprimer" }).click();
  await expect(page.locator(".log")).toHaveCount(1);
  await expect(page.locator(".log")).toContainText("100 kg");

  await page.getByRole("link", { name: "Fermer" }).click();
  await expect(page.locator(".exercise-card")).toContainText("Squat");
  await page.getByRole("link", { name: "Records" }).click();
  await page.getByRole("link", { name: "Mes records" }).click();
  await expect(page.locator(".pr-card")).toContainText("100 kg");
  await expect(page.locator(".pr-card")).toContainText("× 8 répétitions");
});

test("data stays after a reload", async ({ page }) => {
  await page.goto("./");
  await page.getByRole("button", { name: "Ajouter" }).click();
  const dialog = page.locator("dialog[open]");
  await dialog.getByRole("button", { name: "Saisie libre" }).click();
  await dialog.locator("input[name=name]").fill("Mon exercice maison");
  await dialog.getByRole("button", { name: "Bras" }).click();
  await dialog.getByRole("button", { name: "Créer" }).click();
  await expect(page.locator("h1")).toHaveText("Mon exercice maison");
  await page.reload();
  await expect(page.locator("h1")).toHaveText("Mon exercice maison");
  await page.goto("./");
  await expect(page.locator(".exercise-card")).toContainText("Bras");
  // Closing the muscle hides its exercises, so the choice is cancelled (as on Android).
  await page.getByRole("button", { name: "Ajouter" }).click();
  await page.locator("dialog[open] .muscle-head", { hasText: "Pecs" }).click();
  await expect(page.locator("dialog[open] .muscle-head", { hasText: "Pecs" })).toHaveAttribute("aria-expanded", "true");
  await page.locator("dialog[open]").getByRole("button", { name: "Développé couché", exact: true }).click();
  await expect(page.locator("dialog[open] .entry.on")).toHaveCount(1);
  await page.locator("dialog[open] .muscle-head", { hasText: "Pecs" }).click();
  await expect(page.locator("dialog[open]").getByRole("button", { name: "Créer" })).toBeDisabled();
});

test("pro mode: an invalid RIR is refused, a valid one is saved", async ({ page }) => {
  await page.goto("./");
  await page.getByRole("button", { name: "Ajouter" }).click();
  const dialog = page.locator("dialog[open]");
  await dialog.getByRole("button", { name: "Saisie libre" }).click();
  await dialog.locator("input[name=name]").fill("Presse");
  await dialog.getByRole("button", { name: "Jambes" }).click();
  await dialog.getByRole("button", { name: "Créer" }).click();

  await page.getByRole("button", { name: "Nouvelle série" }).click();
  const log = page.locator("dialog[open]");
  await log.locator("input[name=weight]").fill("100");
  await log.locator("input[name=reps]").fill("5");
  await log.getByRole("switch", { name: "Mode pro" }).check();
  await log.getByRole("button", { name: "RIR", exact: true }).click();
  await log.locator("input[name=effort]").fill("12");
  await log.getByRole("button", { name: "Enregistrer" }).click();
  await expect(log.locator(".effort-hint")).toHaveText("Le RIR doit être un nombre entier entre 0 et 10.");
  await expect(log).toBeVisible();
  // Switching scale clears the value, as on Android; letters are filtered out of a RIR.
  await log.getByRole("button", { name: "RPE", exact: true }).click();
  await expect(log.locator("input[name=effort]")).toHaveValue("");
  await log.getByRole("button", { name: "RIR", exact: true }).click();
  await log.locator("input[name=effort]").pressSequentially("2a");
  await expect(log.locator("input[name=effort]")).toHaveValue("2");
  await log.getByRole("button", { name: "Enregistrer" }).click();
  await expect(log).toBeHidden();

  await expect(page.locator(".log")).toContainText("RIR 2");
  // As on Android, the reserve counts in the Performance: 100 × (1 + (5 + 2)/30).
  await expect(page.getByTestId("workout-progression-chart")).toContainText("123,3");
  await page.locator(".log").click();
  await page.locator("dialog[open]").getByRole("button", { name: "Modifier" }).click();
  await expect(page.locator("dialog[open]").getByRole("switch", { name: "Mode pro" })).toBeChecked();
  await expect(page.locator("dialog[open] input[name=effort]")).toHaveValue("2");
});

test("equivalent sets show the same performance, to the tenth, in the history and the record", async ({ page }) => {
  await page.goto("./");
  await page.getByRole("button", { name: "Ajouter" }).click();
  const dialog = page.locator("dialog[open]");
  await dialog.getByRole("button", { name: "Saisie libre" }).click();
  await dialog.locator("input[name=name]").fill("Presse");
  await dialog.getByRole("button", { name: "Jambes" }).click();
  await dialog.getByRole("button", { name: "Créer" }).click();
  // Issue 113: both sets are a maximum on 8 reps, 70 × (1 + 8/30).
  for (const [reps, rpe] of [["6", "8"], ["8", "10"]]) {
    await page.getByRole("button", { name: "Nouvelle série" }).click();
    await dialog.locator("input[name=weight]").fill("70");
    await dialog.locator("input[name=reps]").fill(reps);
    await dialog.getByRole("switch", { name: "Mode pro" }).setChecked(true);
    await dialog.getByRole("button", { name: "RPE", exact: true }).click();
    await dialog.locator("input[name=effort]").fill(rpe);
    await dialog.getByRole("button", { name: "Enregistrer" }).click();
    await expect(dialog).toBeHidden();
  }
  await page.locator(".daycard-head").click();
  await expect(page.locator(".setrow .log-perf")).toHaveText(["Performance : 88,7 kg", "Performance : 88,7 kg"]);

  await page.getByRole("link", { name: "Fermer" }).click();
  await page.getByRole("link", { name: "Records" }).click();
  await page.getByRole("link", { name: "Mes records" }).click();
  await page.locator(".pr-card").click();
  await expect(dialog).toContainText("88,7 kg");
});

test("a goal linked to an exercise is validated automatically", async ({ page }) => {
  await page.goto("./");
  await page.getByRole("button", { name: "Ajouter" }).click();
  await page.locator("dialog[open]").getByRole("searchbox", { name: "Rechercher un exercice" }).fill("tractions");
  await page.locator("dialog[open] .entry").filter({ has: page.locator(".entry-name", { hasText: /^Tractions$/ }) }).click();
  await page.locator("dialog[open]").getByRole("button", { name: "Créer" }).click();
  await page.getByRole("button", { name: "Nouvelle série" }).click();
  const log = page.locator("dialog[open]");
  await log.locator("input[name=weight]").fill("10");
  await log.locator("input[name=reps]").fill("6");
  await log.locator("input[name=bodyweight]").fill("75");
  await log.getByRole("button", { name: "Enregistrer" }).click();
  await expect(log).toBeHidden();

  await page.getByRole("link", { name: "Fermer" }).click();
  await page.getByRole("link", { name: "Records" }).click();
  await page.getByRole("button", { name: "Nouvel objectif" }).click();
  const goal = page.locator("dialog[open]");
  // Without a linked exercise, automatic validation cannot be turned on.
  await goal.getByRole("switch", { name: "Validation auto" }).click({ force: true });
  await expect(goal.locator(".auto-state")).toHaveText("Exercice requis");
  await expect(goal.locator(".link-card")).toHaveClass(/warn/);
  await goal.getByRole("button", { name: "Créer" }).click();
  await expect(goal.locator(".field.bad")).toHaveCount(3);

  await goal.locator("input[name=name]").fill("Tractions lestées");
  await goal.locator("input[name=weight]").fill("10");
  await goal.locator("input[name=reps]").fill("5");
  await goal.getByRole("button", { name: "Rechercher" }).click();
  await page.locator("dialog[open]").getByRole("searchbox", { name: "Nom de l'exercice" }).fill("trac");
  await page.locator("dialog[open]").getByRole("listitem").filter({ hasText: "Tractions" }).click();
  await expect(goal.locator(".link-name")).toHaveText("Tractions");
  await expect(goal.locator(".weight-label")).toHaveText("Lest cible");
  await expect(goal.getByRole("switch", { name: "Validation auto" })).toBeChecked();
  await expect(goal.locator(".goal-hint")).toHaveText("Valide si la performance est au moins équivalente.");
  await goal.getByRole("button", { name: "Créer" }).click();
  // 10 kg × 6 already beats 10 kg × 5.
  await expect(page.locator(".toast")).toContainText("Déjà atteint");
  await expect(page.locator(".goal-card", { hasText: "Tractions lestées" })).toBeVisible();
});

test("an assisted bodyweight set made on the phone can be edited; an absurd load is refused", async ({ page }) => {
  await setToday(page);
  // The phone's export, with a pull-up assisted by a band (−15 kg), its most recent set.
  const data = JSON.parse(demoExport().toString());
  const id = Math.max(...data.records.map((r: { id: number }) => r.id)) + 1;
  data.records.push({ id, exerciseId: 3, date: Date.parse(TODAY) - 60_000, weight: -15, reps: 6, bodyweightKg: 80, note: null, rir: null, rpe: null });
  await page.goto("#p/s");
  await page.locator("html[data-ready]").waitFor({ state: "attached" });
  await page.locator("input[type=file]").setInputFiles({ name: "track-export.json", mimeType: "application/json", buffer: Buffer.from(JSON.stringify(data)) });
  await page.locator("dialog[open]").getByRole("button", { name: "Remplacer" }).click();
  await expect(page.locator(".toast")).toContainText("importées");

  await page.goto("./#e/3");
  const set = page.locator(`.setrow[data-record="${id}"]`);
  if (!await set.count()) await page.locator("main [data-day]").first().click();
  await expect(set).toContainText("PDC 80 kg − 15 kg x 6");
  await set.click();
  await page.locator("dialog[open] [data-edit-set]").click();
  const form = page.locator("dialog[open]");
  await expect(form.locator("input[name=weight]")).toHaveValue("-15");
  await form.locator("input[name=reps]").fill("8");
  await form.getByRole("button", { name: "Valider" }).click();
  await expect(form).toHaveCount(0);
  await expect(set).toContainText("PDC 80 kg − 15 kg x 8");

  // A typing mistake: the phone's limits, and its message.
  await page.locator("main [data-add]").click();
  await form.locator("input[name=weight]").fill("15000");
  await form.locator("input[name=reps]").fill("5");
  await form.getByRole("button", { name: "Enregistrer" }).click();
  await expect(form.locator(".error")).toContainText("au plus");
  await form.locator("input[name=weight]").fill("10");
  await form.locator("input[name=reps]").fill("5000");
  await form.getByRole("button", { name: "Enregistrer" }).click();
  await expect(form.locator(".error")).toContainText("répétitions");
  // An assistance heavier than the body is refused too.
  await form.locator("input[name=weight]").fill("-90");
  await form.locator("input[name=reps]").fill("5");
  await form.getByRole("button", { name: "Enregistrer" }).click();
  await expect(form.locator(".error")).toBeVisible();
  await form.locator("input[name=weight]").fill("−10");
  await form.getByRole("button", { name: "Enregistrer" }).click();
  await expect(form).toHaveCount(0);
  await expect(page.locator(".setrow", { hasText: "− 10 kg x 5" })).toBeVisible();
});

test("back with a set form open closes the form with the screen it belongs to", async ({ page }) => {
  await page.goto("./");
  await importDemo(page);
  await page.goto("./#");
  await page.goto("./#e/1");
  const before = await page.locator(".daycard").first().locator(".pill").textContent();
  await page.getByRole("button", { name: "Nouvelle série" }).click();
  await page.locator("dialog[open] input[name=weight]").fill("80");
  // Browser back, Firefox for Android or a swipe in Safari: a history step, not a close request.
  await page.goBack();
  await expect(page).toHaveURL(/#$/);
  await expect(page.locator("dialog[open]")).toHaveCount(0);
  await expect(page.locator("dialog")).toHaveCount(0);
  // Nothing was saved, and forward brings the exercise back as it was.
  await page.goForward();
  await expect(page.locator(".daycard").first().locator(".pill")).toHaveText(before!);
});

test("a double tap on Enregistrer, or Enter pressed twice, saves the set once", async ({ page }) => {
  await page.goto("./");
  await importDemo(page);
  await page.goto("./#e/1");
  const today = page.locator(".daycard").first().locator(".pill");
  await expect(today).toHaveText("3 séries");
  const log = page.locator("dialog[open]");
  await page.getByRole("button", { name: "Nouvelle série" }).click();
  await log.locator("input[name=weight]").fill("80");
  await log.locator("input[name=reps]").fill("5");
  await log.getByRole("button", { name: "Enregistrer" }).dblclick();
  await expect(log).toHaveCount(0);
  await expect(today).toHaveText("4 séries");
  await page.getByRole("button", { name: "Nouvelle série" }).click();
  await log.locator("input[name=weight]").fill("81");
  const reps = log.locator("input[name=reps]");
  await reps.fill("5");
  await reps.evaluate(input => {
    const form = (input as HTMLInputElement).form!;
    form.requestSubmit();
    form.requestSubmit();
  });
  await expect(log).toHaveCount(0);
  await expect(today).toHaveText("5 séries");
  // Still 5 once everything has settled (a late second save would show up here).
  await page.waitForTimeout(500);
  await expect(today).toHaveText("5 séries");
});

for (const [screen, size] of [["phone", { width: 412, height: 839 }], ["computer", { width: 1280, height: 800 }]] as const) {
  test(`deleting an exercise says how many sets go, and asks for its name above 30 (${screen})`, async ({ page }) => {
    await page.setViewportSize(size);
    // The demo export with exercise 2 cut to 30 sets, just under the limit; exercise 1 keeps its long history.
    const data = JSON.parse(demoExport().toString());
    const squats = data.records.filter((r: { exerciseId: number }) => r.exerciseId === 2).slice(0, 30);
    const bench = data.records.filter((r: { exerciseId: number }) => r.exerciseId === 1);
    data.records = [...bench, ...squats];
    await page.goto("#p/s");
    await page.locator("html[data-ready]").waitFor({ state: "attached" });
    await page.locator("input[type=file]").setInputFiles({ name: "track-export.json", mimeType: "application/json", buffer: Buffer.from(JSON.stringify(data)) });
    const dialog = page.locator("dialog[open]");
    await dialog.getByRole("button", { name: "Remplacer" }).click();
    await expect(page.locator(".toast")).toContainText("importées");

    await page.goto("./#e/1");
    await page.locator("main [data-delete]").click();
    await expect(dialog).toContainText(`Développé couché : ${bench.length} séries`);
    const name = dialog.getByLabel("tape le nom de l’exercice"), confirm = dialog.getByRole("button", { name: "Supprimer" });
    await expect(confirm).toBeDisabled();
    // Red, not the blue of the other main buttons: it deletes.
    await expect(confirm).toHaveCSS("background-color", "rgb(224, 107, 107)");
    await name.fill("Développé");
    await expect(confirm).toBeDisabled();
    // Enter does not get around it, and cancelling keeps everything.
    await name.press("Enter");
    await expect(dialog).toBeVisible();
    await dialog.getByRole("button", { name: "Annuler" }).click();
    await expect(dialog).toHaveCount(0);
    await expect(page.getByRole("heading", { name: "Développé couché" }).first()).toBeVisible();

    await page.locator("main [data-delete]").click();
    await name.fill("developpe couche");
    await confirm.click();
    await expect(dialog).toHaveCount(0);
    await expect(page).not.toHaveURL(/#e\/1$/);
    await page.goto("./#e/1");
    await expect(page.locator("main [data-delete]")).toHaveCount(0);

    await page.goto("./#e/2");
    await page.locator("main [data-delete]").click();
    await expect(dialog).toContainText("Squat : 30 séries");
    await expect(dialog.locator("input")).toHaveCount(0);
    await expect(confirm).toHaveCSS("background-color", "rgb(224, 107, 107)");
    await confirm.click();
    await expect(page).not.toHaveURL(/#e\/2$/);
  });
}
