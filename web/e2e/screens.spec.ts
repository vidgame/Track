// The screens with the demo data (24 weeks of training): home, exercise charts, records, goals.
import { expect, test } from "@playwright/test";
import { demoExport, importDemo } from "./helpers.ts";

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
  // The chart redraws once its width is known (ResizeObserver): click through the locator, which waits for the
  // redrawn curve, rather than at coordinates read from one that may already be gone.
  const curve = page.getByTestId("workout-progression-chart").locator("svg");
  // A curve replaced while it is being measured is 0 wide: measure the next one.
  let width = 0;
  await expect.poll(async () => width = await curve.evaluate(svg => svg.getBoundingClientRect().width)).toBeGreaterThan(0);
  await curve.click({ position: { x: width / 2, y: 60 } });
  await expect(page.locator("dialog[open]")).toContainText("Modifier");
});

// The chart redraws once laid out (ResizeObserver). A tap whose press and release straddle a redraw has its click
// on the chart's host, not in the curve, and was lost.
test("a tap on the curve during a redraw still opens the session", async ({ page }) => {
  await page.goto("#e/1");
  const host = page.getByTestId("workout-progression-chart").locator("svg").locator("..");
  await expect(host.locator("svg")).toBeVisible();
  const box = await host.locator("svg").evaluate(svg => { const r = svg.getBoundingClientRect(); return { x: r.x, y: r.y, width: r.width }; });
  await page.mouse.move(box.x + box.width / 2, box.y + 60);
  await page.mouse.down();
  // Redraw while the button is down (the arrow keys redraw the curve, as a resize does).
  await host.locator("svg").evaluate(svg => {
    (svg as SVGElement & { old?: boolean }).old = true;
    svg.dispatchEvent(new KeyboardEvent("keydown", { key: "Home", bubbles: true }));
  });
  await expect.poll(() => host.locator("svg").evaluate(svg => !(svg as SVGElement & { old?: boolean }).old)).toBe(true);
  await page.mouse.up();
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
  const kg = (JSON.parse(demoExport().toString()) as { currentBodyweightKg: number }).currentBodyweightKg.toFixed(1).replace(".", ",");
  await expect(page.locator(".bodyweight-panel b")).toHaveText(`${kg} kg`);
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

test("share: a personal record becomes an image, the body mass stays private", async ({ page }) => {
  await page.goto("#r/best");
  await page.locator(".pr-card", { hasText: "Tractions" }).click();
  await page.locator("dialog[open]").getByRole("button", { name: "Partager" }).click();
  const sheet = page.locator("dialog.share-dialog[open]");
  await expect(sheet.getByRole("heading", { name: "Aperçu du partage" })).toBeVisible();
  await expect(sheet.getByRole("img", { name: "Carte : Tractions lestées, PDC + 15 kg, 10 répétitions" })).toBeVisible();
  await expect(sheet).toContainText("Votre poids reste privé");
  await expect(sheet.getByRole("switch", { name: "Badge record perso" })).toBeChecked();
  const save = sheet.getByRole("button", { name: "Enregistrer" });
  await expect(save).toBeEnabled();
  // The card is really drawn: 1080 × 810, and the badge corner is no longer the plain background.
  const badgePixel = () => sheet.locator("canvas").evaluate((c: HTMLCanvasElement) =>
    [c.width, c.height, ...c.getContext("2d")!.getImageData(820, 74, 1, 1).data.slice(0, 3)]);
  const withBadge = await badgePixel();
  expect(withBadge.slice(0, 2)).toEqual([1080, 810]);
  await sheet.getByRole("switch", { name: "Badge record perso" }).uncheck();
  await expect(save).toBeEnabled();
  expect(await badgePixel()).not.toEqual(withBadge);
  const download = page.waitForEvent("download");
  await save.click();
  expect((await download).suggestedFilename()).toMatch(/^Track-lift-\d+\.jpg$/);
  await expect(sheet.getByRole("status")).toHaveText("Image enregistrée");
});

test("AI analysis: the file is previewed, saved, remembered and can be limited to an exercise", async ({ page }) => {
  await page.goto("#p");
  await page.getByRole("button", { name: "Analyser avec une IA" }).click();
  const sheet = page.locator("dialog.analysis-dialog[open]");
  await expect(sheet.getByRole("heading", { name: "Analyse avec une IA" })).toBeVisible();
  await expect(sheet.getByRole("radio", { name: /Bilan/ })).toHaveAttribute("aria-checked", "true");
  await sheet.getByRole("button", { name: "Tout", exact: true }).click();
  await expect(sheet.locator("[data-stats]")).toContainText("8 exercices");
  // A free question needs text before anything can be sent.
  await sheet.getByRole("radio", { name: /Question libre/ }).click();
  await expect(sheet.getByRole("button", { name: "Enregistrer" })).toBeDisabled();
  await sheet.getByRole("textbox", { name: "Ta question" }).fill("Pourquoi mon squat stagne ?");
  await expect(sheet.getByRole("button", { name: "Enregistrer" })).toBeEnabled();

  await sheet.getByRole("button", { name: "Voir le contenu" }).click();
  const preview = page.locator("dialog[open] .analysis-preview pre");
  await expect(preview).toContainText("# Demande\n\nPourquoi mon squat stagne ?");
  await expect(preview).toContainText("## Par exercice");
  await page.locator("dialog[open] .analysis-preview").getByRole("button", { name: "Fermer" }).click();

  // Limit to one exercise with the picker.
  await sheet.getByRole("button", { name: /Tous les exercices/ }).click();
  const picker = page.locator("dialog[open] .analysis-picker");
  await picker.getByRole("checkbox", { name: /Squat/ }).first().check();
  await picker.getByRole("button", { name: "Analyser 1 exercice" }).click();
  await expect(sheet.locator("[data-stats]")).toContainText("1 exercice ·");

  const download = page.waitForEvent("download");
  await sheet.getByRole("button", { name: "Enregistrer" }).click();
  const file = await download;
  expect(file.suggestedFilename()).toMatch(/^Track - Squat - \d{4}-\d\d-\d\d\.txt$/);
  const text = (await import("node:fs")).readFileSync((await file.path())!, "utf8");
  expect(text).toContain("Export limité à l'exercice « Squat ».");
  expect(JSON.parse(text.split("```json\n")[1].split("\n```")[0]).schema).toBe("track-analysis/2");
  await expect(sheet.getByRole("status")).toContainText("Fichier enregistré");

  // The choice is remembered for "Relancer ma dernière analyse".
  await sheet.getByRole("button", { name: "Retour au profil" }).click();
  await page.getByRole("button", { name: "Analyser avec une IA" }).click();
  await expect(sheet.getByRole("button", { name: /Relancer ma dernière analyse/ })).toContainText("Question libre · Squat · Tout");

  // From an exercise page, the export stays on that exercise.
  await sheet.getByRole("button", { name: "Retour au profil" }).click();
  await page.goto("./");
  await page.locator(".exercise-card", { hasText: "Développé couché" }).first().click();
  await page.getByRole("button", { name: "Analyser avec une IA" }).click();
  await expect(sheet.locator(".analysis-top small")).toHaveText("Développé couché");
  await expect(sheet.getByRole("button", { name: /Tous les exercices/ })).toHaveCount(0);
  await expect(sheet.locator("[data-stats]")).toContainText("1 exercice ·");
});

test("rewind: the month just finished opens once, page by page, and stays in Mes rewinds", async ({ page }) => {
  // beforeEach marked it as seen: forget that, as on a first visit after the 1st of the month.
  await page.evaluate(() => localStorage.removeItem("track.rewind.viewed.guest"));
  await page.reload();
  const story = page.locator("dialog.rewind-dialog[open]");
  await expect(story.getByRole("heading", { name: /Un mois/ })).toBeVisible();
  await expect(story.locator(".rewind-count")).toHaveText("1 / 5");
  await story.getByRole("button", { name: "Mettre en pause" }).click();
  await expect(story.getByRole("button", { name: "Reprendre le défilement" })).toBeVisible();
  await story.getByRole("button", { name: /Voir mon mois/ }).click();
  await expect(story.locator(".rewind-kicker")).toHaveText("01 / LA RÉGULARITÉ");
  await expect(story.locator(".rewind-calendar .day.on").first()).toBeVisible();
  await page.keyboard.press("ArrowRight");
  await expect(story.locator(".rewind-kicker")).toHaveText("02 / LES RECORDS");
  await story.getByRole("button", { name: /La suite/ }).click();
  await expect(story.locator(".rewind-kicker")).toHaveText("03 / LE TRAVAIL ACCOMPLI");
  await expect(story.locator(".rewind-big b")).toHaveText(/^\d+(,\d)?$/);
  await story.getByRole("button", { name: /La suite/ }).click();
  await expect(story.locator(".rewind-legend li").first()).toBeVisible();
  await story.getByRole("button", { name: /C’est parti pour la suite/ }).click();
  await expect(story).toHaveCount(0);

  // Seen: it does not open again, but stays in the profile.
  await page.reload();
  await page.locator("html[data-ready]").waitFor({ state: "attached" });
  await page.waitForTimeout(300);
  await expect(page.locator("dialog.rewind-dialog")).toHaveCount(0);
  await page.goto("#p");
  await page.getByRole("button", { name: "Mes rewinds" }).click();
  const months = page.locator("dialog[open] .rewind-month");
  expect(await months.count()).toBeGreaterThan(1);
  await months.first().click();
  await expect(story.locator(".rewind-count")).toHaveText("1 / 5");
  await story.getByRole("button", { name: "Fermer le rewind" }).click();
  await expect(page.locator("dialog[open] .rewind-library")).toBeVisible();
});

test("the terms, the privacy policy and the public site are one tap away, on phones and computers", async ({ page }) => {
  await importDemo(page);
  const expectLinks = async (label: string) => {
    const legal = page.getByRole("navigation", { name: "Informations légales" });
    await expect(legal, label).toHaveCount(1);
    for (const [name, path] of [["Conditions", "terms.html"], ["Confidentialité", "privacy.html"], ["Site de Track", ""]]) {
      const link = legal.getByRole("link", { name, exact: true });
      await expect(link, label).toHaveAttribute("href", `https://track-44dc4.web.app/${path}`);
      // Really reachable: nothing (floating button, bottom bar) lies over it. click scrolls to the link by itself, and
      // starts again when the screen is redrawn meanwhile (scrollIntoViewIfNeeded would fail).
      await link.click({ trial: true });
    }
  };
  for (const [width, height] of [[320, 568], [412, 839], [844, 390]] as const) {
    await page.setViewportSize({ width, height });
    for (const route of ["#", "#p"]) { await page.goto(route); await expectLinks(`${width}×${height} ${route}`); }
  }
  for (const [width, height] of [[768, 1024], [1024, 600], [1440, 900]] as const) {
    await page.setViewportSize({ width, height });
    for (const route of ["#", "#e/1", "#r", "#t"]) { await page.goto(route); await expectLinks(`${width}×${height} ${route}`); }
  }
});
