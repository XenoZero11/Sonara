# Extension Rewrite Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Replace the MQTT Chrome extension with a WebSocket client of the local server (`role=extension`), add the server's `GET /api/pairing` route, and make the popup pair the Android app with a QR of the LAN server URL.

**Architecture:** The service worker (`extension/background.js`) dials `ws://127.0.0.1:8765/ws/control?role=extension&roomId=…`, pushes `AUTH_HEADERS` from `chrome.cookies`, translates the content script's flat state with `lib/translator.js` into the contract's `STATE_UPDATE { track, playback, feedback }`, and forwards `COMMAND` envelopes over the `ytm-remote-cs` port to `extension/content.js`. The content script drives the YouTube Music DOM and navigates for `play_track` / `play_playlist` / `play_radio` via `lib/commands.js`. Pure helpers are classic scripts (IIFE + `globalThis.Ytm*` + `module.exports` tail): `importScripts` in the SW, `require()` in `node --test`. The server adds one unauthenticated route, `server/src/routes/pairing.ts`.

**Tech Stack:** Chrome MV3 (Chrome 116+), classic service worker + `importScripts`, Node v26 built-in `node:test` + `node:assert/strict`, Express 4 + TypeScript + jest 29 + supertest.

**Spec:** `docs/superpowers/specs/2026-12-17-extension-rewrite-design.md`

## Global Constraints

- Manifest V3, `minimum_chrome_version: "116"`, `background.service_worker: "background.js"` (classic script, no `"type": "module"`).
- `permissions`: `["storage", "tabs", "cookies", "alarms"]`; `host_permissions`: `["https://music.youtube.com/*", "https://*.youtube.com/*", "http://127.0.0.1/*", "http://localhost/*"]`; `version`: `"2.0.0"`; description `"Control desktop YouTube Music from the YT Music Remote app on your local network"`.
- Extension WebSocket URL: `ws://127.0.0.1:8765/ws/control?role=extension&roomId=<roomId>`; room id stays `ytm_` + 6 chars from `abcdefghjkmnpqrstuvwxyz23456789`, stored under `chrome.storage.local` key `roomId` and never regenerated once written; `serverUrl` key defaults to `http://127.0.0.1:8765`.
- Server→extension envelope is `{ "type": "COMMAND", "command": "...", "payload": {…} }` — `command` is top-level. Extension→server types used: `AUTH_HEADERS { headers }` and `STATE_UPDATE { track, playback, feedback }`. `queue` is omitted from `STATE_UPDATE`.
- QR payload: `http://<lan-ip>:8765/#room=<roomId>`; popup reads it from `GET /api/pairing` → `{ "serverUrls": ["http://192.168.x.x:8765", …] }`.
- Server route is unauthenticated (no cookies, no Python) and does not change `extension-handler.ts`, `control-server.ts`, `message-types.ts`, `config.ts` or the WS protocol.
- No new extension dependencies, no extension build step. `extension/lib/paho-mqtt.js` is deleted; `extension/lib/qrcode.min.js` stays.
- No invented YouTube Music queue selectors; no queue reporting in this increment.
- PowerShell has no `&&`; use `;`. Extension tests run with `node --test` from `extension/`; server tests use jest 29 from `server/`.
- Do not push to `origin`.

## Review Focus

| Input / Condition | Expected behaviour | Test |
|---|---|---|
| Fresh YouTube Music tab with no track (`title: 'No track playing'`, `videoId: null`) | `translateState` emits `track: null`, a real `playback` and `feedback`, and no `queue` key | Task 2 `translator.test.js` |
| `duration` is `0`/`NaN` while loading; volume out of range or missing | `durationSeconds` key omitted; volume clamped to 0–1; missing volume → 1 | Task 2 `translator.test.js` |
| Chrome holds no youtube.com cookies | `buildCookieHeader([])` returns `''`, and the SW sends no `AUTH_HEADERS` (no `UNAUTHENTICATED` broadcast) | Task 2 `translator.test.js` + Task 4 SW step |
| `repeat` target equals current mode, or wraps (ONE→NONE is 1 click, NONE→ONE is 2) | `nextRepeatClicks` returns the exact 0–3 clicks; the cycle never overshoots | Task 3 `commands.test.js` |
| Navigation command with missing/empty id, or a non-navigation command | `commandToLocation` returns `null`; content script navigates nowhere | Task 3 `commands.test.js` |
| Local server not running when the SW starts, then started later | SW retries 1 s→30 s backoff; popup turns red "Server not reachable" with "Start the local server on this PC"; QR appears once the server answers | Task 7 manual probe |

---

## File Structure

```
extension/
├── package.json              # NEW  private, "test": "node --test tests/"
├── manifest.json             # MOD  v2.0.0, permissions, host_permissions, minimum_chrome_version, content script loads lib/commands.js
├── background.js             # REWRITE  WS client of local server (no MQTT)
├── content.js                # REWRITE  flat state with videoId, idempotent commands, no listener leak, no onMessage fallback
├── lib/
│   ├── translator.js         # NEW  translateState, buildCookieHeader, buildPairingUrl, wsUrlFor
│   ├── commands.js           # NEW  commandToLocation, nextRepeatClicks, repeatModeFromAria
│   ├── qrcode.min.js         # unchanged (popup)
│   └── paho-mqtt.js          # DELETED
├── popup/
│   ├── popup.html            # MOD  serverUrl line, ids qrWrapper/qrHint, loads ../lib/translator.js
│   └── popup.js              # REWRITE  QR from pairingUrls, wsConnected status, no WEB_APP_URL
└── tests/
    ├── translator.test.js    # NEW
    ├── commands.test.js      # NEW
    └── manifest.test.js      # NEW
server/
├── src/routes/pairing.ts     # NEW  GET /api/pairing
├── src/app.ts                # MOD  mount /api/pairing
└── tests/integration/pairing.test.ts  # NEW
```

