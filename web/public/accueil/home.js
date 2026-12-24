// Bouton « Télécharger l'APK » : cherche la dernière version publiée sur GitHub (ni brouillon, ni préversion, ni version PC)
// et lance le téléchargement. GitHub n'est contacté qu'au clic. Sans JavaScript, ou si GitHub ne répond pas, le lien
// ouvre la page de la dernière version.
(() => {
  const API = 'https://api.github.com/repos/vidgame/Track/releases?per_page=50';
  const latestApk = async () => {
    const response = await fetch(API, { headers: { Accept: 'application/vnd.github+json' }, signal: AbortSignal.timeout(6000) });
    if (!response.ok) return null;
    // Les versions sont listées de la plus récente à la plus ancienne.
    for (const release of await response.json()) {
      if (release.draft || release.prerelease || release.tag_name.startsWith('pc-')) continue;
      const apk = release.assets.find((asset) => asset.name.endsWith('.apk'));
      if (apk) return apk.browser_download_url;
    }
    return null;
  };
  document.querySelectorAll('[data-apk]').forEach((link) => {
    const label = link.textContent;
    link.addEventListener('click', async (event) => {
      if (event.ctrlKey || event.metaKey || event.shiftKey || event.button) return;
      event.preventDefault();
      if (link.getAttribute('aria-busy')) return;
      link.setAttribute('aria-busy', 'true');
      link.textContent = link.dataset.busy;
      const url = await latestApk().catch(() => null);
      link.textContent = label;
      link.removeAttribute('aria-busy');
      location.href = url ?? link.href;
    });
  });
})();

// Les disques de l'accueil sautent l'un après l'autre, une fois au chargement puis à chaque clic sur le décor. Le film
// commence et finit sur l'image fixe : s'il n'arrive pas, rien ne manque.
const calm = matchMedia('(prefers-reduced-motion: reduce)').matches, saving = navigator.connection?.saveData;
(() => {
  const scene = document.querySelector('[data-wave]');
  if (!scene || calm || saving) return;
  const wave = Object.assign(document.createElement('video'), { muted: true, playsInline: true, preload: 'auto', className: 'wave', disableRemotePlayback: true });
  wave.setAttribute('aria-hidden', 'true');
  wave.tabIndex = -1;
  wave.src = scene.dataset.wave.replace('{}', matchMedia('(min-width: 1000px)').matches ? 'large' : 'carre');
  const jump = () => { if (!wave.paused && !wave.ended) return; wave.currentTime = 0; wave.play().then(() => wave.classList.add('on'), () => {}); };
  wave.addEventListener('ended', () => wave.classList.remove('on'));
  wave.addEventListener('canplaythrough', () => setTimeout(jump, 350), { once: true });
  scene.addEventListener('click', jump);
  addEventListener('load', () => scene.append(wave));
})();

// La vidéo se lance sans le son quand elle arrive à l'écran, sauf si le système demande moins d'animations ou d'économiser
// les données. Un bouton la reprend du début avec le son, et chaque scène s'ouvre d'un clic.
(() => {
  const video = document.querySelector('.film video'), sound = document.querySelector('.sound');
  const scenes = [...document.querySelectorAll('.scenes a')];
  if (!video) return;
  let auto = !calm && !saving; // vrai tant que personne n'a touché à la vidéo
  const play = () => video.play().catch(() => {});
  if (auto) new IntersectionObserver(([entry], observer) => {
    if (!auto) return observer.disconnect();
    if (!entry.isIntersecting) return video.pause();
    video.muted = true;
    sound.hidden = false;
    play();
  }, { threshold: .45 }).observe(video);
  const taken = () => { auto = false; sound.hidden = true; };
  sound.addEventListener('click', () => { taken(); video.muted = false; video.currentTime = 0; play(); video.focus({ preventScroll: true }); });
  video.addEventListener('volumechange', () => { if (!video.muted) taken(); });
  video.addEventListener('pointerdown', () => { auto = false; });
  video.addEventListener('keydown', () => { auto = false; });
  scenes.forEach((link) => link.addEventListener('click', (event) => {
    if (event.ctrlKey || event.metaKey || event.shiftKey || event.button) return;
    event.preventDefault();
    auto = false;
    video.currentTime = Number(link.dataset.at) + .01;
    play();
    const box = video.getBoundingClientRect();
    if (box.top < 0 || box.bottom > innerHeight) video.scrollIntoView({ block: 'center' });
  }));
  video.addEventListener('timeupdate', () => {
    const now = scenes.findLast((link) => Number(link.dataset.at) <= video.currentTime);
    scenes.forEach((link) => link === now ? link.setAttribute('aria-current', 'true') : link.removeAttribute('aria-current'));
  });
})();

// Le calcul de la performance (Epley, comme dans l'app) : sans JavaScript, la page montre l'exemple 75 kg × 9.
(() => {
  const line = document.querySelector('[data-sum]');
  if (!line) return;
  const words = JSON.parse(line.dataset.sum), verdict = document.querySelector('.verdict'), result = document.querySelector('.total b');
  const field = (term, label, min, max, step) => {
    const input = Object.assign(document.createElement('input'), { type: 'number', min, max, step: 'any', value: term.querySelector('b').textContent, inputMode: step % 1 ? 'decimal' : 'numeric' });
    input.setAttribute('aria-label', label);
    term.querySelector('b').replaceWith(input);
    const steps = Object.assign(document.createElement('span'), { className: 'steps' });
    for (const [sign, word, by] of [['−', words.less, -step], ['+', words.more, step]]) {
      const button = Object.assign(document.createElement('button'), { type: 'button', textContent: sign });
      button.setAttribute('aria-label', `${label} : ${word.toLowerCase()}`);
      button.addEventListener('click', () => { input.value = Math.min(max, Math.max(min, (Number(input.value) || 0) + by)); update(); });
      steps.append(button);
    }
    term.append(steps);
    input.addEventListener('input', update);
    input.addEventListener('focus', () => input.select());
    input.addEventListener('blur', () => { input.value = Math.min(max, Math.max(min, Number(input.value) || min)); update(); });
    return input;
  };
  const update = () => {
    for (const input of [weight, reps]) input.style.width = `${Math.max(1, input.value.replace('.', '').length) + (input.value.includes('.') ? .5 : 0)}ch`;
    const kilos = Number(weight.value) || 0, count = Math.max(1, Math.round(Number(reps.value) || 1));
    const value = Math.round((count === 1 ? kilos : kilos * (1 + count / 30)) * 10) / 10;
    result.textContent = value.toLocaleString(words.lang, { maximumFractionDigits: 1 });
    verdict.textContent = value > 97.5 ? words.record : words.best;
    verdict.classList.toggle('record', value > 97.5);
  };
  const weight = field(line.querySelector('[data-weight]'), words.weight, 1, 500, 2.5);
  const reps = field(line.querySelector('[data-reps]'), words.reps, 1, 30, 1);
  update();
})();
