# Extension Rewrite — Design Document

> **Date:** 2026-12-17
> **Status:** Draft — pending approval
> **Scope:** Rewrite the Chrome extension from an MQTT phone-remote into the WebSocket bridge for the native server, and add the one server route the extension popup needs to pair a phone.
> **Related:** `2026-12-17-ytmusic-native-api-contract.md` (REST + WS contract), `2026-12-17-server-api.md`, `2026-12-17-android-app.md`.

---

## Intent and Why

The phone app (native Android, Kotlin) talks to a local desktop server on port 8765 over REST + WebSocket `/ws/control`. It never talks to YouTube directly, and it never talks to an MQTT broker. Today the desktop side is the old MQTT extension: a Cloud MQTT bridge whose popup renders a QR to the old GitHub Pages web remote. That path is dead once the Android app is the client.

The extension's new job is to be the **desktop end of the room**:

1. Hold a WebSocket to the local server as `role=extension` for the room stored in `chrome.storage.local`.
2. Push the YouTube account cookies to the server (`AUTH_HEADERS`) so the server's `ytmusicapi` bridge is authenticated.
3. Report what the YouTube Music tab is playing as the contract's nested `STATE_UPDATE` shape.
4. Receive `COMMAND` envelopes from the server and drive the YouTube Music tab with them.
5. Show the phone a QR that points the Android app at the local server (LAN URL + room id), with zero typing.
6. Keep working when the tab reloads, the service worker sleeps, or the server restarts.

The phone is a **remote only**: all sound comes out of the desktop browser tab. The server streams audio only as an optional REST URL (`GET /api/playback/stream/:videoId`) which this phase does not use for playback.

---

## Goals

- Extension connects to `ws://127.0.0.1:8765/ws/control?role=extension&roomId=<roomId>` with no user configuration beyond having the server running.
- Auth cookies for `youtube.com` are extracted from Chrome with `chrome.cookies` and sent as `AUTH_HEADERS { headers: "name=value; …" }` on connect, on cookie change, and periodically.
- Content script translates YouTube Music's page state into the contract's `STATE_UPDATE` payload: `track`, `playback`, `feedback`. `queue` is omitted (server default empty queue stays in place) — see Non-goals.
- Content script handles every command the server forwards to the extension:
  `toggle_play`, `play`, `pause`, `next`, `prev`, `seek`, `volume`, `mute`, `like`, `dislike`, `shuffle`, `repeat`, `play_track`, `play_playlist`, `play_radio`.
- Playback navigation commands (`play_track`, `play_playlist`, `play_radio`) work by navigating the existing YouTube Music tab to the right URL.
- Popup keeps its existing 3-state status (red / yellow / green), mini player, and "Open YouTube Music" button, but the QR encodes `http://<lan-ip>:8765/#room=<roomId>` from the server's `GET /api/pairing` instead of the old web app URL.
- Server gains `GET /api/pairing` → `{ "serverUrls": ["http://192.168.x.x:8765", …] }`, unauthenticated.
- All new pure logic (state/cookie translation, URL building) is testable in Node without Chrome.

## Non-Goals

- No queue reporting. The content script does not read the YouTube Music queue DOM in this increment. `STATE_UPDATE` omits `queue`; the server keeps its default empty queue. Android's queue view will stay empty until a later increment adds a queue reader.
- No phone-side local playback / stream proxy use. The phone is remote-only.
- No new server→extension message types, no change to the WebSocket protocol, no `PING`/`PONG` for extensions.
- No iOS, no old `web-app/` PWA update, no Chrome Web Store publishing.
- No changes to the legacy MQTT code path in `web-app/` (left in the repo as-is; extension no longer imports Paho).

## Anti-Goals

- Extension must not require the user to type an IP or a server URL into the extension.
- Extension must not depend on any cloud broker or third-party network hop between desktop and server — everything is loopback.
- Extension must not attempt to fake commands by clicking unrelated DOM elements; if a control is not found the command is a logged no-op and the state refresh reports reality.
- Extension must not embed per-tick listener accumulation (current `attachVideoListeners()` re-adds every 500 ms).