**Worktree map** (repo root `D:\Agent\OpenCode\youtube remote\project\ytmusic-remote`):

- Task 1 — existing worktree `.worktrees/server-main`, branch `feature/server-api` (the TS server project lives there; `main` only has the legacy `server.js`).
- Tasks 2–6 — new worktree `.worktrees/extension-main`, branch `feature/extension-rewrite`, created from `main`: `git worktree add .worktrees/extension-main -b feature/extension-rewrite main`.
- Task 7 — verification, no commit. Merge order: `feature/server-api` → `main`, then `feature/extension-rewrite` → `main` (no overlapping files).

---

### Task 1: Server `GET /api/pairing`

**Files:**
- Create: `server/src/routes/pairing.ts`
- Modify: `server/src/app.ts` (lazy router require block, lines 64–68; mounts, lines 70–78)
- Test: `server/tests/integration/pairing.test.ts`

**Interfaces:**
- Consumes: `AppDeps` (`deps.config.port` only) from `../app`.
- Produces: `PairingReport { serverUrls: string[] }`; `createPairingRouter(deps: AppDeps, options?: { networkInterfaces?: () => NodeJS.Dict<os.NetworkInterfaceInfo[]> }): Router`; mounted at `/api/pairing`.

- [ ] **Step 1: Write the failing test**

```typescript
// server/tests/integration/pairing.test.ts
import express from 'express';
import type { NetworkInterfaceInfo } from 'os';
import request from 'supertest';
import type { AppDeps } from '../../src/app';
import { loadConfig } from '../../src/config';
import { createPairingRouter } from '../../src/routes/pairing';
import { makeHarness } from './helpers';

type Interfaces = NodeJS.Dict<NetworkInterfaceInfo[]>;

function iface(address: string, family: string | number, internal: boolean): NetworkInterfaceInfo {
  return {
    address,
    netmask: '255.255.255.0',
    family: family as NetworkInterfaceInfo['family'],
    mac: '00:00:00:00:00:00',
    internal,
    cidr: `${address}/24`,
  };
}

function mount(interfaces: Interfaces, port = 8765) {
  const deps = { config: { ...loadConfig(), port } } as unknown as AppDeps;
  const app = express();
  app.use('/api/pairing', createPairingRouter(deps, { networkInterfaces: () => interfaces }));
  return app;
}

describe('GET /api/pairing', () => {
  test('lists external IPv4 addresses in interface order with the config port', async () => {
    const app = mount({
      lo: [iface('127.0.0.1', 'IPv4', true)],
      eth0: [iface('192.168.1.50', 'IPv4', false), iface('fe80::1', 'IPv6', false)],
      wlan0: [iface('10.0.0.7', 'IPv4', false), iface('192.168.1.50', 'IPv4', false)],
    });

    const res = await request(app).get('/api/pairing');

    expect(res.status).toBe(200);
    expect(res.body).toEqual({ serverUrls: ['http://192.168.1.50:8765', 'http://10.0.0.7:8765'] });
  });

  test('uses the configured port', async () => {
    const app = mount({ eth0: [iface('192.168.1.50', 'IPv4', false)] }, 9000);

    const res = await request(app).get('/api/pairing');

    expect(res.body).toEqual({ serverUrls: ['http://192.168.1.50:9000'] });
  });

  test('accepts the numeric family 4 from older Node typings', async () => {
    const app = mount({ eth0: [iface('172.16.0.5', 4, false)] });

    const res = await request(app).get('/api/pairing');

    expect(res.body.serverUrls).toEqual(['http://172.16.0.5:8765']);
  });

  test('returns an empty list when the machine has no LAN IPv4 address', async () => {
    const loopbackOnly = await request(mount({ lo: [iface('127.0.0.1', 'IPv4', true)] })).get('/api/pairing');
    const none = await request(mount({})).get('/api/pairing');

    expect(loopbackOnly.body).toEqual({ serverUrls: [] });
    expect(none.body).toEqual({ serverUrls: [] });
  });

  test('is mounted by the app and needs no cookies', async () => {
    const { app } = makeHarness({ cookies: null });

    const res = await request(app).get('/api/pairing');

    expect(res.status).toBe(200);
    expect(Array.isArray(res.body.serverUrls)).toBe(true);
    for (const url of res.body.serverUrls) {
      expect(url).toMatch(/^http:\/\/\d+\.\d+\.\d+\.\d+:\d+$/);
    }
  });
});
```

- [ ] **Step 2: Run the test and watch it fail**

Run (from `server/`): `npx jest tests/integration/pairing.test.ts --runInBand`
Expected: FAIL — `Cannot find module '../../src/routes/pairing'`.

- [ ] **Step 3: Implement `pairing.ts` and mount it**

`server/src/routes/pairing.ts`: `import { Router } from 'express'; import os from 'os'; import type { AppDeps } from '../app';`
Export `PairingReport { serverUrls: string[] }` and `createPairingRouter(deps: AppDeps, options: { networkInterfaces?: () => NodeJS.Dict<os.NetworkInterfaceInfo[]> } = {}): Router`.
The single `router.get('/', …)` handler: walk `Object.values((options.networkInterfaces ?? os.networkInterfaces)() ?? {})` in order, skip falsy lists, and for each address keep it only when `(address.family === 'IPv4' || (address.family as unknown) === 4) && !address.internal`; build `` `http://${address.address}:${deps.config.port}` ``; dedupe with a `Set` and return `res.status(200).json({ serverUrls })`. Do not call `requireCookies` or touch the Python bridge.

`server/src/app.ts`: add `const { createPairingRouter } = require('./routes/pairing') as typeof import('./routes/pairing');` next to the other lazy requires, and `app.use('/api/pairing', createPairingRouter(deps));` right after the `/api/health` mounts.

- [ ] **Step 4: Run the tests and typecheck**

