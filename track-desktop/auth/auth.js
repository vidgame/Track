import { initializeApp } from 'firebase/app';
import {
  getAuth,
  GoogleAuthProvider,
  signInWithPopup,
  inMemoryPersistence,
  setPersistence,
  signOut,
} from 'firebase/auth';
const app = initializeApp(JSON.parse(document.querySelector('#config').textContent));
const auth = getAuth(app),
  button = document.querySelector('#login'),
  status = document.querySelector('#status');
button.onclick = async () => {
  button.disabled = true;
  status.textContent = 'Ouverture de Google…';
  try {
    await setPersistence(auth, inMemoryPersistence);
    const provider = new GoogleAuthProvider();
    provider.setCustomParameters({ prompt: 'select_account' });
    const { user } = await signInWithPopup(auth, provider);
    const response = await fetch('/complete/' + document.querySelector('#nonce').textContent, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ idToken: await user.getIdToken(), refreshToken: user.refreshToken }),
    });
    if (!response.ok) throw Error('La connexion à l’application a échoué.');
    await signOut(auth);
    status.textContent = 'Connexion réussie. Tu peux fermer cet onglet et retourner dans Track Analytics.';
    button.hidden = true;
  } catch (error) {
    button.disabled = false;
    status.textContent =
      error.code === 'auth/unauthorized-domain'
        ? 'Le domaine localhost doit être autorisé dans Firebase Console → Authentication → Settings → Authorized domains pour le projet Track. Tu peux utiliser l’import de fichier en attendant.'
        : `Connexion impossible : ${error.message}`;
  }
};
