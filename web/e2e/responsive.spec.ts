// The site fits every screen: phones (small and large, upright or sideways), tablets and computers.
import { expect, test } from "@playwright/test";
import { importDemo } from "./helpers.ts";

const SCREENS = [[320, 568], [390, 844], [844, 390], [768, 1024], [1024, 768], [1440, 900], [1920, 1080], [2560, 1300]] as const;
const ROUTES = ["#", "#e/1", "#r", "#r/best", "#t", "#p", "#p/s"];

const DESK_ROUTES = [...ROUTES, "#e"];

test("no screen scrolls sideways; each kind of screen gets its own navigation", async ({ page }) => {
  await importDemo(page);
  for (const [width, height] of SCREENS) {
    await page.setViewportSize({ width, height });
    const desk = width >= 700 && height > 540;
    for (const route of desk ? DESK_ROUTES : ROUTES) {
      await page.goto(route);
      await page.locator("html[data-ready]").waitFor({ state: "attached" });
      // clientWidth, not innerWidth: on a phone, content wider than the screen widens the layout viewport (and
      // innerWidth with it), so the difference with innerWidth stays at 0 however far the page overflows.
      const overflow = await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth);
      expect(overflow, `${width}×${height} ${route}`).toBeLessThanOrEqual(0);
    }
    await expect(page.getByRole("navigation", { name: "Navigation principale" }), `${width}×${height}`).toHaveCount(1);
    if (desk) {
      const side = (await page.locator(".d-side").boundingBox())!, main = (await page.locator("main").boundingBox())!;
      expect(side.height, `${width}×${height}`).toBe(height);
      expect(main.x, `${width}×${height}`).toBeGreaterThanOrEqual(side.width);
    } else {
      await expect(page.locator(".d-side")).toHaveCount(0);
      const nav = (await page.locator("nav.bottom").boundingBox())!;
      if (width > height) expect(nav.height, `${width}×${height}`).toBeGreaterThan(nav.width);
      else expect(nav.width, `${width}×${height}`).toBe(width);
    }
  }
});

test("computers and tablets: the profile sits in the top right corner of every page, over nothing", async ({ page }) => {
  await importDemo(page);
  for (const width of [768, 1100, 1920, 2560]) {
    await page.setViewportSize({ width, height: 900 });
    for (const route of DESK_ROUTES) {
      await page.goto(route);
      await page.locator("html[data-ready]").waitFor({ state: "attached" });
      const corner = page.getByRole("link", { name: "Profil et données" });
      await expect(corner, `${width} ${route}`).toHaveCount(1);
      const box = (await corner.boundingBox())!;
      expect(box.width, `${width} ${route}`).toBeGreaterThanOrEqual(56);
      expect(width - (box.x + box.width), `${width} ${route}`).toBeLessThan(40);
      expect(box.y, `${width} ${route}`).toBeLessThan(40);
      const touching = await page.evaluate(() => {
        const avatar = [...document.querySelectorAll(".d-avatar")].find(a => a.getClientRects().length)!, a = avatar.getBoundingClientRect();
        return [...document.querySelectorAll("main :is(h1, h2, button, a, input)")].filter(e => e !== avatar).filter(e => {
          const b = e.getBoundingClientRect();
          return b.width && b.left < a.right && b.right > a.left && b.top < a.bottom && b.bottom > a.top;
        }).map(e => e.outerHTML.slice(0, 80));
      });
      expect(touching, `${width} ${route}`).toEqual([]);
    }
  }
});

test("computers: the exercise list stays beside the chosen exercise; upright tablets show one, then the other", async ({ page }) => {
  await importDemo(page);
  await page.setViewportSize({ width: 1440, height: 900 });
  await page.goto("#e");
  const list = page.locator(".d-list"), title = page.locator(".d-detail h1");
  await list.getByRole("link", { name: "Squat" }).click();
  await expect(title).toHaveText("Squat");
  await expect(list.getByRole("link", { name: "Squat" })).toHaveAttribute("aria-current", "page");
  await list.getByRole("searchbox").fill("militaire");
  await expect(list.locator(".d-items a")).toHaveCount(1);
  await list.locator(".d-items a").click();
  await expect(title).toHaveText("Développé militaire");
  await expect(list.getByRole("searchbox")).toHaveValue("militaire");

  await page.setViewportSize({ width: 768, height: 1024 });
  await expect(list).toBeHidden();
  await page.locator(".d-back").click();
  await expect(list).toBeVisible();
  await expect(title).toBeHidden();
});

