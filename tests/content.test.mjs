import {test} from 'node:test';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import {execFileSync} from 'node:child_process';
import {guides} from '../apps/web/scripts/guides.mjs';

// Keep generated public guide pages in sync during a plain `npm test` run.
execFileSync(process.execPath, ['apps/web/scripts/site.mjs']);

test('generated guides contain the maintained editorial source', async () => {
  assert.equal(guides.length, 12);
  for (const [slug, title, body] of guides) {
    const html = await readFile(`apps/web/public/guides/${slug}/index.html`, 'utf8');
    assert.ok(html.includes(`<h1>${title}</h1>`), `${slug}: missing title`);
    assert.ok(html.includes(body), `${slug}: run node apps/web/scripts/site.mjs`);
    assert.match(html, /rel="canonical"/);
    assert.match(html, /name="description"/);
    assert.match(html, /application\/ld\+json/);
    assert.match(html, /href="\/guides\/"/);
  }
});

test('homepage provides a helpful fallback and honest limits', async () => {
  const html = await readFile('apps/web/index.html', 'utf8');
  const app = await readFile('apps/web/src/app/main.ts', 'utf8');
  assert.match(html, /transfer interface requires JavaScript/);
  assert.match(html, /href="\/guides\/"/);
  assert.match(app, /WebRTC tries a direct local-network route/);
  assert.match(app, /Interrupted transfers cannot resume/);
});

// AdSense may load for publisher verification, but an ad unit is optional and
// the interactive transfer interface must never contain an in-page placement.
test('AdSense placements stay out of the transfer app and optional guide slots', async () => {
  const app = await readFile('apps/web/src/app/main.ts', 'utf8');
  const guide = await readFile('apps/web/public/guides/how-agniwar-works/index.html', 'utf8');
  assert.doesNotMatch(app, /pagead\/js\/adsbygoogle\.js|class="adsbygoogle"/);
  if (!process.env.PUBLIC_ADSENSE_SLOT) assert.doesNotMatch(guide, /class="adsbygoogle"/);
});

test('transfer UI supports one-time pairing and reports the selected network route', async () => {
  const app = await readFile('apps/web/src/app/main.ts', 'utf8');
  const discovery = await readFile('apps/web/src/discovery/client.ts', 'utf8');
  const engine = await readFile('apps/web/src/transfer/engine.ts', 'utf8');
  assert.match(app, /pair-join-form/);
  assert.match(app, /createPairCode/);
  assert.match(app, /route-mode/);
  assert.match(discovery, /pair-peer/);
  assert.match(engine, /Direct local-network connection/);
  assert.match(engine, /iceTransportPolicy:'all'/);
});
