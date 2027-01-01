// The deployable site: what scripts/build-site.cjs assembles in site/ from
// the last build runs, and lacks nothing it refers to. The other tests run
// on public/, where a file the script forgets is still there.
const { describe, it, before, after } = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const { execFileSync } = require('node:child_process');
const { start, freshPage } = require('./helpers.cjs');

const root = path.join(__dirname, '..', '..');
const site = path.join(root, 'site');

describe('the assembled site', () => {
  let env;
  before(async () => {
    execFileSync(process.execPath, [path.join(root, 'scripts', 'build-site.cjs'), 'abcdef0123'], { cwd: root });
    env = await start(site);
  });
  after(() => env?.close());

  it('has every file index.html refers to', () => {
    const html = fs.readFileSync(path.join(site, 'index.html'), 'utf8');
    const files = [...html.matchAll(/(?:href|src)="([^"]+)"/g)].map(m => m[1]).filter(f => !/^https?:/.test(f));
    for (const kind of [/^js\/main\./, /^css\/style\./, /^logo\/icon\.svg$/]) {
      assert.ok(files.some(f => kind.test(f)), String(kind));
    }
    for (const file of files) assert.ok(fs.existsSync(path.join(site, file)), file);
  });

  it('has the logo and the icon, with their licence', () => {
    const logo = folder => fs.readdirSync(path.join(folder, 'logo')).filter(f => !f.startsWith('.')).sort();
    assert.ok(logo(site).includes('LICENSE.md'));
    assert.deepEqual(logo(site), logo(path.join(root, 'public')));
  });

  it('runs, and the footer says which version it is', async () => {
    const page = await freshPage(env);
    assert.match(await page.locator('.site-footer .version').innerText(), /^Version abcdef0 \(/);
    assert.deepEqual(page.errors, []);
  });

  it('shows the logo in the navigation bar, on a wide screen and on a phone', async () => {
    const page = await freshPage(env);
    for (const [width, file] of [[1100, 'lockup-nav-dark.svg'], [390, 'wheel-dark.svg']]) {
      await page.setViewportSize({ width, height: 800 });
      // naturalWidth is 0 for an image that didn't load.
      await page.waitForFunction(f => {
        const img = document.querySelector('.brand img');
        return img.currentSrc.endsWith(f) && img.complete && img.naturalWidth > 0;
      }, file, { timeout: 5000 });
    }
  });
});