## Constraints

- Manifest V3 service worker. WebSockets from the SW are kept alive by Chrome 116+ WebSocket activity; therefore `minimum_chrome_version: "116"`.
- `ws://` cannot be a match pattern, and the SW needs no host permission for the WebSocket; the SW does need host permissions for `chrome.cookies` on `youtube.com` and for any `fetch()` to the local server (pairing, health).
- Loopback WebSocket from the SW (`chrome-extension://` origin) to `ws://127.0.0.1:8765` is not blocked by mixed-content rules.
- The server is pinned by its existing tests:
  - Server→extension envelope is `{ "type": "COMMAND", "command": "...", "payload": {…} }` (`command` is top-level).
  - `PLAY` maps to `toggle_play` (toggle, not idempotent); `PAUSE` → `pause`; `TOGGLE_PLAY` → `toggle_play`.
  - `PLAYBACK_UPDATE` from extension replaces the stored playback snapshot; `STATE_UPDATE` shallow-patches `track`/`playback`/`feedback` and ignores a missing `queue`.
  - `toStatePatch` requires `track.videoId` to be a string if `track` is an object; `track: null` is valid.
  - `SEEK` becomes `{ positionMs, time: positionMs/1000 }`; `volume` takes 0–1; `mute` takes `{muted:boolean}`; `shuffle` takes `{enabled:boolean}`; `repeat` takes `{mode:'NONE'|'ONE'|'ALL'}`; `like`/`dislike` carry `{videoId}`.
  - WebSocket URL for extension: `ws://127.0.0.1:8765/ws/control?role=extension&roomId=ytm_xxxxxx`; room id must match `/^ytm_[a-z0-9]{6}$/`.
  - Existing room id generator (`ytm_` + 6 chars from `abcdefghjkmnpqrstuvwxyz23456789`) already satisfies the pattern and stays.
- Server heartbeat is protocol-level `ws.ping()`; browsers answer with protocol pong automatically, so no application-level keep-alive is needed from the SW.
- Server `CookieManager` TTL defaults to 1 hour; the extension must re-push before that.
- Server `GET /api/health` returns `{status, uptimeMs, pythonBridge, rooms, mobiles, extensions}` — `mobiles` is a global count, used by the popup's "phone connected" light.
- PowerShell: no `&&`; use `;`. Server tests use jest 29.

---

## Approaches

### Transport between extension and server

- **A. Extension is a WebSocket client of the local server, plus a new `GET /api/pairing` route for the QR.** The extension dials `ws://127.0.0.1:8765` directly (same HTTP server as REST/Android), sends `AUTH_HEADERS` and `STATE_UPDATE`, receives `COMMAND`. The popup asks the server for its LAN URLs to build the QR. Zero cloud dependency, same wire contract the Android app already speaks. **Picked.**
- **B. Keep MQTT for the desktop leg; server bridges MQTT ↔ WS.** Reuses the existing broker code but adds a cloud hop, broker dependency in the server, a second source of truth for commands, and the server already rejects `ws://` extension-less rooms. Rejected: contradicts "loopback only, latency is fine, one protocol".
- **C. Native messaging host or a localhost HTTP listener inside the extension.** MV3 service workers cannot listen on a port and native messaging needs an installer + registry entries on Windows. Rejected: heavy install for no gain.

### How `play_track` / `play_playlist` / `play_radio` act on the tab

- **A. Navigate the existing tab to the YouTube Music URL** (`/watch?v=…`, `/playlist?list=…`, `watch?v=…&list=RDAMVM<videoId>`). Context (login, volume, history) is retained; brief audio gap on reload; content script is re-injected and re-reports state automatically. **Picked.**
- **B. Click DOM rows in a rendered queue/search list.** Fragile, depends on the list currently visible, does not work for arbitrary `videoId`. Rejected.

### Where the sound comes out

- **A. Phone is remote only; all audio from the desktop tab.** Matches native YT Music "connect to device" behaviour; no stream-URL expiry handling on the phone. **Picked.**
- **B. Phone plays audio from the server's `GET /api/playback/stream/:videoId` proxy.** Would need a second player, drift handling and double-audio suppression; rejected for this phase.

