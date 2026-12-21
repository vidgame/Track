// Keyboard: a change of the data draws the screen again; the focus must stay where the user was, not fall back to
// the top of the page.
import { expect, test, type Page } from "@playwright/test";
import { importDemo } from "./helpers.ts";

const focused = (page: Page) => page.evaluate(() => {
  const a = document.activeElement;
  return a === document.body || !a ? "body" : `${a.localName}${[...a.attributes].filter(x => x.name.startsWith("data-")).map(x => `[${x.name}=${x.value}]`).join("")}`;
});

test("the focus survives a redraw: new set, closed dialog, deleted set, edited goal, new screen", async ({ page }) => {
  await importDemo(page);
  await page.goto("./#e/1");

  // A set saved from the keyboard: back on the button that opened the form.
  await page.locator("main [data-add]").focus();
  await page.keyboard.press("Enter");
  const form = page.locator("dialog[open]");
  await form.locator("input[name=weight]").fill("100");
  await form.locator("input[name=reps]").fill("5");
  await form.locator("input[name=reps]").press("Enter");
  await expect(form).toHaveCount(0);
  await expect.poll(() => focused(page)).toBe("button[data-add=]");

  // A set's actions closed with Échap: back on the set.
  if (!await page.locator("main .setrow").count()) await page.locator("main [data-day]").first().click();
  const second = await page.locator("main .setrow").nth(1).getAttribute("data-record");
  const third = await page.locator("main .setrow").nth(2).getAttribute("data-record");
  await page.locator("main .setrow").nth(1).focus();
  await page.keyboard.press("Enter");
  await page.locator("dialog[open]").waitFor();
  await page.keyboard.press("Escape");
  await expect.poll(() => focused(page)).toBe(`button[data-record=${second}]`);

  // The set deleted: on the one that takes its place.
  await page.keyboard.press("Enter");
  await page.locator("dialog[open] [data-delete-set]").click();
  await page.locator("dialog[open] [data-ok]").click();
  await expect(page.locator(`main [data-record="${second}"]`)).toHaveCount(0);
  await expect.poll(() => focused(page)).toBe(`button[data-record=${third}]`);

  // A goal edited from its menu: back on that menu.
  await page.goto("./#r");
  const menu = page.locator("main [data-goal-menu]").first();
  const goal = await menu.getAttribute("data-goal-menu");
  await menu.focus();
  await page.keyboard.press("Enter");
  await page.locator("dialog[open] [data-edit]").click();
  await page.locator("dialog[open] .goal-submit").click();
  await expect(page.locator("dialog[open]")).toHaveCount(0);
  await expect.poll(() => focused(page)).toBe(`button[data-goal-menu=${goal}]`);

  // A link of the screen followed: the focus moves to the new screen, Tab continues from there.
  await page.goto("./#");
  await page.locator("main a[href^='#e/']").first().focus();
  await page.keyboard.press("Enter");
  await expect(page).toHaveURL(/#e\//);
  await expect.poll(() => page.evaluate(() => document.activeElement?.localName)).toBe("main");
});