Run (from `server/`): `npx jest tests/integration/pairing.test.ts --runInBand; npm test; npx tsc --noEmit`
Expected: pairing suite 5/5 pass; full suite green (18 suites, 161 tests); no TypeScript errors.

- [ ] **Step 5: Commit**

```powershell
git add server/src/routes/pairing.ts server/src/app.ts server/tests/integration/pairing.test.ts
git commit -m "feat(server): add unauthenticated GET /api/pairing for extension QR"
```

---

### Task 2: Pure translator helpers (`extension/lib/translator.js`)

**Files:**
- Create: `extension/package.json`
- Create: `extension/lib/translator.js`
- Test: `extension/tests/translator.test.js`

**Interfaces:**
- Consumes: nothing.
- Produces (assigned to `globalThis.YtmTranslator` and `module.exports` when `module` exists):
  - `NO_TRACK_TITLE = 'No track playing'`
  - `translateState(flat) → { track: Track | null, playback: Playback, feedback: Feedback }` (never a `queue` key)
  - `buildCookieHeader(cookies: Array<{ name?: string, value?: string } | null | undefined>) → string`
  - `buildPairingUrl(serverUrl: string, roomId: string) → string | null`
  - `wsUrlFor(serverUrl: string, roomId: string) → string`

- [ ] **Step 1: Create the test package and write the failing test**

`extension/package.json`:

```json
{
  "name": "ytmusic-remote-extension",
  "private": true,
  "version": "2.0.0",
  "description": "Unit tests for the YT Music Remote Chrome extension helpers",
  "scripts": {
    "test": "node --test tests/"
  }
}
```

`extension/tests/translator.test.js`:

```js
const test = require('node:test');
const assert = require('node:assert/strict');
const T = require('../lib/translator.js');

const fullFlat = {
  title: 'Never Gonna Give You Up',
  artist: 'Rick Astley',
  album: 'Whenever You Need Somebody',
  artwork: 'https://img.example/cover.jpg',
  videoId: 'dQw4w9WgXcQ',
  currentTime: 45.3,
  duration: 213.4,
  isPlaying: true,
  volume: 0.8,
  isMuted: false,
  isLiked: true,
  isDisliked: false,
  isShuffle: true,
  repeatMode: 'ALL',
  hasMedia: true,
};

test('translateState maps a playing track to the contract payload', () => {
  const out = T.translateState(fullFlat);
  assert.deepEqual(out, {
    track: {
      videoId: 'dQw4w9WgXcQ',
      title: 'Never Gonna Give You Up',
      artists: [{ name: 'Rick Astley' }],
      album: { name: 'Whenever You Need Somebody' },
      thumbnails: [{ url: 'https://img.example/cover.jpg' }],
      durationSeconds: 213,
    },
    playback: { isPlaying: true, positionMs: 45300, volume: 0.8, muted: false, shuffle: true, repeatMode: 'ALL' },
    feedback: { likeStatus: 'LIKE' },
  });
  assert.equal('queue' in out, false);
});

test('translateState sends track:null for the placeholder title but keeps playback and feedback', () => {
  const out = T.translateState({
    title: 'No track playing', videoId: 'dQw4w9WgXcQ', currentTime: 0, duration: 0,
    isPlaying: false, volume: 0.5, isMuted: true, isShuffle: false, repeatMode: 'ONE',
    isLiked: false, isDisliked: true,
  });
  assert.deepEqual(out, {
    track: null,
    playback: { isPlaying: false, positionMs: 0, volume: 0.5, muted: true, shuffle: false, repeatMode: 'ONE' },
    feedback: { likeStatus: 'DISLIKE' },
  });
  assert.equal('queue' in out, false);
});

test('translateState sends track:null when videoId is missing or empty', () => {
  for (const videoId of [undefined, null, '']) {
    assert.equal(T.translateState({ ...fullFlat, videoId }).track, null);
  }
  assert.equal(T.translateState({}).track, null);
  assert.equal(T.translateState(null).track, null);
});

test('translateState omits empty optional fields and an unknown duration', () => {
  const out = T.translateState({ ...fullFlat, artist: '', album: '', artwork: '', duration: NaN, isLiked: false });
  assert.deepEqual(out.track, { videoId: 'dQw4w9WgXcQ', title: 'Never Gonna Give You Up', artists: [], album: null, thumbnails: [] });
  assert.equal('durationSeconds' in out.track, false);
  assert.equal('durationSeconds' in T.translateState({ ...fullFlat, duration: 0 }).track, false);
  assert.deepEqual(out.feedback, { likeStatus: 'INDIFFERENT' });
});

test('translateState clamps volume and sanitizes numbers and modes', () => {
  const high = T.translateState({ ...fullFlat, volume: 1.7, currentTime: -3, repeatMode: 'SOMETIMES' });
  assert.equal(high.playback.volume, 1);
  assert.equal(high.playback.positionMs, 0);
  assert.equal(high.playback.repeatMode, 'NONE');

  const low = T.translateState({ ...fullFlat, volume: -0.4, repeatMode: 'ONE' });
  assert.equal(low.playback.volume, 0);
  assert.equal(low.playback.repeatMode, 'ONE');

  assert.deepEqual(T.translateState({}), {
    track: null,
    playback: { isPlaying: false, positionMs: 0, volume: 1, muted: false, shuffle: false, repeatMode: 'NONE' },
    feedback: { likeStatus: 'INDIFFERENT' },
  });
});

test('translateState prefers LIKE when both flags are set', () => {
  assert.equal(T.translateState({ ...fullFlat, isLiked: true, isDisliked: true }).feedback.likeStatus, 'LIKE');
  assert.equal(T.translateState({ ...fullFlat, isLiked: false, isDisliked: false }).feedback.likeStatus, 'INDIFFERENT');
});

test('buildCookieHeader joins name=value pairs and skips empty entries', () => {
  assert.equal(T.buildCookieHeader([{ name: 'SID', value: 'abc' }, { name: 'HSID', value: 'def' }]), 'SID=abc; HSID=def');
  assert.equal(
    T.buildCookieHeader([{ name: 'SID', value: 'abc' }, null, { name: '', value: 'x' }, { name: 'EMPTY', value: '' }, { value: 'y' }, { name: 'HSID', value: 'def' }]),
    'SID=abc; HSID=def',
  );
  assert.equal(T.buildCookieHeader([]), '');
  assert.equal(T.buildCookieHeader(null), '');
});

test('buildPairingUrl builds the QR URL from server URL and room', () => {
  assert.equal(T.buildPairingUrl('http://192.168.1.50:8765', 'ytm_abc123'), 'http://192.168.1.50:8765/#room=ytm_abc123');
  assert.equal(T.buildPairingUrl('http://192.168.1.50:8765/', 'ytm_abc123'), 'http://192.168.1.50:8765/#room=ytm_abc123');
  assert.equal(T.buildPairingUrl('', 'ytm_abc123'), null);
  assert.equal(T.buildPairingUrl('http://192.168.1.50:8765', ''), null);
  assert.equal(T.buildPairingUrl(null, null), null);
});

test('wsUrlFor derives the extension WebSocket URL', () => {
  assert.equal(T.wsUrlFor('http://127.0.0.1:8765', 'ytm_abc123'), 'ws://127.0.0.1:8765/ws/control?role=extension&roomId=ytm_abc123');
  assert.equal(T.wsUrlFor('http://127.0.0.1:8765/', 'ytm_abc123'), 'ws://127.0.0.1:8765/ws/control?role=extension&roomId=ytm_abc123');
  assert.equal(T.wsUrlFor('https://desk.local:8765', 'ytm_abc123'), 'wss://desk.local:8765/ws/control?role=extension&roomId=ytm_abc123');
});
```

