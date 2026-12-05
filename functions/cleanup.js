'use strict';

/**
 * Sauvegardes à effacer d'après le document racine users/{uid} : celles listées dans
 * retired_backups, jamais la sauvegarde active. Même règle que canReclaimBackup (Android).
 * @param {Record<string, unknown> | undefined} root
 * @returns {string[]}
 */
function backupsToDelete(root) {
  if (!root || !Array.isArray(root.retired_backups)) return [];
  const active = typeof root.active_backup === 'string' ? root.active_backup : null;
  const ids = root.retired_backups.filter(
    (id) => typeof id === 'string' && id.length > 0 && id.length <= 64 && !id.includes('/') && id !== active,
  );
  return [...new Set(ids)];
}

module.exports = { backupsToDelete };
