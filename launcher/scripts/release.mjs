// Builds the Windows installer with the Phase Core mod inside: `npm run release`.
//
// The mod has to be built first (mod/: gradlew build). Its jars for the version in mod/gradle.properties, one per
// Minecraft version (phase-core-X.jar, phase-core-X-mc1.21.11.jar), are copied to src-tauri/bundled/ and listed as
// bundle resources, so the installer puts them next to the launcher's .exe, where the release build looks for them
// (core.rs, local_mod_dir) and picks one by the game version in fabric.mod.json. The resources live in a config made here rather than in tauri.conf.json, so `cargo check` and `tauri dev` need no built mod.
import { spawnSync } from 'node:child_process';
import { copyFileSync, existsSync, mkdirSync, readdirSync, readFileSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';

const launcher = fileURLToPath(new URL('..', import.meta.url));
const mod = join(launcher, '..', 'mod');

const version = /^mod_version=(.+)$/m.exec(readFileSync(join(mod, 'gradle.properties'), 'utf8'))?.[1].trim();
if (!version) {
  console.error('mod_version не найден в mod/gradle.properties');
  process.exit(1);
}
const name = `phase-core-${version}.jar`;
const libs = join(mod, 'build', 'libs');
if (!existsSync(join(libs, name))) {
  console.error(`${name} не найден: сначала соберите мод (cd mod, затем .\\gradlew.bat build)`);
  process.exit(1);
}

const others = readdirSync(libs).filter((f) => f.startsWith(`phase-core-${version}-mc`) && f.endsWith('.jar'));
const names = [name, ...others];

const bundled = join(launcher, 'src-tauri', 'bundled');
mkdirSync(bundled, { recursive: true });
for (const n of names) copyFileSync(join(libs, n), join(bundled, n));
// Resource paths are relative to src-tauri/; the installer ships only NSIS.
writeFileSync(
  join(bundled, 'tauri.release.json'),
  JSON.stringify({ bundle: { targets: ['nsis'], resources: Object.fromEntries(names.map((n) => [`bundled/${n}`, n])) } }, null, 2) + '\n',
);
console.log(`Внутри установщика: ${names.join(', ')}`);

const run = spawnSync('npx', ['tauri', 'build', '--config', 'src-tauri/bundled/tauri.release.json'], {
  cwd: launcher,
  stdio: 'inherit',
  shell: process.platform === 'win32',
});
process.exit(run.status ?? 1);