### Where the state translation lives

- **A. Content script extracts the raw flat state (including `videoId`), background SW translates flat → contract shape.** Keeps DOM scrapers in the page and the wire shape in one pure module next to the WS client; the translator is unit-testable in Node without a browser. **Picked.**
- **B. Content script sends the nested shape directly.** Fewer moving parts but couples DOM scraping to the contract and still needs the SW for the WS. Rejected.

---

## The Design

### 1. Wire flow

```
music.youtube.com tab (content.js)
        │  chrome.runtime.connect port "ytm-remote-cs"
        │  ↑ STATE_UPDATE (flat, with videoId)      ↓ COMMAND {command, payload}
        ▼
background service worker (background.js)
        │  WebSocket ws://127.0.0.1:8765/ws/control?role=extension&roomId=…
        │  ↑ COMMAND {command, payload}   ↓ AUTH_HEADERS / STATE_UPDATE
        ▼
server (server-main worktree)  ──  Android phone via /ws/control role=mobile
        ▲
        │  GET /api/pairing  → { serverUrls: ["http://<lan-ip>:8765", …] }
popup.js ── QR: http://<lan-ip>:8765/#room=<roomId>
```

The WebSocket and all server traffic stay inside the service worker. The popup talks only to the SW through `chrome.runtime.sendMessage({action:'GET_STATUS'})` as it does today.

### 2. Extension: service worker (`extension/background.js`)

State kept in the SW:

- `roomId` — from `chrome.storage.local` key `roomId`, generated with the existing `generateRoomId()` when absent. Never regenerated once written.
- `serverOrigin` — from `chrome.storage.local` key `serverUrl`, default `http://127.0.0.1:8765`. WS URL is derived by replacing `http` with `ws` and appending `/ws/control?role=extension&roomId=<roomId>`.
- `ws` — current `WebSocket` or null.
- `lastSentState` — last translated payload sent, for change detection when the tab state is re-sent.
- `cachedFlatState` — last flat content-script state, for the popup mini player.
- `cachedServerState` — last translated/nested state, for debugging and `GET_STATUS` (optional field).
- `contentPort` — current content-script port.

Behaviour:

- **Connect:** on SW start (`initConfig`), on `chrome.runtime.onConnect` from the content script, on a `chrome.alarms` tick (30 s), and after a close via exponential backoff (1 s → 2 s → 4 s … capped at 30 s, reset on open). Only one WebSocket at a time; if a socket is CONNECTING or OPEN, do nothing. If `ws` exists but is CLOSING/CLOSED, drop it and dial again.
- **AUTH_HEADERS:** on `ws.open`, immediately `chrome.cookies.getAll({ domain: 'youtube.com' })` and send `{ type: 'AUTH_HEADERS', payload: { headers: cookies.map(c => `${c.name}=${c.value}`).join('; ') } }`. Re-send when `chrome.cookies.onChanged` fires for a youtube.com cookie (debounced ~2 s), and on a 10-minute timer while the socket is open (well under the server's 1 h cookie TTL). If the cookie list is empty, still send nothing (or send the empty header so the server broadcasts `UNAUTHENTICATED`)? **Decision: skip sending when empty, log a warning** — the server's `CookieManager` would reject an empty header anyway and the popup can show "not signed in". (Builder call: either is acceptable; skipping avoids a noisy broadcast.)
- **STATE_UPDATE:** on every content-script `STATE_UPDATE`, store `cachedFlatState`, translate it with the pure translator (`translateState(flat)` → `{ track, playback, feedback }`), and if the socket is OPEN and the serialized payload differs from the last sent one, send `{ type: 'STATE_UPDATE', payload }`. On reconnect, resend the current translated state immediately after `AUTH_HEADERS` (the server keeps old state, but a fresh push keeps everything consistent).
- **COMMAND:** on incoming `{ type: 'COMMAND', command, payload }`, forward `{ type: 'COMMAND', command, payload }` to `contentPort` if it exists; otherwise drop and log. Ignore all other message types (log at debug/warn for `ERROR`).
- **content port:** `chrome.runtime.onConnect` for `ytm-remote-cs`; on connect set `contentPort`, replace the previous one if any, and ask the content script to send a fresh state (the content script already sends one on connect). On disconnect, clear `contentPort` only if it is still the same port.
- **WebSocket events:** on `close` or `error` → schedule reconnect with backoff, keep `cachedFlatState`; the popup light goes yellow/red accordingly.
- **Phone presence:** poll `GET <serverOrigin>/api/health` every 5 s while the SW is awake (and once on WS open); `phoneConnected = (health.mobiles ?? 0) > 0`. Store `serverReachable`. (Global count is fine: one desktop user, one room. Per-room push would need a new server→extension message; deliberately avoided in this phase.)
- **Pairing URLs:** fetch `GET <serverOrigin>/api/pairing` on SW start, on popup request, and every health poll tick (cheap, local); cache `pairingUrls: string[]` = `serverUrls`. If the call fails, `pairingUrls = []` and the popup shows no QR with a hint.
- **`chrome.runtime.onMessage` handlers:**
  - `GET_STATUS` → `{ wsConnected, serverUrl, roomId, ytmConnected: contentPort !== null, phoneConnected, pairingUrls, lastState: cachedFlatState }`. Keep `isConnected` as an alias of `wsConnected` for compatibility with the current popup code; popup is updated to read the new names where it cares.
  - `CONTENT_SCRIPT_STATE` (fallback path) → accept payload as flat state, store, translate, publish, `{ received: true }` (kept for safety, the content script no longer relies on it).
  - `REFRESH_PAIRING` → re-fetch pairing URLs, respond `{ pairingUrls }`.
- **Alarms:** `chrome.alarms.create('ytm-keepalive', { periodInMinutes: 0.5 })`; `onAlarm` → `ensureConnected()`, cookie refresh if due, health poll. Requires `alarms` permission.
- **Remove:** Paho `importScripts`, all broker constants/logic, `WEB_APP_URL`, the 15 s MQTT keep-alive and 5 s phone-timeout intervals (replaced by the above).

### 3. Extension: pure helpers (`extension/lib/`)

Two new plain-JS files, loaded by the SW with `importScripts('lib/…')` (classic service worker, keeps the existing setup) and loadable in Node tests:

- `extension/lib/translator.js` — exports (via `globalThis.YtmTranslator` and `module.exports` when present):
  - `translateState(flat)` → `{ track, playback, feedback }` per the mapping table below.
  - `buildPairingUrl(serverUrl, roomId)` → `http://<host>:<port>/#room=<roomId>` (strip trailing slash, always append `/#room=`+roomId). Used by popup/test.
  - `buildCookieHeader(cookies)` → `"name=value; …"` skipping empties.
  - `wsUrlFor(serverUrl, roomId)` → `ws://…/ws/control?role=extension&roomId=<roomId>`.
- `extension/lib/commands.js` — exports `commandToLocation(command, payload)` → `{ url } | null` for navigation commands (the content script uses it for `play_track` / `play_playlist` / `play_radio`), and `nextRepeatClicks(currentMode, targetMode)` → number of clicks (0–3) for the repeat cycle, `repeatModeFromAria(ariaLabel, pressed)` parsing. Pure, testable.

`extension/lib/paho-mqtt.js` is deleted. `extension/lib/qrcode.min.js` stays (popup only).

### 4. Extension: content script (`extension/content.js`)

**Collection (every 500 ms + on events):**

- Extract the current flat state as today, plus:
  - `videoId`: fallback chain, first hit wins:
    1. `new URL(location.href).searchParams.get('v')` (if non-empty and page is a watch view — i.e. `v` present).
    2. Anchor inside `ytmusic-player-bar` whose `href` contains `watch?v=` (title link / thumbnail link): parse `v` from `new URL(href, location.origin).searchParams`.
    3. `video` element's `src` is not usable (blob/googlevideo media URL) — skip.
    4. Any `a[href*="watch?v="]` inside `ytmusic-player` (player page) if it matches the current title? Keep it simple: use the first `ytmusic-player-bar a[href*="watch?v="]`.
    5. Otherwise `null`.
  - `hasMedia` becomes: `!!(video && (title || video.currentTime > 0 || !video.paused)) || !!videoId` — no longer true just because a `<video>` element exists with the placeholder title. (Builder may refine; the translator relies on `videoId` + non-placeholder title to decide `track`.)
- `title` remains `'No track playing'` when there is nothing (keeps the popup's check and the translator's sentinel in one place); the translator treats that sentinel and empty `videoId` as no track.

**Publishing:** unchanged mechanics: `sendStateUpdate(force)` diffs `JSON.stringify` against the last sent, posts `{type:'STATE_UPDATE', payload: flat}` on the port, falls back to `chrome.runtime.sendMessage({action:'CONTENT_SCRIPT_STATE', payload})` if the port is gone. On port (re)connect send `sendStateUpdate(true)` immediately.

**Listeners:** attach `play, pause, seeked, volumechange, durationchange, ratechange` (plus `loadedmetadata`, `ended`) to the `<video>` element **once**; keep a `WeakSet`/reference to the element the listeners were attached to; if `getVideoElement()` returns a different element (SPA swap / ad → content), attach to the new one. Never re-attach to the same element. The 500 ms interval keeps calling `sendStateUpdate(false)` for time/progress and DOM-driven changes (like button, shuffle, repeat, track change).

**Remove** the `chrome.runtime.onMessage` fallback command listener: commands arrive only through the port (the SW always posts to the port when it exists). Wait — if the SW never uses `chrome.tabs.sendMessage`, removing is safe; keep the port as the single command channel.

**Command handling** — `handleCommand(command, payload)`:

| Command | Payload | Action |
|---|---|---|
| `toggle_play` | `{}` | Click `#play-pause-button` (existing selector chain); fallback `video.paused ? video.play() : video.pause()`. |
| `play` | `{}` | Idempotent: only if `video && video.paused` (or button aria-pressed/label says play) click the play button, else `video.play()`. |
| `pause` | `{}` | Idempotent: only if `video && !video.paused` click the pause button, else `video.pause()`. |
| `next` / `prev` | `{}` | Existing next/prev button selectors; no-op if missing. |
| `seek` | `{positionMs, time?}` | `seconds = typeof payload.time === 'number' ? payload.time : payload.positionMs / 1000`; clamp to `[0, video.duration]` when duration is finite; `video.currentTime = seconds`. |
| `volume` | `{volume}` | Clamp 0–1; `video.volume = vol`; `video.muted = vol === 0`. |
| `mute` | `{muted:boolean}` | `video.muted = !!payload.muted` (idempotent; does not change `volume`). |
| `like` / `dislike` | `{videoId?}` | If `payload.videoId` is a string and current `extractState().videoId` is a string and they differ → no-op (stale command). Otherwise click the like/dislike button (existing selectors). Toggle semantics (the server's `LIKE`/`DISLIKE` are toggles); the resulting state is reported by the refresh. |
| `shuffle` | `{enabled:boolean}` | Read current `aria-pressed` of the player-bar `.shuffle` button; click only when `current !== enabled`; no-op if the button is missing. |
| `repeat` | `{mode}` | Read current mode via `repeatModeFromAria` (same logic as `extractState`); compute clicks via `nextRepeatClicks(current, mode)` (cycle order `NONE → ALL → ONE → NONE`); click the `.repeat` button that many times. No-op if button missing. |
| `play_track` | `{videoId, playlistId?, index?}` | `navigation = commandToLocation('play_track', payload)` → `https://music.youtube.com/watch?v=<videoId>` and, when `playlistId` is a non-empty string, `&list=<playlistId>`. Navigate: `location.assign(url)`. |
| `play_playlist` | `{playlistId, shuffle?, index?}` | `https://music.youtube.com/playlist?list=<playlistId>`. `shuffle` and `index` cannot be expressed by URL navigation and are ignored in this increment (documented limitation; do not simulate clicks). |
| `play_radio` | `{videoId}` | `https://music.youtube.com/watch?v=<videoId>&list=RDAMVM<videoId>` (YT Music "Mix"/radio list id). |
| anything else | — | Log and ignore. |

All commands end with `setTimeout(() => sendStateUpdate(true), 150)` as today so the phone sees the result quickly. Navigation commands reload the tab; the re-injected content script reconnects the port and sends fresh state on its own (the SW's content port is replaced).

### 5. State mapping table (flat → contract)

Translator input is the content script's flat state: `{title, artist, album, artwork, videoId, currentTime (s), duration (s), isPlaying, volume (0–1), isMuted, isLiked, isDisliked, isShuffle, repeatMode ('NONE'|'ONE'|'ALL'), hasMedia}`.

`track`:
- If `videoId` is a non-empty string AND `title` is non-empty AND `title !== 'No track playing'`:
  ```
  {
    videoId,
    title,
    artists: artist ? [{ name: artist }] : [],
    album: album ? { name: album } : null,
    thumbnails: artwork ? [{ url: artwork }] : [],
    durationSeconds: Number.isFinite(duration) && duration > 0 ? Math.round(duration) : undefined (omit key when absent)
  }
  ```
- Else `null`.

`playback` (always present when a track exists; also sent when no track, since volume/mute/shuffle/repeat are still real):
```
{
  isPlaying: !!flat.isPlaying,
  positionMs: Math.max(0, Math.round((flat.currentTime || 0) * 1000)),
  volume: clamp01(flat.volume ?? 1),
  muted: !!flat.isMuted,
  shuffle: !!flat.isShuffle,
  repeatMode: ['NONE','ONE','ALL'].includes(flat.repeatMode) ? flat.repeatMode : 'NONE'
}
```

`feedback`:
```
{ likeStatus: flat.isLiked ? 'LIKE' : flat.isDisliked ? 'DISLIKE' : 'INDIFFERENT' }
```

`queue`: **omitted** from the payload (server `toStatePatch` leaves the stored queue untouched).

The resulting payload `{ track, playback, feedback }` is sent verbatim as `STATE_UPDATE.payload`. This satisfies `toStatePatch`: `track` is `null` or has a string `videoId`; `playback` and `feedback` are plain objects; `queue` is absent.

### 6. Extension: popup (`extension/popup/popup.js`)

- `renderQR(pairingUrl, roomId)`: builds `buildPairingUrl(pairingUrl, roomId)` from the first entry of `status.pairingUrls`; guard on the full string (`renderedQrUrl`), not just roomId, so a network change re-renders. If no pairing URL: clear/hide the canvas and show text "Start the local server on this PC" in the card hint.
- `updateStatus(status)`:
  - `!status.ytmConnected` → red, "YouTube Music is not open" (unchanged).
  - else if `!status.wsConnected` → red, "Server not reachable" (new; `wsConnected` false).
  - else if `!status.phoneConnected` → yellow, "Not connected" (unchanged wording).
  - else green, "Connected".
- Mini player: reads `status.lastState` flat shape exactly as today (`title`, `artist`, `artwork`), keeping the `!== 'No track playing'` check.
- A small secondary line under the status shows the server URL (`status.serverUrl`) so the user can see what it is dialing; builder may style it after the existing hint text.
- `openYtmBtn` unchanged.
- Polling and `GET_STATUS` unchanged at 1500 ms. Optionally ping `REFRESH_PAIRING` when `pairingUrls` is empty; builder call.
- Remove `WEB_APP_URL`.

### 7. Extension: manifest (`extension/manifest.json`)

- `version`: `2.0.0`; description updated ("Control desktop YouTube Music from the YT Music Remote app on your local network").
- `permissions`: `["storage", "tabs", "cookies", "alarms"]`.
- `host_permissions`: `["https://music.youtube.com/*", "https://*.youtube.com/*", "http://127.0.0.1/*", "http://localhost/*"]`. Drop the two broker hosts; `https://*.youtube.com/*` is what lets `chrome.cookies.getAll({domain:'youtube.com'})` read the `.youtube.com` cookies; the two loopback patterns cover `fetch()` to `/api/pairing` and `/api/health`.
- `minimum_chrome_version`: `"116"`.
- `background.service_worker`: `"background.js"` (classic, not a module, since it uses `importScripts`).
- Content script unchanged (`https://music.youtube.com/*`, `content.js`, `document_idle`).

### 8. Server: `GET /api/pairing`

New file `server/src/routes/pairing.ts` (in the server worktree / merged main), same shape as `routes/health.ts`:

```
export interface PairingReport { serverUrls: string[] }
export function createPairingRouter(deps: AppDeps, options?: { networkInterfaces?: () => NodeJS.Dict<os.NetworkInterfaceInfo[]> }): Router
```

- `router.get('/', …)` returns `200 { serverUrls }`.
- Enumerate `os.networkInterfaces()` (default; injectable for tests). For each interface, for each address: keep `address.family === 'IPv4'` (handle the numeric `4` too, for older typings) and `!address.internal`. URL = `http://${address}:${deps.config.port}`. Deduplicate, preserve interface order.
- No cookies, no auth, no Python. Always 200 (empty array when the machine has no LAN address).
- Mount in `app.ts` next to the other routers: `app.use('/api/pairing', createPairingRouter(deps));` (lazily required like the others, after `deps` exists).
- No change to `extension-handler.ts`, `control-server.ts`, `message-types.ts`, `config.ts`. Protocol untouched.
- Tests: `server/tests/integration/pairing.test.ts` — happy path with injected fake interfaces (one internal IPv4, one external IPv4 `192.168.1.50`, one IPv6 external, one external IPv4 `10.0.0.7` → `["http://192.168.1.50:8765", "http://10.0.0.7:8765"]`); respects `config.port` (e.g. 9000); empty interfaces → `{serverUrls: []}`; route works with no cookies (HTTP 200, not 401).

### 9. What stays the same

- Room id generation and storage key `roomId`.
- Content-script → SW port name `ytm-remote-cs`, message type names `STATE_UPDATE`, `COMMAND`.
- `GET_STATUS` request name; popup element ids and styling.
- QR payload shape `http://<ip>:<port>/#room=ytm_xxxxxx` — the same shape Android's pairing parser is planned to accept.
- `web-app/`, MQTT server dependencies and old tests are untouched (legacy cleanup is a separate housekeeping task).

---

## What's Left to the Builder

- Service worker file layout and whether helpers are classic `importScripts` scripts with UMD tails or ES modules (MV3 SW supports `"type": "module"`, but `importScripts` is simplest for tests); choose a Node test runner that needs no new bundled extension tooling — the repo already has jest 29 + ts-jest in the server package, a plain `node --test` script for the extension helpers, or a tiny jest project alongside; pick one and wire it into the plan.
- How the service worker's timers and alarms are structured so the SW can be tested (extract pure parts; the WS/cookie orchestration is covered by manual/integration probing like the server's WS probe).
- Exact current YouTube Music DOM selectors for like/dislike/shuffle/repeat/queue-free controls: the existing selectors are the baseline; verify against the live desktop page and keep fallbacks. Do not invent selectors for queue.
- Parsing `repeat` aria-label: existing logic (`includes('one')` → ONE, `includes('all')` or `aria-pressed=true` → ALL, else NONE) is the baseline; refine from the live page if the label text differs (e.g. "Repeat playlist"/"Repeat all"/"Repeat one").
- Backoff constants, alarm period, health poll cadence (proposed: 1 s → 30 s backoff, 30 s alarm, 5 s health poll).
- Whether to send an empty `AUTH_HEADERS` when no youtube.com cookies exist (proposed: skip + warn).
- Popup layout for the new "server not reachable" red state and the server URL line; whether to cycle through multiple `serverUrls` in the QR.
- Exact `play_radio` URL form to use for YT Music mixes (`&list=RDAMVM<videoId>` is the known form; verify live and adjust if YTM redirects).
- Whether `durationSeconds` should also be sent on `track` or left out entirely (schema accepts optional `durationSeconds`; popup/Android handle both) — proposed: include when known.
- Test file names and the task breakdown for the plan.