- [ ] **Step 2: Run the tests and watch them fail**

Run (from `extension/`): `npm test`
Expected: FAIL — `Cannot find module '../lib/translator.js'`.

- [ ] **Step 3: Implement `lib/translator.js`**

One file, wrapped so both loaders work:

```js
(function (root) {
  'use strict';
  // … helpers …
  const api = { NO_TRACK_TITLE, translateState, buildCookieHeader, buildPairingUrl, wsUrlFor };
  root.YtmTranslator = api;
  if (typeof module !== 'undefined' && module.exports) module.exports = api;
})(typeof globalThis !== 'undefined' ? globalThis : this);
```

Rules the tests pin:
- `translateState(flat)`: treat `null`/`undefined` as `{}`. `track` is non-null only when `typeof flat.videoId === 'string' && flat.videoId !== ''` and `typeof flat.title === 'string' && flat.title !== '' && flat.title !== NO_TRACK_TITLE`. Then `artists` is `[{ name: flat.artist }]` or `[]`; `album` is `{ name: flat.album }` or `null`; `thumbnails` is `[{ url: flat.artwork }]` or `[]`; `durationSeconds: Math.round(flat.duration)` is added only when `Number.isFinite(flat.duration) && flat.duration > 0` (key omitted, not `undefined`). `playback` is always present: `isPlaying/muted/shuffle` via `!!`, `positionMs = Math.max(0, Math.round((Number(flat.currentTime) || 0) * 1000))`, `volume` = clamped 0–1 of `flat.volume` when it is a finite number else `1`, `repeatMode` in `['NONE','ONE','ALL']` else `'NONE'`. `feedback.likeStatus` = `isLiked ? 'LIKE' : isDisliked ? 'DISLIKE' : 'INDIFFERENT'`. No `queue` key.
- `buildCookieHeader(cookies)`: non-array → `''`; keep entries whose `name` and `value` are both non-empty strings; join `name=value` with `'; '`.
- `buildPairingUrl(serverUrl, roomId)`: `null` unless both are non-empty strings; otherwise `serverUrl.replace(/\/+$/, '') + '/#room=' + roomId`.
- `wsUrlFor(serverUrl, roomId)`: `serverUrl.replace(/\/+$/, '').replace(/^http/, 'ws') + '/ws/control?role=extension&roomId=' + encodeURIComponent(roomId)`.

- [ ] **Step 4: Run the tests and verify they pass**

Run (from `extension/`): `npm test`
Expected: 9 tests pass, 0 fail.

- [ ] **Step 5: Commit**

```powershell
git add extension/package.json extension/lib/translator.js extension/tests/translator.test.js
git commit -m "feat(extension): add pure translator helpers with node tests"
```

---

### Task 3: Pure command helpers (`extension/lib/commands.js`)

**Files:**
- Create: `extension/lib/commands.js`
- Test: `extension/tests/commands.test.js`

**Interfaces:**
- Consumes: nothing.
- Produces (on `globalThis.YtmCommands` and `module.exports`):
  - `commandToLocation(command, payload) → { url: string } | null`
  - `nextRepeatClicks(currentMode, targetMode) → number` (0–3)
  - `repeatModeFromAria(ariaLabel, pressed) → 'NONE' | 'ALL' | 'ONE'`

- [ ] **Step 1: Write the failing test**

