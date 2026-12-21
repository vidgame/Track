// Accessibility: axe-core on every screen with the demo data, and on the empty first visit. Serious and critical
// problems fail the test.
import { expect, test } from "@playwright/test";
import AxeBuilder from "@axe-core/playwright";
import { importDemo } from "./helpers.ts";

const SCREENS = ["#", "#e/1", "#e/3", "#r", "#r/best", "#t", "#p", "#p/s"];

async function problems(page: import("@playwright/test").Page, label: string) {
  const { violations } = await new AxeBuilder({ page }).analyze();
  return violations.filter(v => v.impact === "serious" || v.impact === "critical")
    .map(v => `${label} ${v.id}: ${v.help}\n    ${v.nodes.slice(0, 4).map(n => `${n.target.join(" ")} — ${n.failureSummary?.split("\n").slice(1, 2).join("")}`).join("\n    ")}`);
}

test("no serious accessibility problem on the first visit", async ({ page }) => {
  await page.goto("./");
  await page.locator("html[data-ready]").waitFor({ state: "attached" });
  const found = await problems(page, "# (vide)");
  expect(found, found.join("\n")).toEqual([]);
});

test("no serious accessibility problem with data", async ({ page }) => {
  await importDemo(page);
  const found: string[] = [];
  for (const screen of SCREENS) {
    await page.goto(`./${screen}`);
    await page.waitForTimeout(300);
    found.push(...await problems(page, screen));
  }
  // Dialogs: a new set, and the actions of a set.
  await page.goto("./#e/1");
  await page.getByRole("button", { name: "Nouvelle série" }).click();
  found.push(...await problems(page, "#e/1 nouvelle série"));
  expect(found, found.join("\n")).toEqual([]);
});
