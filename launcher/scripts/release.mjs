// Builds the Windows installer with the Phase Core mod inside: `npm run release`.
//
// The mod has to be built first (mod/: gradlew build). Its jar for the version in mod/gradle.properties is
// copied to src-tauri/bundled/ and listed as a bundle resource, so the installer puts it next to the
// launcher's .exe, where the release build looks for it (core.rs, local_mod_dir). The resource lives in a
// config made here rather than in tauri.conf.json, so `cargo check` and `tauri dev` need no built mod.
import { spawnSync } from 'node:child_process';
import { copyFileSync, existsSync, mkdirSync, readFileSync, writeFileSync } from 'node:fs';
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
const jar = join(mod, 'build', 'libs', name);
if (!existsSync(jar)) {
  console.error(`${name} не найден: сначала соберите мод (cd mod, затем .\\gradlew.bat build)`);
  process.exit(1);
}

const bundled = join(launcher, 'src-tauri', 'bundled');
mkdirSync(bundled, { recursive: true });
copyFileSync(jar, join(bundled, name));
// Resource paths are relative to src-tauri/; the installer ships only NSIS.
writeFileSync(
  join(bundled, 'tauri.release.json'),
  JSON.stringify({ bundle: { targets: ['nsis'], resources: { [`bundled/${name}`]: name } } }, null, 2) + '\n',
);
console.log(`Мод ${name} будет внутри установщика`);

const run = spawnSync('npx', ['tauri', 'build', '--config', 'src-tauri/bundled/tauri.release.json'], {
  cwd: launcher,
  stdio: 'inherit',
  shell: process.platform === 'win32',
});
process.exit(run.status ?? 1);