test("computers: a set added on the page shows in its history and leads the records, which can be filtered and sorted", async ({ page }) => {
  await importDemo(page);
  await page.setViewportSize({ width: 1440, height: 900 });
  await page.goto("#e/1");
  await page.getByRole("button", { name: "Nouvelle série" }).click();
  const dialog = page.locator("dialog[open]");
  await dialog.locator("input[name=weight]").fill("150");
  await dialog.locator("input[name=reps]").fill("3");
  await dialog.getByRole("button", { name: "Enregistrer" }).click();
  await expect(page.locator(".d-history tbody tr").first()).toContainText("150 kg × 3");
  await expect(page.locator(".d-strip")).toContainText("150 kg × 3");
  await page.goto("#r/best");
  await expect(page.locator(".d-hero").first()).toContainText("Développé couché");
  await expect(page.locator(".d-hero").first()).toContainText("150kg");
  const names = page.locator(".d-pr-top b"), sort = page.getByRole("combobox", { name: "Trier par" });
  const total = await names.count();
  await sort.selectOption("name");
  const sorted = await names.allTextContents();
  expect(sorted).toHaveLength(total);
  expect(sorted).toEqual(sorted.toSorted((a, b) => a.localeCompare(b, "fr")));
  await sort.selectOption("best");
  await expect(names.first()).toHaveText("Développé couché");
  await page.getByRole("button", { name: "Pecs", exact: false }).and(page.locator("[data-group]")).click();
  await expect(names).toHaveText(["Développé couché"]);
  await names.first().click();
  await expect(page.locator("dialog[open]")).toContainText("150 kg x 3");
});

test("the rest timer runs from the side bar and carries on across the pages and layouts", async ({ page }) => {
  await page.setViewportSize({ width: 1440, height: 900 });
  await page.goto("./");
  await page.getByRole("button", { name: "Lancer un repos de 2:00" }).click();
  await expect(page.locator(".d-rest b")).toHaveText(/^0[12]:\d\d$/);
  await page.locator(".d-side a[href='#t']").click();
  await expect(page.locator(".d-timer .ring b")).toHaveText(/^0[12]:\d\d$/);
  await page.setViewportSize({ width: 390, height: 844 });
  await expect(page.locator(".d-side")).toHaveCount(0);
  await expect(page.locator("nav.bottom a[data-tab='#t'] span")).toHaveText(/^0[12]:\d\d$/);
});

test("a long name or note without spaces does not widen any screen", async ({ page }) => {
  const long = (start: string) => start + "x".repeat(150);
  const day = Date.now() - 3_600_000;
  const data = {
    exercises: [{ id: 1, name: long("Développé"), category: "Pecs", isBodyweight: false, bodyweightKg: 0 }],
    records: [1, 2].map(id => ({ id, exerciseId: 1, date: day - id * 86_400_000 * 3, weight: 80 + id, reps: 5, bodyweightKg: 0,
      note: long("Note"), rir: null, rpe: null })),
    goals: [{ id: "g", name: long("Objectif"), targetWeight: 100, targetReps: 1, isCompleted: false, linkedExerciseId: 1,
      autoValidate: true, exactMatch: false }],
    currentBodyweightKg: 0, favoriteRecordIds: [1],
  };
  await page.goto("#p/s");
  await page.locator("html[data-ready]").waitFor({ state: "attached" });
  await page.locator("input[type=file]").setInputFiles({ name: "track.json", mimeType: "application/json", buffer: Buffer.from(JSON.stringify(data)) });
  await page.locator("dialog[open]").getByRole("button", { name: "Remplacer" }).click();
  await expect(page.locator(".toast")).toContainText("importées");
  for (const width of [320, 390, 768, 1100, 1440]) {
    await page.setViewportSize({ width, height: 800 });
    for (const route of ["#", "#e", "#e/1", "#r", "#r/best"]) {
      await page.goto(route);
      await page.locator("html[data-ready]").waitFor({ state: "attached" });
      const overflow = await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth);
      expect(overflow, `${width} ${route}`).toBeLessThanOrEqual(0);
    }
  }
});
