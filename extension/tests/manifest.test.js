// extension/tests/manifest.test.js
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const manifest = require('../manifest.json');

test('manifest declares the v2 permissions and loopback server hosts', () => {
  assert.equal(manifest.manifest_version, 3);
  assert.equal(manifest.version, '2.0.0');
  assert.deepEqual(manifest.permissions, ['storage', 'tabs', 'cookies', 'alarms']);
  assert.deepEqual(manifest.host_permissions, [
    'https://music.youtube.com/*',
    'https://*.youtube.com/*',
    'http://127.0.0.1/*',
    'http://localhost/*',
  ]);
  assert.equal(manifest.minimum_chrome_version, '116');
  assert.equal(manifest.background.service_worker, 'background.js');
  assert.equal(manifest.background.type, undefined);
});

test('manifest loads commands helper before the content script', () => {
  assert.deepEqual(manifest.content_scripts[0].js, ['lib/commands.js', 'content.js']);
  assert.deepEqual(manifest.content_scripts[0].matches, ['https://music.youtube.com/*']);
  assert.equal(manifest.content_scripts[0].run_at, 'document_idle');
});

test('legacy MQTT client is gone', () => {
  assert.equal(fs.existsSync(path.join(__dirname, '..', 'lib', 'paho-mqtt.js')), false);
  const sw = fs.readFileSync(path.join(__dirname, '..', 'background.js'), 'utf8');
  assert.equal(/paho|mqtt|broker\./i.test(sw), false);
});
