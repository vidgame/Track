// Cloud backup between two browsers of the same Google account, against the Firestore and Authentication
// emulators with the real security rules (npm run test:e2e:cloud). Each test uses its own account.
import { expect, test, type Browser, type Page } from "@playwright/test";

async function device(browser: Browser, account: string): Promise<Page> {
  const context = await browser.newContext();
  const page = await context.newPage();
  await page.goto("#p");
  await page.evaluate(user => localStorage.setItem("track.e2eUser", JSON.stringify(user)), account);
  return page;
}

async function signIn(page: Page) {
  await page.goto("#p");
  const signIn = page.getByRole("button", { name: "Se connecter avec Google" });
  await expect(signIn).toBeDisabled();
  await page.getByRole("checkbox", { name: /J’ai lu et j’accepte/ }).check();
  await signIn.click();
  await expect(page.locator(".sync-pill")).toHaveText(/Cloud : (À jour|Cloud vide)/, { timeout: 20_000 });
}

async function addSet(page: Page, exerciseName: string, weight: string, reps: string) {
  await page.goto("./");
  const card = page.locator(".exercise-card", { hasText: exerciseName });
  if (await card.count()) await card.click();
  else {
    await page.getByRole("button", { name: "Ajouter" }).click();
    await page.locator("dialog[open]").getByRole("button", { name: "Saisie libre" }).click();
    await page.locator("dialog[open] input[name=name]").fill(exerciseName);
    await page.locator("dialog[open]").getByRole("button", { name: "Créer" }).click();
  }
  await page.getByRole("button", { name: "Nouvelle série" }).click();
  await page.locator("dialog[open] input[name=weight]").fill(weight);
  await page.locator("dialog[open] input[name=reps]").fill(reps);
  await page.locator("dialog[open]").getByRole("button", { name: "Enregistrer" }).click();
  await expect(page.locator("dialog[open]")).toHaveCount(0);
}

async function syncNow(page: Page) {
  await page.goto("#p/s");
  const button = page.getByRole("button", { name: "Synchroniser maintenant" });
  await expect(button).toBeEnabled({ timeout: 20_000 });
  await button.click();
  // The status says "Synchronisation…" from the tap on, so "À jour" is this sync's answer, not the previous one's.
  await expect(page.locator(".sync-state")).toHaveText(/À jour|fusionnées/, { timeout: 20_000 });
  await expect(button).toBeEnabled();
}

test("a set logged in one browser reaches the other, in both directions", async ({ browser }) => {
  const account = `e2e-${Date.now()}-${Math.random().toString(36).slice(2, 8)}`;
  const first = await device(browser, account);
  await signIn(first);
  // Automatic backup a few seconds after the change, as on the phone: wait for its Firestore commit.
  const backup = first.waitForResponse(r => r.url().includes(":commit") && r.ok(), { timeout: 20_000 });
  await addSet(first, "Développé couché", "80", "5");
  await backup;
  await first.goto("#p/s");
  await expect(first.locator(".sync-state")).toHaveText("À jour", { timeout: 20_000 });
  await expect(first.getByText(/Dernière sauvegarde/)).toBeVisible();

  // The terms ticked at sign-in are recorded for the account, with the server time (checked by the rules).
  const uid = await first.evaluate(() => Object.keys(localStorage).find(k => k.startsWith("track.sync."))!.slice("track.sync.".length));
  await expect.poll(async () => {
    const response = await fetch(`http://127.0.0.1:8088/v1/projects/demo-track-web/databases/(default)/documents/users/${uid}`, { headers: { Authorization: "Bearer owner" } });
    const fields = (await response.json()).fields?.legal_acceptance?.mapValue?.fields;
    return fields ? [fields.terms_version.stringValue, "accepted_at" in fields] : null;
  }, { timeout: 10_000 }).toEqual([expect.any(String), true]);

  const second = await device(browser, account);
  await signIn(second);
  await second.goto("./");
  await expect(second.locator(".exercise-card")).toContainText("Développé couché");

  await addSet(second, "Développé couché", "82,5", "5");
  await syncNow(second);
  await syncNow(first);
  await first.goto("./");
  await first.locator(".exercise-card", { hasText: "Développé couché" }).click();
  await expect(first.locator(".daycard-head")).toContainText("2 séries");
  await expect(first.locator(".daycard-head")).toContainText("82,5 kg");
});

test("changes made on both sides without syncing are merged", async ({ browser }) => {
  const account = `e2e-${Date.now()}-${Math.random().toString(36).slice(2, 8)}`;
  const first = await device(browser, account);
  await signIn(first);
  await addSet(first, "Squat", "100", "5");
  await syncNow(first);
  const second = await device(browser, account);
  await signIn(second);
  // Both browsers now share the same base; each adds its own exercise before the other syncs.
  await addSet(first, "Rowing barre", "60", "8");
  await addSet(second, "Curl incliné", "14", "10");
  await syncNow(first);
  await syncNow(second);
  await syncNow(first);
  for (const page of [first, second]) {
    await page.goto("./");
    await expect(page.locator(".exercise-card")).toHaveCount(3);
  }
});

