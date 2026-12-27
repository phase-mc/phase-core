// Writes latest.json, the file the launcher reads to learn about a new release:
//   node scripts/update-manifest.mjs <version> <installer> <latest.json>
// With TAURI_SIGNING_PRIVATE_KEY in the environment the installer is signed too, and the launcher can install it
// by itself. Without the key the launcher only shows the release and opens its page.
import { spawnSync } from 'node:child_process';
import { createHash } from 'node:crypto';
import { existsSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { basename, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const [version, installer, target] = process.argv.slice(2);
if (!/^\d+\.\d+\.\d+$/.test(version ?? '') || !installer || !target) {
  console.error('usage: node scripts/update-manifest.mjs <version> <installer> <latest.json>');
  process.exit(1);
}
const path = resolve(installer);
const file = basename(path);
if (file !== `Phase.Core_${version}_x64-setup.exe`) {
  console.error(`${file} is not the installer of ${version}`);
  process.exit(1);
}
const manifest = { version, file, sha256: createHash('sha256').update(readFileSync(path)).digest('hex') };

if (process.env.TAURI_SIGNING_PRIVATE_KEY) {
  const cli = fileURLToPath(new URL('../node_modules/@tauri-apps/cli/tauri.js', import.meta.url));
  const sig = `${path}.sig`;
  rmSync(sig, { force: true });
  // The version is inside the signature, so an old signed installer cannot pass as a new one.
  const run = spawnSync(process.execPath, [cli, 'signer', 'sign', '--app-version', version, path], {
    env: { ...process.env, TAURI_SIGNING_PRIVATE_KEY_PASSWORD: process.env.TAURI_SIGNING_PRIVATE_KEY_PASSWORD ?? '' },
    stdio: ['ignore', 'ignore', 'inherit'],
    timeout: 60_000,
  });
  if (run.status !== 0 || !existsSync(sig)) {
    console.error('the installer was not signed');
    process.exit(1);
  }
  manifest.signature = readFileSync(sig, 'utf8').trim();
  rmSync(sig);
}
writeFileSync(target, JSON.stringify(manifest, null, 2) + '\n');
console.log(`${target}: ${version}, ${manifest.signature ? 'signed' : 'not signed'}`);
