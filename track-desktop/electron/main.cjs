const { app, BrowserWindow, ipcMain, dialog, safeStorage, protocol, net, Menu } = require('electron');
const fs = require('node:fs/promises');
const path = require('node:path');
const { pathToFileURL } = require('node:url');
const cloud = require('./cloud.cjs');
protocol.registerSchemesAsPrivileged([
  { scheme: 'track', privileges: { standard: true, secure: true, supportFetchAPI: true } },
]);
let win,
  auth = null,
  lastData = null,
  generation = 0;
// Mode de test automatisé : jamais dans l'exécutable distribué.
const smoke = !app.isPackaged && process.argv.includes('--smoke-test');
// Une seule instance écrit dans le profil (compte et copie locale).
const primary = smoke || app.requestSingleInstanceLock();
if (!primary) app.quit();
app.on('second-instance', () => {
  if (win) {
    if (win.isMinimized()) win.restore();
    win.focus();
  }
});
const smokeDir = process.argv.find((x) => x.startsWith('--smoke-dir='))?.slice(12);
if (smoke && smokeDir) app.setPath('userData', path.resolve(smokeDir));
const userFile = (n) => path.join(app.getPath('userData'), n);
function safeDecode(value) {
  try {
    return decodeURIComponent(value);
  } catch {
    return null;
  }
}
async function atomic(file, data) {
  const temp = file + '.tmp';
  await fs.mkdir(path.dirname(file), { recursive: true });
  await fs.writeFile(temp, data);
  await fs.rename(temp, file);
}
async function validator(raw) {
  const { normalize } = await import('../src/analysis.mjs');
  normalize(raw);
  return raw;
}
function handler(name, fn) {
  ipcMain.handle(name, async (event, ...args) => {
    if (
      event.sender !== win?.webContents ||
      event.senderFrame !== win.webContents.mainFrame ||
      !event.senderFrame.url.startsWith('track://app/')
    )
      throw Error('Accès refusé.');
    try {
      return { ok: true, value: await fn(...args) };
    } catch (error) {
      return { ok: false, error: error.message || 'Action impossible.' };
    }
  });
}
async function saveAuth() {
  if (auth && (await safeStorage.isAsyncEncryptionAvailable()))
    await atomic(userFile('account.bin'), await safeStorage.encryptStringAsync(JSON.stringify(auth)));
}
// La copie locale contient tout l'historique : chiffrée avec safeStorage quand le système le permet.
async function saveData(payload) {
  await validator(payload.data);
  if (payload.alternative) await validator(payload.alternative);
  const text = JSON.stringify(payload);
  if (await safeStorage.isAsyncEncryptionAvailable()) {
    await atomic(userFile('snapshot.bin'), await safeStorage.encryptStringAsync(text));
    await fs.rm(userFile('snapshot.json'), { force: true });
  } else {
    await atomic(userFile('snapshot.json'), text);
    await fs.rm(userFile('snapshot.bin'), { force: true });
  }
  lastData = payload;
  return payload;
}
async function removeSnapshot() {
  await fs.rm(userFile('snapshot.json'), { force: true });
  await fs.rm(userFile('snapshot.bin'), { force: true });
}
async function readSnapshot() {
  try {
    return (await safeStorage.decryptStringAsync(await fs.readFile(userFile('snapshot.bin')))).result;
  } catch {
    return fs.readFile(userFile('snapshot.json'), 'utf8');
  }
}
handler('restore', async () => ({
  snapshot: lastData,
  account: auth ? { email: auth.email } : null,
  canRemember: await safeStorage.isAsyncEncryptionAvailable(),
}));
handler('import', async () => {
  const choice = await dialog.showOpenDialog(win, {
    title: 'Ouvrir les données Track',
    properties: ['openFile'],
    filters: [{ name: 'Export Track', extensions: ['json', 'txt'] }],
  });
  if (choice.canceled) return null;
  const file = choice.filePaths[0];
  if ((await fs.stat(file)).size > 100 * 1024 * 1024)
    throw Error('Fichier trop volumineux (100 Mo maximum).');
  const raw = JSON.parse((await fs.readFile(file, 'utf8')).replace(/^\uFEFF/, ''));
  await validator(raw);
  generation++;
  return saveData({ data: raw, source: 'file', filename: path.basename(file), importedAt: Date.now() });
});
handler('login', async () => {
  const ticket = ++generation;
  const next = await cloud.login();
  if (ticket !== generation) throw Error('Connexion annulée.');
  auth = next;
  await saveAuth();
  return { email: auth.email };
});
handler('cancel-login', async () => {
  generation++;
  cloud.cancelLogin();
});
handler('sync', async () => {
  if (!auth) throw Error('Connecte ton compte Google pour lire la sauvegarde Track.');
  const ticket = generation,
    next = await cloud.refresh(auth);
  if (ticket !== generation) throw Error('Lecture annulée.');
  auth = next;
  await saveAuth();
  const previous = lastData?.source === 'cloud' && lastData.uid === auth.uid ? lastData : null;
  const result = await cloud.readCloud(auth, previous);
  if (ticket !== generation) throw Error('Lecture annulée.');
  if (result.unchanged) return previous;
  return saveData({ ...result, source: 'cloud', email: auth.email, uid: auth.uid, importedAt: Date.now() });
});
handler('logout', async () => {
  generation++;
  cloud.cancelLogin();
  auth = null;
  await fs.rm(userFile('account.bin'), { force: true });
  if (lastData?.source === 'cloud') {
    lastData = null;
    await removeSnapshot();
  }
  return true;
});
handler('forget', async () => {
  generation++;
  lastData = null;
  await removeSnapshot();
  return true;
});
handler('export', async (kind, content) => {
  if (
    !['csv', 'json', 'md'].includes(kind) ||
    typeof content !== 'string' ||
    content.length > 100 * 1024 * 1024
  )
    throw Error('Export invalide.');
  const choice = await dialog.showSaveDialog(win, {
    defaultPath: `track-analyse-${new Date().toISOString().slice(0, 10)}.${kind}`,
    filters: [{ name: kind.toUpperCase(), extensions: [kind] }],
  });
  if (choice.canceled) return false;
  await fs.writeFile(choice.filePath, (kind === 'csv' ? '\uFEFF' : '') + content, 'utf8');
  return true;
});
handler('pdf', async () => {
  const choice = await dialog.showSaveDialog(win, {
    defaultPath: 'track-rapport.pdf',
    filters: [{ name: 'Rapport PDF', extensions: ['pdf'] }],
  });
  if (choice.canceled) return false;
  const bytes = await win.webContents.printToPDF({ printBackground: true, preferCSSPageSize: true });
  await fs.writeFile(choice.filePath, bytes);
  return true;
});
app.whenReady().then(async () => {
  if (!primary) return;
  if (smoke) {
    const { demoData } = await import('../src/analysis.mjs');
    await fs.mkdir(smokeDir, { recursive: true });
    await fs.writeFile(path.join(smokeDir, 'fixture.json'), JSON.stringify(demoData()));
    dialog.showOpenDialog = async () => ({
      canceled: false,
      filePaths: [path.join(smokeDir, 'fixture.json')],
    });
    dialog.showSaveDialog = async (_win, options) => ({
      canceled: false,
      filePath: path.join(smokeDir, path.basename(options.defaultPath)),
    });
  }
  protocol.handle('track', (request) => {
    const url = new URL(request.url),
      relative = safeDecode(url.pathname);
    if (url.hostname !== 'app' || relative === null) return new Response('', { status: 403 });
    const file = path.resolve(__dirname, '../src', '.' + relative);
    const root = path.resolve(__dirname, '../src') + path.sep;
    if (!file.startsWith(root)) return new Response('', { status: 403 });
    return net.fetch(pathToFileURL(file).toString());
  });
  try {
    if (await safeStorage.isAsyncEncryptionAvailable())
      auth = JSON.parse(
        (await safeStorage.decryptStringAsync(await fs.readFile(userFile('account.bin')))).result,
      );
  } catch {}
  try {
    const cached = JSON.parse(await readSnapshot());
    await validator(cached.data);
    if (cached.alternative) await validator(cached.alternative);
    lastData = cached;
  } catch {}
  win = new BrowserWindow({
    width: 1480,
    height: 960,
    minWidth: 1000,
    minHeight: 700,
    title: 'Track Analytics',
    icon: path.join(__dirname, '../assets/track.png'),
    backgroundColor: '#0b0e14',
    show: !smoke,
    webPreferences: {
      preload: path.join(__dirname, 'preload.cjs'),
      nodeIntegration: false,
      contextIsolation: true,
      sandbox: true,
    },
  });
  Menu.setApplicationMenu(null);
  win.webContents.setWindowOpenHandler(() => ({ action: 'deny' }));
  win.webContents.on('will-navigate', (event, url) => {
    if (!url.startsWith('track://app/')) event.preventDefault();
  });
  win.webContents.session.setPermissionRequestHandler((_wc, _permission, callback) => callback(false));
  await win.loadURL('track://app/index.html');
  if (smoke) {
    try {
      const result = await win.webContents.executeJavaScript(
        `(async()=>{await new Promise(r=>setTimeout(r,600));return window.runSmokeTest();})()`,
      );
      result.native = await win.webContents.executeJavaScript('window.runNativeSmokeTest()');
      result.errors.push(...result.native.errors);
      const stamp = new Date().toISOString().slice(0, 10);
      const csv = await fs.readFile(path.join(smokeDir, `track-analyse-${stamp}.csv`), 'utf8');
      const json = JSON.parse(await fs.readFile(path.join(smokeDir, `track-analyse-${stamp}.json`), 'utf8'));
      const markdown = await fs.readFile(path.join(smokeDir, `track-analyse-${stamp}.md`), 'utf8');
      const exportPdf = await fs.readFile(path.join(smokeDir, 'track-rapport.pdf'));
      if (
        !csv.includes('Développé couché') ||
        json.records.length < 1000 ||
        !markdown.includes('## Méthodes') ||
        exportPdf.subarray(0, 4).toString() !== '%PDF'
      )
        result.errors.push('Contenu des exports incorrect.');
      await fs.mkdir(smokeDir, { recursive: true });
      await fs.writeFile(path.join(smokeDir, 'result.json'), JSON.stringify(result, null, 2));
      for (const page of [
        'overview',
        'exercises',
        'sessions',
        'volume',
        'activity',
        'compare',
        'goals',
        'records',
        'methods',
        'lab',
      ]) {
        await win.webContents.executeJavaScript(`window.snapshotSmokePage(${JSON.stringify(page)})`);
        await new Promise((resolve) => setTimeout(resolve, 180));
        const image = await win.webContents.capturePage();
        await fs.writeFile(path.join(smokeDir, page + '.png'), image.toPNG());
      }
      const pdf = await win.webContents.printToPDF({ printBackground: true, preferCSSPageSize: true });
      await fs.writeFile(path.join(smokeDir, 'report.pdf'), pdf);
      console.log(JSON.stringify(result));
      app.exit(result.errors?.length ? 1 : 0);
    } catch (e) {
      console.error(e);
      app.exit(1);
    }
  }
});
app.on('window-all-closed', () => {
  cloud.cancelLogin();
  app.quit();
});
