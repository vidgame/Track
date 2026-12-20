import { createHash } from "node:crypto";
import { readFileSync } from "node:fs";
import { defineConfig, loadEnv, type Plugin } from "vite";
import { resolveCloudConfig } from "./src/cloud/config.ts";

/**
 * Content-Security-Policy as a <meta> tag (static hosts such as GitHub Pages cannot send headers), as in LETEC+ web.
 * Scripts: this site's files and the inline script of index.html (by hash). Network: this site only, plus Google
 * sign-in and Firestore when a Firebase configuration is built in.
 */
function contentSecurityPolicy(firebaseConfig: string | undefined, emulator: string | undefined): Plugin {
  const cloud = resolveCloudConfig(firebaseConfig);
  // Local emulators (tests only): Firestore and Authentication ports of ../firebase.json.
  const local = cloud && emulator ? ` http://${emulator}:8088 http://${emulator}:9098` : "";
  return {
    name: "track-csp",
    apply: "build",
    transformIndexHtml: {
      order: "post",
      handler(html) {
        const hashes = [...html.matchAll(/<script>([\s\S]*?)<\/script>/g)]
          .map(([, code]) => `'sha256-${createHash("sha256").update(code.replace(/\r\n?/g, "\n")).digest("base64")}'`);
        const policy = [
          "default-src 'self'",
          // apis.google.com: the Google sign-in window of Firebase Authentication.
          `script-src 'self' ${hashes.join(" ")}${cloud ? " https://apis.google.com" : ""}`,
          "style-src 'self' 'unsafe-inline'",
          `connect-src 'self'${cloud ? " https://firestore.googleapis.com https://identitytoolkit.googleapis.com https://securetoken.googleapis.com https://apis.google.com https://track-44dc4.web.app" : ""}${local}`,
          // 'self': on the project's Firebase Hosting domain, the sign-in helper is served by the site itself.
          `frame-src ${cloud ? `'self' https://${cloud.authDomain} https://apis.google.com${local}` : "'none'"}`,
          // lh3.googleusercontent.com: the photo of the Google account, shown in the profile.
          `img-src 'self' data: blob:${cloud ? " https://lh3.googleusercontent.com" : ""}`,
          "font-src 'self'",
          "object-src 'none'",
          "base-uri 'self'",
          "form-action 'none'",
        ].join("; ");
        const charset = '<meta charset="utf-8">';
        if (!html.includes(charset)) throw new Error("index.html: the CSP goes right after the charset tag");
        return html.replace(charset, `${charset}\n  <meta http-equiv="Content-Security-Policy" content="${policy}">`);
      },
    },
  };
}

const { version } = JSON.parse(readFileSync(new URL("./package.json", import.meta.url), "utf8"));

// Relative base: the same build works at the root of a domain or under /Track/ on GitHub Pages.
export default defineConfig(({ mode }) => ({
  base: "./",
  define: { __APP_VERSION__: JSON.stringify(version) },
  plugins: [(() => {
    const env = loadEnv(mode, process.cwd(), "VITE_");
    return contentSecurityPolicy(env.VITE_TRACK_FIREBASE_CONFIG, env.VITE_TRACK_FIREBASE_EMULATOR);
  })()],
  build: { target: "es2022" },
}));
