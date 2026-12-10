// Page de connexion servie par Track Analytics sur 127.0.0.1 (navigateur du système).
// SDK Firebase « compat » servi localement depuis auth/vendor (aucun CDN).
/* global firebase */
'use strict';
(() => {
  const config = JSON.parse(document.querySelector('#config').textContent);
  const nonce = document.querySelector('#nonce').textContent.trim();
  const app = firebase.initializeApp(config);
  const auth = app.auth();
  const button = document.querySelector('#login');
  const status = document.querySelector('#status');
  button.addEventListener('click', async () => {
    button.disabled = true;
    status.textContent = 'Ouverture de Google…';
    try {
      await auth.setPersistence(firebase.auth.Auth.Persistence.NONE);
      const provider = new firebase.auth.GoogleAuthProvider();
      provider.setCustomParameters({ prompt: 'select_account' });
      const { user } = await auth.signInWithPopup(provider);
      const response = await fetch('/complete/' + nonce, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ idToken: await user.getIdToken(), refreshToken: user.refreshToken }),
      });
      if (!response.ok) throw Error('La connexion à l’application a échoué.');
      await auth.signOut();
      status.textContent = 'Connexion réussie. Tu peux fermer cet onglet et retourner dans Track Analytics.';
      button.hidden = true;
    } catch (error) {
      button.disabled = false;
      status.textContent =
        error.code === 'auth/unauthorized-domain'
          ? 'Le domaine localhost doit être autorisé dans Firebase Console → Authentication → Settings → Authorized domains pour le projet Track. Tu peux utiliser l’import de fichier en attendant.'
          : `Connexion impossible : ${error.message}`;
    }
  });
})();