```js
// extension/tests/commands.test.js
const test = require('node:test');
const assert = require('node:assert/strict');
const Cmd = require('../lib/commands.js');

test('commandToLocation builds watch URLs for play_track', () => {
  assert.deepEqual(Cmd.commandToLocation('play_track', { videoId: 'dQw4w9WgXcQ' }), { url: 'https://music.youtube.com/watch?v=dQw4w9WgXcQ' });
  assert.deepEqual(Cmd.commandToLocation('play_track', { videoId: 'dQw4w9WgXcQ', playlistId: 'PL123' }), { url: 'https://music.youtube.com/watch?v=dQw4w9WgXcQ&list=PL123' });
  assert.deepEqual(Cmd.commandToLocation('play_track', { videoId: 'dQw4w9WgXcQ', playlistId: '' }), { url: 'https://music.youtube.com/watch?v=dQw4w9WgXcQ' });
});

test('commandToLocation builds playlist and radio URLs', () => {
  assert.deepEqual(Cmd.commandToLocation('play_playlist', { playlistId: 'PL123', shuffle: true, index: 4 }), { url: 'https://music.youtube.com/playlist?list=PL123' });
  assert.deepEqual(Cmd.commandToLocation('play_radio', { videoId: 'dQw4w9WgXcQ' }), { url: 'https://music.youtube.com/watch?v=dQw4w9WgXcQ&list=RDAMVMdQw4w9WgXcQ' });
});

test('commandToLocation returns null for missing ids and non-navigation commands', () => {
  assert.equal(Cmd.commandToLocation('play_track', {}), null);
  assert.equal(Cmd.commandToLocation('play_track', undefined), null);
  assert.equal(Cmd.commandToLocation('play_playlist', { playlistId: '' }), null);
  assert.equal(Cmd.commandToLocation('play_radio', {}), null);
  assert.equal(Cmd.commandToLocation('toggle_play', {}), null);
});

test('repeatModeFromAria reads the current mode from label and pressed state', () => {
  assert.equal(Cmd.repeatModeFromAria('Repeat one', 'true'), 'ONE');
  assert.equal(Cmd.repeatModeFromAria('REPEAT ONE', 'true'), 'ONE');
  assert.equal(Cmd.repeatModeFromAria('Repeat all', 'false'), 'ALL');
  assert.equal(Cmd.repeatModeFromAria('Repeat off', 'true'), 'ALL');
  assert.equal(Cmd.repeatModeFromAria('Repeat off', 'false'), 'NONE');
  assert.equal(Cmd.repeatModeFromAria(undefined, undefined), 'NONE');
});

test('nextRepeatClicks walks the NONE -> ALL -> ONE -> NONE cycle', () => {
  const cases = [
    ['NONE', 'NONE', 0], ['NONE', 'ALL', 1], ['NONE', 'ONE', 2],
    ['ALL', 'ALL', 0], ['ALL', 'ONE', 1], ['ALL', 'NONE', 2],
    ['ONE', 'ONE', 0], ['ONE', 'NONE', 1], ['ONE', 'ALL', 2],
    ['bogus', 'ALL', 1], ['NONE', 'bogus', 0],
  ];
  for (const [current, target, clicks] of cases) {
    assert.equal(Cmd.nextRepeatClicks(current, target), clicks, `${current} -> ${target}`);
  }
});
```

- [ ] **Step 2: Run the tests and watch them fail**

Run (from `extension/`): `npm test`
Expected: FAIL — `Cannot find module '../lib/commands.js'` (translator tests still pass).

- [ ] **Step 3: Implement `lib/commands.js`**

Same IIFE wrapper as `translator.js`, exposing `root.YtmCommands` and `module.exports = { commandToLocation, nextRepeatClicks, repeatModeFromAria }`. Origin is `https://music.youtube.com`; encode every id with `encodeURIComponent`.
- `commandToLocation`: `play_track` needs a non-empty string `videoId` → `/watch?v=<v>`, plus `&list=<playlistId>` only when `playlistId` is a non-empty string; `play_playlist` needs a non-empty string `playlistId` → `/playlist?list=<id>` (`shuffle` and `index` are ignored); `play_radio` needs a non-empty string `videoId` → `/watch?v=<v>&list=RDAMVM<v>`; anything else (or missing payload) → `null`.
- `repeatModeFromAria(ariaLabel, pressed)`: lowercase the label; `includes('one')` → `'ONE'`; else `includes('all')` or `pressed === true || pressed === 'true'` → `'ALL'`; else `'NONE'`.
- `nextRepeatClicks(currentMode, targetMode)`: cycle indexes `NONE=0, ALL=1, ONE=2`; unknown mode counts as `0`; return `(targetIndex - currentIndex + 3) % 3`.

- [ ] **Step 4: Run the tests and verify they pass**

Run (from `extension/`): `npm test`
Expected: 14 tests pass, 0 fail.

- [ ] **Step 5: Commit**

```powershell
git add extension/lib/commands.js extension/tests/commands.test.js
git commit -m "feat(extension): add pure command helpers for navigation and repeat cycle"
```

---

### Task 4: Service worker rewrite, manifest v2, drop Paho

**Files:**
- Modify: `extension/background.js` (full rewrite)
- Modify: `extension/manifest.json`
- Delete: `extension/lib/paho-mqtt.js`
- Test: `extension/tests/manifest.test.js`

**Interfaces:**
- Consumes: `globalThis.YtmTranslator` (`wsUrlFor`, `translateState`, `buildCookieHeader`) via `importScripts('lib/translator.js')`.
- Produces for the popup and content script:
  - port name `ytm-remote-cs`: content→SW `{ type: 'STATE_UPDATE', payload: flat }`, SW→content `{ type: 'COMMAND', command, payload }`
  - `GET_STATUS` response `{ wsConnected, isConnected, serverUrl, roomId, ytmConnected, phoneConnected, serverReachable, pairingUrls, lastState }` (`isConnected` is an alias of `wsConnected`)
  - `CONTENT_SCRIPT_STATE { payload }` → `{ received: true }`
  - `REFRESH_PAIRING` → `{ pairingUrls }`
  - alarm name `ytm-keepalive`

- [ ] **Step 1: Write the failing manifest test**

```js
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
```

- [ ] **Step 2: Run the tests and watch them fail**

Run (from `extension/`): `npm test`
Expected: FAIL — manifest suite fails on `permissions`, the Paho file still exists, `background.js` mentions Paho.

- [ ] **Step 3: Rewrite `extension/background.js`**

