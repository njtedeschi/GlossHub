// Breaks the source on purpose, in ways given in lists of breakages, and
// reports which breakages the unit tests catch: a measure of what the tests
// check, where coverage only says what they run. See docs/development.md
// (section 3, Breakages).
//
//   npm run breakages -- LIST.cjs [more lists…]
//       [--only name,name] [--compare <git ref>]
//
// A list is a module exporting { file, breakages: [{ name, find, replace }] }.
// Each breakage replaces `find`, which must occur exactly once in `file`,
// with `replace`; one that doesn't is reported as not applying (after a
// change to the code, rewrite it). With --compare, each breakage is also
// run against the unit tests as they were at that git ref (before a test
// change, say). Everything runs in temporary copies of the repository, so
// the working tree is never changed, and the tests are first run unbroken,
// since a breakage in tests that already fail proves nothing.
//
// Exits 1 if a breakage was missed, didn't apply or didn't compile.

'use strict';
const fs = require('fs');
const os = require('os');
const path = require('path');
const { spawn, spawnSync } = require('child_process');

const repo = path.resolve(__dirname, '..');
// Not needed by the unit tests, and large.
const skip = new Set(['.git', 'node_modules', 'target', 'coverage', 'site', 'public', '.cpcache']);

function usage(msg) {
  if (msg) console.error(msg);
  console.error('usage: npm run breakages -- LIST.cjs … [--only name,…] [--compare REF]');
  process.exit(2);
}

// --- Arguments

const args = process.argv.slice(2);
const lists = [];
let only = null;
let compare = null;
for (let i = 0; i < args.length; i++) {
  if (args[i] === '--only') only = new Set((args[++i] || usage('--only needs names')).split(','));
  else if (args[i] === '--compare') compare = args[++i] || usage('--compare needs a git ref');
  else if (args[i].startsWith('--')) usage(`unknown option ${args[i]}`);
  else lists.push(args[i]);
}
if (!lists.length) usage();

const jobs = [];
for (const l of lists) {
  const { file, breakages } = require(path.resolve(l));
  if (!file || !Array.isArray(breakages)) usage(`${l}: expected { file, breakages: [...] }`);
  for (const b of breakages) {
    if (!only || only.has(b.name)) jobs.push({ list: path.basename(l, '.cjs'), file, ...b });
  }
}
if (only) {
  const found = new Set(jobs.map((j) => j.name));
  const unknown = [...only].filter((n) => !found.has(n));
  if (unknown.length) usage(`no breakage named ${unknown.join(', ')}`);
}

// --- Copies of the repository

let commit = null;
if (compare) {
  const r = spawnSync('git', ['rev-parse', '--verify', '--quiet', `${compare}^{commit}`], { cwd: repo, encoding: 'utf8' });
  if (r.status !== 0) usage(`not a commit: ${compare}`);
  commit = r.stdout.trim();
}

const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'glosshub-breakages-'));
const cleanUp = () => fs.rmSync(tmp, { recursive: true, force: true });
process.on('exit', cleanUp);
for (const sig of ['SIGINT', 'SIGTERM']) process.on(sig, () => process.exit(130));

function copyRepo(name) {
  const dir = path.join(tmp, name);
  fs.cpSync(repo, dir, { recursive: true, filter: (src) => !skip.has(path.relative(repo, src).split(path.sep)[0]) });
  return dir;
}

const copies = [{ label: 'now', dir: copyRepo('now') }];
if (commit) {
  const dir = copyRepo('then');
  fs.rmSync(path.join(dir, 'test'), { recursive: true, force: true });
  const archive = spawnSync('git', ['archive', commit, 'test'], { cwd: repo, maxBuffer: 1 << 30 });
  const untar = spawnSync('tar', ['-x', '-C', dir], { input: archive.stdout });
  if (archive.status !== 0 || untar.status !== 0) usage(`couldn't take the tests from ${compare}`);
  copies.unshift({ label: compare, dir });
}

// --- Running the unit tests

function run(cmd, cmdArgs, cwd) {
  return new Promise((resolve) => {
    const p = spawn(cmd, cmdArgs, { cwd, stdio: ['ignore', 'pipe', 'pipe'] });
    let out = '';
    p.stdout.on('data', (d) => (out += d));
    p.stderr.on('data', (d) => (out += d));
    p.on('close', (code) => resolve({ code, out }));
  });
}

// What `npm run test:unit` does: {failures, errors}, or null if it didn't
// compile or run.
async function unitTests(dir) {
  fs.rmSync(path.join(dir, 'target', 'test'), { recursive: true, force: true });
  const build = await run('clojure', ['-M:test'], dir);
  if (build.code !== 0) return null;
  const { out } = await run('node', [path.join('target', 'test', 'test.js')], dir);
  const m = out.match(/(\d+) failures, (\d+) errors/);
  return m ? { failures: +m[1], errors: +m[2] } : null;
}

const show = (r) => (r === null ? "didn't compile" : r.failures + r.errors ? `caught (${r.failures} failures, ${r.errors} errors)` : 'MISSED');

// Applies breakage `job` in `dir`, runs the tests, and puts the file back.
async function tryBreakage(dir, job) {
  const file = path.join(dir, job.file);
  const original = fs.readFileSync(file, 'utf8');
  const n = original.split(job.find).length - 1;
  if (n !== 1) return { applies: false, n };
  fs.writeFileSync(file, original.replace(job.find, () => job.replace));
  try {
    return { applies: true, result: await unitTests(dir) };
  } finally {
    fs.writeFileSync(file, original);
  }
}

// --- Main

(async () => {
  console.log(`${jobs.length} breakages; the unit tests run at most ${jobs.length + 1} times${commit ? ', in two copies at once' : ''}.`);
  const base = await Promise.all(copies.map((c) => unitTests(c.dir)));
  copies.forEach((c, i) => {
    const r = base[i];
    if (!r || r.failures + r.errors) {
      console.error(`The unit tests (${c.label}) don't pass unbroken: ${r ? show(r) : "they didn't compile"}. Fix that first.`);
      process.exit(1);
    }
  });

  const tally = { missed: 0, 'not applying': 0, "didn't compile": 0 };
  for (const job of jobs) {
    const rs = await Promise.all(copies.map((c) => tryBreakage(c.dir, job)));
    const line = `${job.list}/${job.name}: `;
    if (!rs[0].applies) {
      tally['not applying']++;
      console.log(`${line}doesn't apply: found ${rs[0].n} times in ${job.file}`);
      continue;
    }
    const now = rs[rs.length - 1].result;
    if (now === null) tally["didn't compile"]++;
    else if (!(now.failures + now.errors)) tally.missed++;
    console.log(line + rs.map((r, i) => (copies.length > 1 ? `${copies[i].label}: ` : '') + show(r.result)).join(' | '));
  }
  const bad = Object.values(tally).reduce((a, b) => a + b, 0);
  const parts = Object.entries(tally).filter(([, n]) => n).map(([k, n]) => `${n} ${k}`);
  console.log(bad ? `${jobs.length - bad} of ${jobs.length} caught; ${parts.join(', ')}.` : `All ${jobs.length} caught.`);
  process.exit(bad ? 1 : 0);
})();
