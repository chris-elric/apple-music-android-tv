#!/usr/bin/env node
// The interface's scripts as they go into the APK (Makefile → build/res/raw):
//  - every .js minified with esbuild (whitespace, comments and local names; same syntax, names of functions kept),
//    so the TV has less to read and parse at every start;
//  - tv_i18n.js split into i18n_langs.json and one i18n_<code>.json per language: the app gives the page only
//    English, the chosen language and the system's (MainActivity / Scripts.kt), the rest on demand.
// Without esbuild (ESBUILD unset and not installed) the scripts are copied as they are; the split still happens.
//
//   node tools/build-js.mjs <res/raw> <out/raw>
import fs from 'node:fs';
import path from 'node:path';
import vm from 'node:vm';
import { createRequire } from 'node:module';

const [src, out] = process.argv.slice(2);
if (!src || !out) {
  console.error('usage: build-js.mjs <res/raw> <out/raw>');
  process.exit(2);
}

function loadEsbuild() {
  const require = createRequire(import.meta.url);
  for (const where of [process.env.ESBUILD, 'esbuild', '/opt/npm-tools/node_modules/esbuild'].filter(Boolean)) {
    try { return require(where); } catch (e) { /* next */ }
  }
  return null;
}
const esbuild = loadEsbuild();
if (!esbuild) console.warn('build-js: esbuild not found, scripts are copied unminified');

fs.mkdirSync(out, { recursive: true });
let before = 0, after = 0;

for (const name of fs.readdirSync(src)) {
  const from = path.join(src, name);
  if (!name.endsWith('.js')) { fs.copyFileSync(from, path.join(out, name)); continue; }
  const code = fs.readFileSync(from, 'utf8');
  before += Buffer.byteLength(code);

  if (name === 'tv_i18n.js') {
    const sandbox = { window: {} };
    vm.runInNewContext(code, sandbox, { filename: name });
    const all = sandbox.window.__amtvI18n;
    if (!all || !Array.isArray(all.LANGS)) throw new Error('tv_i18n.js: no __amtvI18n.LANGS');
    const write = (file, value) => {
      const text = JSON.stringify(value);
      fs.writeFileSync(path.join(out, file), text);
      after += Buffer.byteLength(text);
    };
    write('i18n_langs.json', all.LANGS);
    for (const [code] of all.LANGS) if (all[code]) write('i18n_' + code + '.json', all[code]);
    continue;
  }

  let min = code;
  if (esbuild) {
    min = esbuild.transformSync(code, {
      loader: 'js', minify: true, keepNames: true, charset: 'utf8', legalComments: 'none', sourcefile: name,
    }).code;
  }
  fs.writeFileSync(path.join(out, name), min);
  after += Buffer.byteLength(min);
}
console.log(`build-js: ${(before / 1024).toFixed(0)} KB of scripts → ${(after / 1024).toFixed(0)} KB${esbuild ? ' (minified)' : ''}`);