Keep `generateRoomId()` verbatim. Top of file: `importScripts('lib/translator.js'); const T = globalThis.YtmTranslator;`. Module-level state: `roomId`, `serverUrl`, `ws`, `reconnectAttempt`, `reconnectTimer`, `contentPort`, `cachedFlatState`, `cachedServerState`, `lastSentStateJson`, `phoneConnected`, `serverReachable`, `pairingUrls`, `lastAuthPushAt`, `cookieDebounceTimer`. Constants: `DEFAULT_SERVER_URL = 'http://127.0.0.1:8765'`, `CS_PORT_NAME = 'ytm-remote-cs'`, `KEEPALIVE_ALARM = 'ytm-keepalive'`, `KEEPALIVE_PERIOD_MIN = 0.5`, `BACKOFF_BASE_MS = 1000`, `BACKOFF_MAX_MS = 30000`, `HEALTH_POLL_MS = 5000`, `COOKIE_REFRESH_MS = 10 * 60 * 1000`, `COOKIE_DEBOUNCE_MS = 2000`.

Behaviour to implement (no MQTT wording anywhere in the file — the manifest test greps it):
- `loadConfig()`: `chrome.storage.local.get(['roomId', 'serverUrl'])`; generate and persist `roomId` when absent; `serverUrl = (res.serverUrl || DEFAULT_SERVER_URL).replace(/\/+$/, '')`. Resolves when state is set.
- `ensureConnected()`: return if `!roomId`; return if `ws && (ws.readyState === WebSocket.CONNECTING || ws.readyState === WebSocket.OPEN)`; clear any pending `reconnectTimer`; create `new WebSocket(T.wsUrlFor(serverUrl, roomId))`.
  - `onopen`: `reconnectAttempt = 0`; `pushAuthHeaders()`; if `cachedFlatState` → `publishState(cachedFlatState, true)`; `pollServer()`.
  - `onmessage`: `JSON.parse`; `msg.type === 'COMMAND'` → `forwardCommand(msg.command, msg.payload)`; `msg.type === 'ERROR'` → `console.warn`; anything else ignored.
  - `onclose`: if `ws === socket`, set `ws = null`; then `scheduleReconnect()`.
  - `onerror`: log only (a `close` event follows).
- `scheduleReconnect()`: one timer at a time; delay `Math.min(BACKOFF_MAX_MS, BACKOFF_BASE_MS * 2 ** reconnectAttempt)`, then increment `reconnectAttempt`; timer calls `ensureConnected()`.
- `sendIfOpen(message)`: `ws && ws.readyState === WebSocket.OPEN` → `ws.send(JSON.stringify(message))`, return `true`; else `false`.
- `pushAuthHeaders()`: `chrome.cookies.getAll({ domain: 'youtube.com' }, (cookies) => …)`; `header = T.buildCookieHeader(cookies || [])`; if `!header` → `console.warn` and send nothing; else if `sendIfOpen({ type: 'AUTH_HEADERS', payload: { headers: header } })` → `lastAuthPushAt = Date.now()`.
- `publishState(flat, force)`: `cachedFlatState = flat`; `cachedServerState = T.translateState(flat)`; `json = JSON.stringify(cachedServerState)`; return unless open; return if `!force && json === lastSentStateJson`; send `{ type: 'STATE_UPDATE', payload: cachedServerState }`; set `lastSentStateJson = json`.
- `forwardCommand(command, payload)`: if `contentPort` → `contentPort.postMessage({ type: 'COMMAND', command, payload: payload || {} })`; else `console.warn` and drop.
- `pollHealth()`: `fetch(serverUrl + '/api/health')`; `ok` → `json` → `serverReachable = true; phoneConnected = (body.mobiles || 0) > 0`; any failure → `serverReachable = false; phoneConnected = false`.
- `refreshPairing()`: `fetch(serverUrl + '/api/pairing')`; `ok` → `json` → `pairingUrls = Array.isArray(body.serverUrls) ? body.serverUrls.filter((u) => typeof u === 'string') : []`; failure → `pairingUrls = []`; returns a promise of the array.
- `pollServer()`: calls `pollHealth()` and `refreshPairing()`; both catch their own errors so no unhandled rejection escapes.
- Port: `chrome.runtime.onConnect`: ignore other names; if an existing `contentPort` differs, `try { contentPort.disconnect(); } catch {}`; set `contentPort = port`; `ensureConnected()`; `port.onMessage` → `msg && msg.type === 'STATE_UPDATE'` → `publishState(msg.payload, false)`; `port.onDisconnect` → clear `contentPort` only when it is still this port.
- Cookies: `chrome.cookies.onChanged` → ignore unless `cookie.domain === 'youtube.com' || cookie.domain.endsWith('.youtube.com')`; debounce `COOKIE_DEBOUNCE_MS` → `pushAuthHeaders()`.
- `chrome.runtime.onMessage`:
  - `GET_STATUS` → `sendResponse({ wsConnected, isConnected: wsConnected, serverUrl, roomId, ytmConnected: contentPort !== null, phoneConnected, serverReachable, pairingUrls, lastState: cachedFlatState })`.
  - `CONTENT_SCRIPT_STATE` → `publishState(request.payload, false)`; `sendResponse({ received: true })`.
  - `REFRESH_PAIRING` → `refreshPairing().then((urls) => sendResponse({ pairingUrls: urls }))`; return `true`.
  - No other actions; return `true` only for async handlers.
- Alarm: `chrome.alarms.create(KEEPALIVE_ALARM, { periodInMinutes: KEEPALIVE_PERIOD_MIN })` on start; `chrome.alarms.onAlarm` for that name → `ensureConnected()`; if open and `Date.now() - lastAuthPushAt >= COOKIE_REFRESH_MS` → `pushAuthHeaders()`; `pollServer()`.
- Init: `loadConfig().then(() => { ensureConnected(); pollServer(); setInterval(pollServer, HEALTH_POLL_MS); })`.

