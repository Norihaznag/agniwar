import {test} from 'node:test';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import {guides} from '../apps/web/scripts/guides.mjs';

test('generated guides contain the maintained editorial source', async () => {
  assert.equal(guides.length, 8);
  for (const [slug, title, body] of guides) {
    const html = await readFile(`apps/web/public/guides/${slug}/index.html`, 'utf8');
    assert.ok(html.includes(`<h1>${title}</h1>`), `${slug}: missing title`);
    assert.ok(html.includes(body), `${slug}: run node apps/web/scripts/site.mjs`);
    assert.match(html, /rel="canonical"/);
    assert.match(html, /href="\/guides\/"/);
  }
});

test('homepage provides a helpful fallback and honest limits', async () => {
  const html = await readFile('apps/web/index.html', 'utf8');
  const app = await readFile('apps/web/src/app/main.ts', 'utf8');
  assert.match(html, /transfer interface requires JavaScript/);
  assert.match(html, /href="\/guides\/"/);
  assert.match(app, /Physical-device and mobile-browser compatibility have not been fully verified/);
  assert.match(app, /Interrupted transfers cannot resume/);
});

// Default review builds must not accidentally place ads inside the transfer UI.
test('review build has no ad requests by default', async () => {
  if (process.env.PUBLIC_ENABLE_ADS === 'true') return;
  const home = await readFile('apps/web/index.html', 'utf8');
  const app = await readFile('apps/web/src/app/main.ts', 'utf8');
  const guide = await readFile('apps/web/public/guides/iphone-to-pc/index.html', 'utf8');
  for (const content of [home, app, guide]) assert.doesNotMatch(content, /pagead\/js\/adsbygoogle\.js|class="adsbygoogle"/);
});