test("two tabs of the same browser (or the installed app next to a tab) back up every set", async ({ browser }) => {
  const account = `e2e-${Date.now()}-${Math.random().toString(36).slice(2, 8)}`;
  const tab = await device(browser, account);
  await signIn(tab);
  // Same browser, same data and same sign-in: the second tab needs no sign-in of its own.
  const other = await tab.context().newPage();
  await other.goto("#p");
  await expect(other.locator(".sync-pill")).toHaveText(/Cloud : /, { timeout: 20_000 });
  await addSet(tab, "Squat", "100", "5");
  await addSet(other, "Squat", "105", "5");
  await addSet(tab, "Squat", "110", "3");
  await syncNow(other);
  await syncNow(tab);
  await expect(tab.locator("dialog[open]")).toHaveCount(0);
  await expect(other.locator("dialog[open]")).toHaveCount(0);

  // Another device of the account receives the three sets.
  const elsewhere = await device(browser, account);
  await signIn(elsewhere);
  await elsewhere.goto("./");
  await elsewhere.locator(".exercise-card", { hasText: "Squat" }).click();
  await expect(elsewhere.locator(".daycard-head")).toContainText("3 séries");
  await elsewhere.locator(".daycard-head").click();
  for (const set of ["100 kg x 5", "105 kg x 5", "110 kg x 3"]) await expect(elsewhere.locator(".setrow", { hasText: set })).toHaveCount(1);
});

test("a set logged without network is backed up when the network comes back", async ({ browser }) => {
  const account = `e2e-${Date.now()}-${Math.random().toString(36).slice(2, 8)}`;
  const gym = await device(browser, account);
  await signIn(gym);
  await addSet(gym, "Soulevé de terre", "140", "3");
  await syncNow(gym);
  // In the basement of the gym: no network.
  await gym.context().setOffline(true);
  await addSet(gym, "Soulevé de terre", "150", "2");
  await gym.goto("#p/s");
  await expect(gym.locator(".sync-state")).toHaveText(/Hors ligne/, { timeout: 20_000 });
  // Back outside: the backup leaves by itself.
  const backup = gym.waitForResponse(r => r.url().includes(":commit") && r.ok(), { timeout: 30_000 });
  await gym.context().setOffline(false);
  await backup;
  await expect(gym.locator(".sync-state")).toHaveText("À jour", { timeout: 20_000 });

  const home = await device(browser, account);
  await signIn(home);
  await home.goto("./");
  await home.locator(".exercise-card", { hasText: "Soulevé de terre" }).click();
  await expect(home.locator(".daycard-head")).toContainText("2 séries");
});

test("a signed-in browser is not asked for the guest's agreement to the terms; once signed out, it is", async ({ browser }) => {
  const page = await device(browser, `e2e-${Date.now()}-${Math.random().toString(36).slice(2, 8)}`);
  await signIn(page);
  // Signed in before this agreement existed.
  await page.evaluate(() => localStorage.removeItem("track.legalGuest"));
  await page.reload();
  await expect(page.locator(".sync-pill")).toHaveText(/Cloud : /, { timeout: 20_000 });
  await expect(page.locator("dialog[data-terms]")).toHaveCount(0);
  await page.getByRole("button", { name: "Se déconnecter" }).click();
  await page.locator("dialog[open]").getByRole("button", { name: "Se déconnecter" }).click();
  await expect(page.locator("dialog[data-terms]")).toBeVisible();
});

test("different data: both versions are compared, one tap replaces nothing, and the replaced cloud can be restored", async ({ browser }) => {
  const account = `e2e-${Date.now()}-${Math.random().toString(36).slice(2, 8)}`;
  const phone = await device(browser, account);
  await signIn(phone);
  await addSet(phone, "Squat", "100", "5");
  await addSet(phone, "Squat", "110", "3");
  await syncNow(phone);

  // A browser that already has data of its own, and never synced: the two cannot be merged.
  const site = await device(browser, account);
  await addSet(site, "Rowing barre", "60", "8");
  await site.goto("#p");
  await site.getByRole("checkbox", { name: /J’ai lu et j’accepte/ }).check();
  await site.getByRole("button", { name: "Se connecter avec Google" }).click();
  const dialog = site.locator("dialog[data-conflict]");
  await expect(dialog).toContainText("Quelle version garder ?", { timeout: 20_000 });
  await expect(dialog.locator(".version").nth(0)).toContainText(/CE NAVIGATEUR\s*1\sexercice · 1\ssérie/);
  await expect(dialog.locator(".version").nth(1)).toContainText(/CLOUD\s*1\sexercice · 2\sséries/);

  // Cancelling comes back to the comparison; the cloud is untouched.
  await dialog.locator("[data-keep-local]").click();
  await expect(dialog).toContainText("Remplacer le cloud ?");
  await dialog.getByRole("button", { name: "Annuler" }).click();
  await expect(dialog).toContainText("Quelle version garder ?");
  await syncNow(phone);
  await phone.goto("./");
  await expect(phone.locator(".exercise-card")).toContainText("Squat");

  const backup = site.waitForResponse(r => r.url().includes(":commit") && r.ok(), { timeout: 20_000 });
  await dialog.locator("[data-keep-local]").click();
  await dialog.getByRole("button", { name: "Remplacer le cloud" }).click();
  await backup;
  await site.goto("#p/s");
  await expect(site.locator(".sync-state")).toHaveText("À jour", { timeout: 20_000 });
  const copy = site.locator(".copies .row", { hasText: "Cloud, remplacé par ce navigateur" });
  await expect(copy).toContainText(/1\sexercice · 2\sséries/);

  // The replaced cloud comes back, and the other devices get it.
  await copy.getByRole("button", { name: "Restaurer" }).click();
  await site.locator("dialog[open]").getByRole("button", { name: "Remplacer" }).click();
  await expect(site.locator(".toast")).toContainText("Copie récupérée");
  await syncNow(site);
  await syncNow(phone);
  for (const page of [site, phone]) {
    await page.goto("./");
    await expect(page.locator(".exercise-card")).toHaveCount(1);
    await expect(page.locator(".exercise-card")).toContainText("Squat");
  }
});