- [ ] **Step 4: Update `extension/manifest.json` and delete Paho**

Rewrite `manifest.json` with the Global Constraints values, keeping `name`, `icons`, `action` and `content_scripts[0].matches`/`run_at`; set `content_scripts[0].js` to `["lib/commands.js", "content.js"]`; `background` stays `{ "service_worker": "background.js" }` with no `type`.
Delete the file: `git rm extension/lib/paho-mqtt.js` (fallback: `Remove-Item extension/lib/paho-mqtt.js`).

- [ ] **Step 5: Run the tests and syntax check**

Run (from `extension/`): `npm test; node --check background.js`
Expected: 17 tests pass, 0 fail; `node --check` exits 0.

- [ ] **Step 6: Commit**

```powershell
git add extension/background.js extension/manifest.json extension/tests/manifest.test.js
git rm extension/lib/paho-mqtt.js
git commit -m "feat(extension): rewrite service worker as local server WebSocket client"
```

---

### Task 5: Content script rewrite (`extension/content.js`)

**Files:**
- Modify: `extension/content.js` (full rewrite; the manifest already loads `lib/commands.js` before it from Task 4)

**Interfaces:**
- Consumes: `globalThis.YtmCommands` (`commandToLocation`, `nextRepeatClicks`, `repeatModeFromAria`); port `ytm-remote-cs`; flat state shape that `translateState` (Task 2) consumes.
- Produces: flat state `{ title, artist, album, artwork, videoId, currentTime, duration, isPlaying, volume, isMuted, isLiked, isDisliked, isShuffle, repeatMode, hasMedia }`. `title` stays `'No track playing'` when nothing is loaded; `videoId` is a string or `null`.

- [ ] **Step 1: Rewrite `extension/content.js`**

Keep the IIFE + `'use strict'`, `connectToBackground()` (port `ytm-remote-cs`, 3 s retry, `sendStateUpdate(true)` on connect), `getVideoElement()`, `getPlayerBar()`, `sendStateUpdate(force)` (JSON diff, port first, fallback `chrome.runtime.sendMessage({ action: 'CONTENT_SCRIPT_STATE', payload })` only for publishing), and the existing selectors. Add `const Cmd = globalThis.YtmCommands;`. Apply these changes:

- **Remove** the `chrome.runtime.onMessage` COMMAND listener block (commands arrive only on the port).
- **`extractVideoId()`**: (1) `new URL(location.href).searchParams.get('v')` when non-empty; (2) else the first `playerBar.querySelector('a[href*="watch?v="]')`, parsing `new URL(href, location.origin).searchParams.get('v')` when non-empty; (3) else `null`. Wrap URL parsing in `try/catch` returning `null`. Do not use the `<video>` `src`.
- **`extractState()`**: existing fields unchanged; add `videoId: extractVideoId()` and set `hasMedia: !!(video && (title || video.currentTime > 0 || !video.paused)) || !!videoId` where `title` is the raw pre-sentinel title.
- **Selector helpers**: `getPlayPauseButton()` (`#play-pause-button`, `ytmusic-player-bar #play-pause-button`, `.play-pause-button`), `getLikeButton()` (`ytmusic-like-button-renderer #button-shape-like button`, `ytmusic-like-button-renderer .like`), `getDislikeButton()` (`ytmusic-like-button-renderer #button-shape-dislike button`, `ytmusic-like-button-renderer .dislike`), shuffle `playerBar.querySelector('.shuffle')`, repeat `playerBar.querySelector('.repeat')`. Never invent a selector for a control that is missing; log and no-op.
- **`handleCommand(command, payload)`** with `const p = payload || {}`:
  - `toggle_play`: click play-pause button; fallback `video.paused ? video.play() : video.pause()`.
  - `play`: only if `video && video.paused` → click play-pause button if present, else `video.play()`.
  - `pause`: only if `video && !video.paused` → click play-pause button if present, else `video.pause()`.
  - next/prev: existing next/previous selector chains; no-op if missing.
  - `seek`: `seconds = typeof p.time === 'number' ? p.time : (typeof p.positionMs === 'number' ? p.positionMs / 1000 : null)`; no-op if `!video || seconds === null`; clamp to `[0, video.duration]` when `Number.isFinite(video.duration)`, else `Math.max(0, seconds)`; assign `video.currentTime`.
  - `volume`: finite number `p.volume` → clamp 0–1 → `video.volume = vol; video.muted = vol === 0`.
  - `mute`: `video.muted = !!p.muted` (does not touch `volume`).
  - `like` / `dislike`: no-op when `typeof p.videoId === 'string' && typeof extractVideoId() === 'string' && p.videoId !== extractVideoId()`; otherwise click the like/dislike button (toggle).
  - `shuffle`: `current = btn.getAttribute('aria-pressed') === 'true'`; click only when `current !== !!p.enabled`; no-op if button missing.
  - `repeat`: `current = Cmd.repeatModeFromAria(btn.getAttribute('aria-label'), btn.getAttribute('aria-pressed'))`; `clicks = Cmd.nextRepeatClicks(current, p.mode)`; click the button `clicks` times; no-op if button missing.
  - `play_track` / `play_playlist` / `play_radio`: `const loc = Cmd.commandToLocation(command, p); if (loc) location.assign(loc.url);` (no click simulation; `shuffle`/`index` on `play_playlist` are ignored).
  - default: `console.warn` unknown command.
  - Always end with `setTimeout(() => sendStateUpdate(true), 150);`.
- **Listeners**: `const observedVideos = new WeakSet();` and `VIDEO_EVENTS = ['play', 'pause', 'seeked', 'volumechange', 'durationchange', 'ratechange', 'loadedmetadata', 'ended']`. `attachVideoListeners()` returns unless a video exists and is not in `observedVideos`; adds it and attaches each event once with `() => sendStateUpdate(true)`. The 500 ms interval calls `attachVideoListeners()` then `sendStateUpdate(false)` — never re-attaches to the same element.

