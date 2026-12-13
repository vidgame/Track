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

// --- Fonction Amis (social.js) ---------------------------------------------------------

const { onCall, HttpsError } = require('firebase-functions/v2/https');
const social = require('./social');

/**
 * Enveloppe commune : compte connecté non anonyme exigé, erreurs métier traduites en
 * HttpsError avec une raison stable (details.reason) que l'application traduit.
 */
function socialCallable(handler) {
  return onCall({ region: 'europe-west1', timeoutSeconds: 30, memory: '256MiB' }, async (request) => {
    const auth = request.auth;
    if (!auth || auth.token?.firebase?.sign_in_provider === 'anonymous') {
      throw new HttpsError('unauthenticated', 'signed-out', { reason: 'signed-out' });
    }
    try {
      return await handler(getFirestore(), auth.uid, request.data || {}, Date.now());
    } catch (error) {
      if (error instanceof social.SocialError) throw new HttpsError(error.code, error.reason, { reason: error.reason });
      logger.error('Fonction Amis en échec', { uid: auth.uid, error: String(error) });
      throw new HttpsError('internal', 'internal', { reason: 'internal' });
    }
  });
}

exports.socialSetup = socialCallable(social.setup);
exports.socialRegenerateCode = socialCallable(social.regenerateCode);
exports.socialSendRequest = socialCallable(social.sendRequest);
exports.socialRespond = socialCallable(social.respond);
exports.socialRemove = socialCallable(social.remove);
exports.socialPublish = socialCallable(social.publish);
exports.socialReport = socialCallable(social.report);
exports.socialLeave = socialCallable(social.leave);
