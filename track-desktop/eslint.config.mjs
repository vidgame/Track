import js from '@eslint/js';
import security from 'eslint-plugin-security';
import globals from 'globals';

export default [
  { ignores: ['node_modules/', 'release/', 'dist/', 'auth/auth.bundle.js'] },
  js.configs.recommended,
  security.configs.recommended,
  {
    files: ['electron/**/*.cjs'],
    languageOptions: { sourceType: 'commonjs', globals: { ...globals.node } },
  },
  {
    files: ['src/**/*.mjs', 'auth/**/*.js'],
    languageOptions: { sourceType: 'module', globals: { ...globals.browser } },
  },
  {
    files: ['tests/**/*.mjs', 'eslint.config.mjs'],
    languageOptions: { sourceType: 'module', globals: { ...globals.node } },
  },
  {
    rules: {
      // Les blocs catch vides sont volontaires (lecture facultative d'un fichier, d'un jeton…).
      'no-empty': ['error', { allowEmptyCatch: true }],
      'no-unused-vars': ['error', { ignoreRestSiblings: true }],
      // Faux positifs sur tout accès obj[clé] ; les clés viennent de tableaux internes, pas de l'utilisateur.
      'security/detect-object-injection': 'off',
    },
  },
  {
    // Chemins construits à partir du profil (app.getPath), d'un dialogue natif ou des fixtures de test.
    files: ['electron/**/*.cjs', 'tests/**/*.mjs'],
    rules: {
      'security/detect-non-literal-fs-filename': 'off',
      'security/detect-non-literal-require': 'off',
    },
  },
];