- [ ] **Step 2: Syntax check**

Run (from `extension/`): `node --check content.js; npm test`
Expected: `node --check` exits 0; 17 tests still pass.

- [ ] **Step 3: Commit**

```powershell
git add extension/content.js
git commit -m "feat(extension): rewrite content script for contract commands and videoId"
```

---

### Task 6: Popup rewrite (`extension/popup/`)

**Files:**
- Modify: `extension/popup/popup.html`
- Modify: `extension/popup/popup.js`

**Interfaces:**
- Consumes: `globalThis.YtmTranslator.buildPairingUrl(serverUrl, roomId)` (script tag `../lib/translator.js` loaded before `popup.js`); `GET_STATUS` response from Task 4.
- Produces: new DOM ids `serverUrl`, `qrWrapper`, `qrHint`; existing ids (`statusDot`, `statusText`, `qrCanvas`, `openYtmBtn`, `miniPlayer`, `miniThumb`, `miniTitle`, `miniArtist`) unchanged.

- [ ] **Step 1: Update `popup.html`**

- Under the status bar, add `<div class="server-url" id="serverUrl"></div>`; CSS: `font-size: 11px; color: #888; text-align: center; margin: -6px 0 12px;`.
- Give the canvas wrapper `id="qrWrapper"` and the hint `id="qrHint"` (default text stays "Scan with phone camera to connect").
- Script order at the end of `<body>`: `qrcode.min.js`, `../lib/translator.js`, `popup.js`.

- [ ] **Step 2: Rewrite `popup.js`**

- `const T = globalThis.YtmTranslator;` and `let renderedQrUrl = '';` (drop `WEB_APP_URL` and `renderedRoomId`).
- `renderQR(pairingUrl, roomId)`: compute `fullUrl = T.buildPairingUrl(pairingUrl, roomId)`. When `!fullUrl`: `qrWrapper.style.display = 'none'`, `qrHint.textContent = 'Start the local server on this PC'`, reset `renderedQrUrl = ''`, return. Otherwise: return early if `renderedQrUrl === fullUrl`; set `renderedQrUrl = fullUrl`; `qrWrapper.style.display = 'flex'`; `qrHint.textContent = 'Scan with phone camera to connect'`; if `window.QRCode && qrCanvas`, call `QRCode.toCanvas(qrCanvas, fullUrl, { width: 170, margin: 1, color: { dark: '#000000', light: '#ffffff' } }, (err) => { if (err) console.error('QR Render error:', err); })`.
- `updateStatus(status)`: `!status.ytmConnected` → `status-dot red` + `'YouTube Music is not open'`; else `!status.wsConnected` → `status-dot red` + `'Server not reachable'`; else `!status.phoneConnected` → `status-dot yellow` + `'Not connected'`; else `status-dot green` + `'Connected'`. Set `serverUrl.textContent = status.serverUrl || ''` and hide that line when empty. `const pairingUrl = Array.isArray(status.pairingUrls) ? status.pairingUrls[0] : null; renderQR(pairingUrl, status.roomId);`. Mini player block unchanged (`status.lastState.title && title !== 'No track playing'`). Never send `REFRESH_PAIRING` from the popup.
- `fetchStatus()`, `showMiniPlayer()`, `openYtmBtn` click handler and the 1500 ms poll unchanged.

- [ ] **Step 3: Syntax check and tests**

Run (from `extension/`): `node --check popup/popup.js; npm test`
Expected: `node --check` exits 0; 17 tests pass.

- [ ] **Step 4: Commit**

```powershell
git add extension/popup/popup.html extension/popup/popup.js
git commit -m "feat(extension): point popup QR at server pairing URL and add server status"
```

---

### Task 7: End-to-end verification (no commit)

**Files:** none (verification only).

- [ ] **Step 1: Automated suites**

Run (from `extension/`): `npm test; node --check background.js; node --check content.js; node --check popup/popup.js`
Run (from `server/`): `npm test; npx tsc --noEmit`
Expected: extension 17/17 pass and all three syntax checks exit 0; server 18 suites / 161 tests pass, no type errors.

- [ ] **Step 2: Manual live probe (human partner, desktop Chrome logged into YouTube Music)**

Checklist:
1. Start the server (`cd server; npm run dev`), load unpacked `extension/` at `chrome://extensions`, open `https://music.youtube.com`.
2. Popup shows yellow "Not connected", the `http://127.0.0.1:8765` line, and a QR whose decoded text is `http://<lan-ip>:8765/#room=<roomId>`; `GET /api/health` shows `extensions: 1`, `GET /api/pairing` lists the same LAN URL.
3. With a `role=mobile&roomId=<roomId>` WS client connected: popup turns green "Connected", phone receives `STATE` on connect with `{ track, playback, feedback }` and an empty queue.
4. Mobile commands react on the tab: `TOGGLE_PLAY`, `SEEK`, `SET_VOLUME`, `SET_MUTED`, `SET_SHUFFLE`, `SET_REPEAT` (all three modes), `LIKE`/`DISLIKE`, `PLAY_TRACK`, `PLAY_PLAYLIST`, `PLAY_RADIO`.
5. Stop the server: popup turns red "Server not reachable" and the QR card shows "Start the local server on this PC"; restart it: within 30 s the extension reconnects (popup yellow again, QR back).
6. In the YouTube Music tab, play then pause several times: listener count stays flat (no growth over a minute).
7. Change a youtube.com cookie (sign out/in): server log shows a fresh `AUTH_HEADERS` push within a few seconds.

- [ ] **Step 3: Report results**

Report pass/fail per item; no commit in this task. Fall back to `docs/superpowers/specs/2026-12-17-extension-rewrite-design.md` for any selector or label that differs live; fix and re-run the affected task's tests.
