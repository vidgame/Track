const { contextBridge, ipcRenderer } = require('electron');
const call = async (name, ...args) => {
  const r = await ipcRenderer.invoke(name, ...args);
  if (!r.ok) throw Error(r.error);
  return r.value;
};
contextBridge.exposeInMainWorld('trackDesktop', {
  restore: () => call('restore'),
  importFile: () => call('import'),
  login: () => call('login'),
  cancelLogin: () => call('cancel-login'),
  sync: () => call('sync'),
  logout: () => call('logout'),
  forget: () => call('forget'),
  exportFile: (kind, content) => call('export', kind, content),
  pdf: () => call('pdf'),
});
