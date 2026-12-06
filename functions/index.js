'use strict';

const { onDocumentWritten } = require('firebase-functions/v2/firestore');
const { logger } = require('firebase-functions');
const { initializeApp } = require('firebase-admin/app');
const { getFirestore, FieldValue } = require('firebase-admin/firestore');
const { backupsToDelete } = require('./cleanup');

initializeApp();

/**
 * Efface côté serveur les sauvegardes retirées (#13). L'application déplace dans
 * retired_backups les sauvegardes remplacées et les préparations abandonnées ; cette
 * fonction les supprime avec leurs sous-collections, sans coût de lecture pour le
 * téléphone. Le nettoyage par l'application reste en place tant que la fonction
 * n'est pas déployée, et les deux peuvent coexister.
 */
exports.reclaimRetiredBackups = onDocumentWritten(
  { document: 'users/{uid}', region: 'europe-west1', retry: false, timeoutSeconds: 300 },
  async (event) => {
    const after = event.data?.after;
    if (!after?.exists) return;
    const ids = backupsToDelete(after.data());
    if (ids.length === 0) return;
    const db = getFirestore();
    const user = after.ref;
    for (const id of ids) {
      // Une sauvegarde retirée ne redevient jamais active : la suppression est sûre.
      await db.recursiveDelete(user.collection('backups').doc(id));
      await db.runTransaction(async (transaction) => {
        const current = await transaction.get(user);
        if (current.exists && current.get('active_backup') !== id) {
          transaction.update(user, { retired_backups: FieldValue.arrayRemove(id) });
        }
      });
      logger.info('Sauvegarde retirée effacée', { uid: event.params.uid, backup: id });
    }
  },
);
