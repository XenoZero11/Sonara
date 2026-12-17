# Server API Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Build Node.js + Python bridge server implementing the OpenAPI spec for YT Music Native Android app.

**Architecture:** Express.js (REST + WebSocket) + Python subprocess (`ytmusicapi`) for YouTube Music internal API. Chrome extension provides auth cookies via WebSocket.

**Tech Stack:** Node.js 20+, Express 4, `ws` (WebSocket), `ytmusicapi` (Python 3.11+), `paho-mqtt` (for legacy extension support during transition)

**Verified on this machine:** Node `v26.14.0`, npm `11.21.3`, Python `3.14.11` (Microsoft Store build at `C:\Users\davai\AppData\Local\Python\pythoncore-3.14-64`), `ytmusicapi==1.12.4` **already installed**. The Python executable on PATH is `python`, not `python3` — default `PYTHON_PATH` must be `python` on Windows.

**Spec:** `docs/superpowers/specs/2026-12-17-ytmusic-native-api-contract.md`

---

## Global Constraints

- **Port:** 8765 (HTTP + WS on same port)
- **Cookie Format:** Raw `Cookie` header from extension → passed to Python bridge
- **Python Bridge:** Stdin/Stdout JSON RPC (one process, reused)
- **WebSocket Heartbeat:** Ping/Pong every 8s; disconnect after 20s silence
- **CORS:** Allow all origins (LAN only)
- **Logging:** Structured JSON to stdout (timestamp, level, component, message)
- **Graceful Shutdown:** SIGTERM → close WS connections → kill Python process → exit

---

## Review Focus

| Input / Condition | Expected Behavior | Test Location |
|-------------------|-------------------|---------------|
| Expired/invalid cookies from extension | Return 401 on REST, ERROR on WS; request fresh cookies | Task 3, Task 7 |
| ytmusicapi Python process crashes | Auto-restart within 2s; queue pending requests | Task 4 |
| WebSocket mobile client disconnects mid-command | Command acknowledged or rejected; no orphan state | Task 6 |
| Stream URL expires (403 from Googlevideo) | Re-fetch via ytmusicapi; return new URL | Task 5 |
| Concurrent mobile + extension connections | Both receive STATE updates; commands from either work | Task 6, Task 7 |

---

## File Structure

```
server/
├── package.json
├── tsconfig.json
├── src/
│   ├── index.ts                 # Entry point
│   ├── config.ts                # Env config
│   ├── python-bridge.ts         # Python subprocess manager
│   ├── routes/
│   │   ├── search.ts            # GET /api/search
│   │   ├── library.ts           # GET /api/library/*
│   │   ├── playback.ts          # GET /api/playback/*
│   │   ├── playlists.ts         # POST/DELETE/PATCH /api/playlists/*
│   │   └── health.ts            # GET /health
│   ├── ws/
│   │   ├── control-server.ts    # WebSocket server (/ws/control)
│   │   ├── message-types.ts     # Type definitions
│   │   ├── mobile-handler.ts    # Mobile client messages
│   │   ├── extension-handler.ts # Extension client messages
│   │   └── state-broadcaster.ts # Broadcast STATE to all clients
│   ├── auth/
│   │   └── cookie-manager.ts    # Store/validate cookies
│   └── utils/
│       ├── logger.ts
│       └── errors.ts
├── python/
│   ├── ytmusic_bridge.py        # ytmusicapi wrapper (stdin/stdout JSON)
│   └── requirements.txt
└── tests/
    ├── unit/
    │   ├── python-bridge.test.ts
    │   ├── cookie-manager.test.ts
    │   └── state-broadcaster.test.ts
    └── integration/
        ├── search.test.ts
        ├── library.test.ts
        ├── playback.test.ts
        ├── playlists.test.ts
        └── ws-control.test.ts
```

---

## Task 1: Project Scaffold & Config

**Files:**
- Create: `server/package.json`
- Create: `server/tsconfig.json`
- Create: `server/src/config.ts`
- Create: `server/python/requirements.txt`

**Interfaces:**
- Produces: `config` object with `port`, `pythonPath`, `cookieTtlMs`, `wsPingIntervalMs`

- [x] **Step 1: Write failing test for config loading**

```typescript
// tests/unit/config.test.ts
import { loadConfig } from '../src/config';
test('loads config from env with defaults', () => {
  process.env.PORT = '9999';
  const cfg = loadConfig();
  expect(cfg.port).toBe(9999);
  expect(cfg.pythonPath).toBe('python');
  expect(cfg.wsPingIntervalMs).toBe(8000);
});
```

- [x] **Step 2: Run test to verify it fails**

Run: `npm test -- tests/unit/config.test.ts`
Expected: FAIL (module not found)

- [x] **Step 3: Implement config.ts + package.json + tsconfig.json**

```typescript
// src/config.ts
export interface Config {
  port: number;
  pythonPath: string;
  cookieTtlMs: number;
  wsPingIntervalMs: number;
  wsPongTimeoutMs: number;
  logLevel: string;
}
export function loadConfig(): Config {
  return {
    port: parseInt(process.env.PORT || '8765', 10),
    pythonPath: process.env.PYTHON_PATH || 'python',
    cookieTtlMs: parseInt(process.env.COOKIE_TTL_MS || '3600000', 10),
    wsPingIntervalMs: parseInt(process.env.WS_PING_INTERVAL_MS || '8000', 10),
    wsPongTimeoutMs: parseInt(process.env.WS_PONG_TIMEOUT_MS || '20000', 10),
    logLevel: process.env.LOG_LEVEL || 'info',
  };
}
```

- [x] **Step 4: Run test to verify it passes**

Run: `npm test -- tests/unit/config.test.ts`
Expected: PASS

- [x] **Step 5: Commit**

```bash
git add server/package.json server/tsconfig.json server/src/config.ts server/python/requirements.txt tests/unit/config.test.ts
git commit -m "feat(server): scaffold project with config"
```

---

## Task 2: Logger & Error Utilities

**Files:**
- Create: `server/src/utils/logger.ts`
- Create: `server/src/utils/errors.ts`

**Interfaces:**
- Produces: `logger` (info, warn, error, debug), `AppError` class with `code`, `statusCode`

- [x] **Step 1: Write failing test**

```typescript
// tests/unit/logger.test.ts
import { createLogger } from '../src/utils/logger';
test('logger outputs JSON with timestamp', () => {
  const logs: string[] = [];
  const logger = createLogger({ write: (msg) => logs.push(msg) });
  logger.info('test', { key: 'value' });
  const parsed = JSON.parse(logs[0]);
  expect(parsed.level).toBe('info');
  expect(parsed.message).toBe('test');
  expect(parsed.key).toBe('value');
  expect(parsed.timestamp).toBeDefined();
});
```

- [x] **Step 2: Run test → FAIL**

- [x] **Step 3: Implement logger.ts + errors.ts**

```typescript
// src/utils/logger.ts
export interface Logger {
  info: (msg: string, meta?: Record<string, unknown>) => void;
  warn: (msg: string, meta?: Record<string, unknown>) => void;
  error: (msg: string, meta?: Record<string, unknown>) => void;
  debug: (msg: string, meta?: Record<string, unknown>) => void;
}
export function createLogger(opts?: { write?: (msg: string) => void }): Logger { ... }
```

```typescript
// src/utils/errors.ts
export class AppError extends Error {
  constructor(public code: string, public statusCode: number, message: string, public details?: unknown) {
    super(message);
    this.name = 'AppError';
  }
}
export const ErrorCodes = {
  UNAUTHENTICATED: 'UNAUTHENTICATED',
  RATE_LIMITED: 'RATE_LIMITED',
  TRACK_UNAVAILABLE: 'TRACK_UNAVAILABLE',
  PLAYLIST_NOT_FOUND: 'PLAYLIST_NOT_FOUND',
  INTERNAL_ERROR: 'INTERNAL_ERROR',
} as const;
```

- [x] **Step 4: Run test → PASS**

- [x] **Step 5: Commit**

---

## Task 3: Cookie Manager

**Files:**
- Create: `server/src/auth/cookie-manager.ts`
- Test: `tests/unit/cookie-manager.test.ts`

**Interfaces:**
- Consumes: `Config` (cookieTtlMs)
- Produces: `CookieManager` class with `setCookies(headers: string)`, `getCookies(): string | null`, `isValid(): boolean`

- [x] **Step 1: Write failing test**

```typescript
// tests/unit/cookie-manager.test.ts
import { CookieManager } from '../src/auth/cookie-manager';
test('stores and returns cookie header', () => {
  const mgr = new CookieManager(3600000);
  mgr.setCookies('SID=abc; HSID=def');
  expect(mgr.getCookies()).toBe('SID=abc; HSID=def');
  expect(mgr.isValid()).toBe(true);
});
test('expires after TTL', () => {
  const mgr = new CookieManager(1); // 1ms
  mgr.setCookies('SID=abc');
  setTimeout(() => expect(mgr.isValid()).toBe(false), 5);
});
```

- [x] **Step 2: Run test → FAIL**

- [x] **Step 3: Implement cookie-manager.ts**

```typescript
// src/auth/cookie-manager.ts
export class CookieManager {
  private cookies: string | null = null;
  private expiresAt = 0;
  constructor(private ttlMs: number) {}
  setCookies(header: string) { this.cookies = header; this.expiresAt = Date.now() + this.ttlMs; }
  getCookies(): string | null { return this.isValid() ? this.cookies : null; }
  isValid(): boolean { return this.cookies !== null && Date.now() < this.expiresAt; }
  clear() { this.cookies = null; this.expiresAt = 0; }
}
```

- [x] **Step 4: Run test → PASS**

- [x] **Step 5: Commit**

---

## Task 4: Python Bridge (ytmusicapi Wrapper)

**Files:**
- Create: `server/python/ytmusic_bridge.py`
- Create: `server/src/python-bridge.ts`
- Test: `tests/unit/python-bridge.test.ts`

**Interfaces:**
- Consumes: `Config` (pythonPath), `CookieManager`
- Produces: `PythonBridge` class with methods matching REST endpoints

**Python Bridge Protocol (JSON Lines over stdin/stdout):**

```python
# Request: {"method": "search", "params": {"query": "...", "filter": "songs", "limit": 20}, "id": 1}
# Response: {"result": [...], "id": 1} or {"error": {"code": "...", "message": "..."}, "id": 1}
```

**Methods:** `search`, `get_liked_songs`, `get_library_playlists`, `get_playlist`, `get_stream_url`, `get_watch_playlist`, `create_playlist`, `add_playlist_items`, `remove_playlist_items`, `reorder_playlist`, `get_artist`, `get_album`, `get_home`, `get_search_suggestions`

- [x] **Step 1: Write failing test (mock Python process)**

```typescript
// tests/unit/python-bridge.test.ts
import { PythonBridge } from '../src/python-bridge';
test('search returns tracks', async () => {
  const bridge = new PythonBridge({ pythonPath: 'echo', cookieManager: mockCookieMgr });
  // Mock: spawn returns a process that echoes back valid JSON for search
  const result = await bridge.search('test', 'songs', 20);
  expect(result.results).toBeDefined();
  expect(Array.isArray(result.results)).toBe(true);
});
```

- [x] **Step 2: Run test → FAIL**

- [x] **Step 3: Implement python-bridge.ts + ytmusic_bridge.py**

Key implementation points:
- TypeScript: `spawn(pythonPath, ['ytmusic_bridge.py'])`, line-delimited JSON, request/response correlation via `id`
- Python: `ytmusicapi.YTMusic(headers_auth)`, implement all methods, handle errors, stdout.flush()

- [x] **Step 4: Run test → PASS**

- [x] **Step 5: Commit**

---

## Task 5: REST Routes — Search & Library

**Files:**
- Create: `server/src/routes/search.ts`
- Create: `server/src/routes/library.ts`
- Test: `tests/integration/search.test.ts`, `tests/integration/library.test.ts`

**Interfaces:**
- Consumes: `PythonBridge`, `CookieManager`, Express `Request/Response`
- Produces: Route handlers for `GET /api/search`, `GET /api/library/liked-songs`, `GET /api/library/playlists`, `GET /api/library/playlists/:playlistId`

- [x] **Step 1: Write failing integration test (mock PythonBridge)**

```typescript
// tests/integration/search.test.ts
test('GET /api/search?q=test&filter=songs returns 200 with results', async () => {
  const res = await request(app).get('/api/search').query({ q: 'test', filter: 'songs' });
  expect(res.status).toBe(200);
  expect(res.body.results).toBeDefined();
});
```

- [x] **Step 2: Run test → FAIL**

- [x] **Step 3: Implement search.ts + library.ts**

```typescript
// src/routes/search.ts
router.get('/search', async (req, res, next) => {
  const cookies = cookieManager.getCookies();
  if (!cookies) throw new AppError('UNAUTHENTICATED', 401, 'No valid cookies');
  const { q, filter = 'songs', limit = 20, page = 1 } = req.query;
  const result = await pythonBridge.search(q as string, filter as string, Number(limit), Number(page));
  res.json(result);
});
```

- [x] **Step 4: Run test → PASS**

- [x] **Step 5: Commit**

---

## Task 6: REST Routes — Playback & Stream

**Files:**
- Create: `server/src/routes/playback.ts`
- Test: `tests/integration/playback.test.ts`

**Interfaces:**
- Consumes: `PythonBridge`, `CookieManager`
- Produces: `GET /api/playback/stream/:videoId`, `GET /api/playback/watch-playlist`

- [ ] **Step 1: Write failing test**

```typescript
test('GET /api/playback/stream/:videoId returns signed URL', async () => {
  const res = await request(app).get('/api/playback/stream/dQw4w9WgXcQ');
  expect(res.status).toBe(200);
  expect(res.body.url).toContain('googlevideo.com');
  expect(res.body.expiresIn).toBeGreaterThan(0);
});
```

- [ ] **Step 2: Run test → FAIL**

- [ ] **Step 3: Implement playback.ts**

```typescript
// src/routes/playback.ts
router.get('/playback/stream/:videoId', async (req, res, next) => {
  const cookies = cookieManager.getCookies();
  if (!cookies) throw new AppError('UNAUTHENTICATED', 401, 'No valid cookies');
  const { videoId } = req.params;
  const result = await pythonBridge.getStreamUrl(videoId, cookies);
  res.json(result);
});
router.get('/playback/watch-playlist', async (req, res, next) => { ... });
```

- [ ] **Step 4: Run test → PASS**

- [ ] **Step 5: Commit**

---

## Task 7: REST Routes — Playlist CRUD

**Files:**
- Create: `server/src/routes/playlists.ts`
- Test: `tests/integration/playlists.test.ts`

**Interfaces:**
- Consumes: `PythonBridge`, `CookieManager`
- Produces: `POST /api/playlists`, `POST /api/playlists/:id/tracks`, `DELETE /api/playlists/:id/tracks`, `PATCH /api/playlists/:id/reorder`

- [ ] **Step 1: Write failing test**

```typescript
test('POST /api/playlists creates playlist', async () => {
  const res = await request(app).post('/api/playlists').send({ title: 'Test', privacyStatus: 'PRIVATE' });
  expect(res.status).toBe(201);
  expect(res.body.playlistId).toBeDefined();
});
```

- [ ] **Step 2: Run test → FAIL**

- [ ] **Step 3: Implement playlists.ts**

All mutating endpoints require valid cookies → 401 if missing.

- [ ] **Step 4: Run test → PASS**

- [ ] **Step 5: Commit**

---

## Task 8: WebSocket Server — Core & Connection Management

**Files:**
- Create: `server/src/ws/control-server.ts`
- Create: `server/src/ws/message-types.ts`
- Test: `tests/integration/ws-control.test.ts`

**Interfaces:**
- Consumes: `Config`, `CookieManager`, `StateBroadcaster` (Task 9)
- Produces: `ControlServer` class with `start(httpServer)`, handles `/ws/control` upgrade

**Connection Logic:**
- Parse `role` (mobile/extension) and `roomId` from query
- Extension: store cookie via `AUTH_HEADERS` message
- Mobile: join room, receive STATE broadcasts
- Ping/Pong every 8s; disconnect on 20s timeout

- [ ] **Step 1: Write failing test**

```typescript
test('mobile client connects and receives STATE', async () => {
  const ws = new WebSocket('ws://localhost:8765/ws/control?role=mobile&roomId=ytm_abc123');
  await waitForMessage(ws, 'STATE');
  expect(lastState).toBeDefined();
});
```

- [ ] **Step 2: Run test → FAIL**

- [ ] **Step 3: Implement control-server.ts + message-types.ts**

Use `ws` library. Maintain `Map<roomId, { extension?: WebSocket, mobiles: Set<WebSocket> }>`.

- [ ] **Step 4: Run test → PASS**

- [ ] **Step 5: Commit**

---

## Task 9: WebSocket — Mobile Handler (Commands → Extension)

**Files:**
- Create: `server/src/ws/mobile-handler.ts`
- Test: `tests/integration/ws-control.test.ts` (extend)

**Interfaces:**
- Consumes: `ControlServer` room state, `ExtensionHandler` (Task 10)
- Produces: Message handlers for `PLAY`, `PAUSE`, `NEXT`, `PREVIOUS`, `SEEK`, `SET_VOLUME`, `SET_MUTED`, `SET_SHUFFLE`, `SET_REPEAT`, `PLAY_TRACK`, `PLAY_PLAYLIST`, `PLAY_RADIO`, `LIKE`, `DISLIKE`, `REQUEST_STATE`, `PING`

- [ ] **Step 1: Write failing test**

```typescript
test('mobile PLAY command forwards to extension', async () => {
  const extWs = connectExtension(); // mock
  const mobWs = connectMobile();
  mobWs.send(JSON.stringify({ type: 'PLAY', payload: {} }));
  const msg = await waitForExtensionMessage(extWs);
  expect(msg.type).toBe('COMMAND');
  expect(msg.command).toBe('toggle_play');
});
```

- [ ] **Step 2: Run test → FAIL**

- [ ] **Step 3: Implement mobile-handler.ts**

Validate payload, forward to extension WebSocket in same room.

- [ ] **Step 4: Run test → PASS**

- [ ] **Step 5: Commit**

---

## Task 10: WebSocket — Extension Handler (Auth + State Ingest)

**Files:**
- Create: `server/src/ws/extension-handler.ts`
- Test: `tests/integration/ws-control.test.ts` (extend)

**Interfaces:**
- Consumes: `ControlServer`, `CookieManager`, `StateBroadcaster`
- Produces: Handlers for `AUTH_HEADERS`, `STATE_UPDATE` (from content script via extension), `PHONE_CONNECTED`, `PHONE_DISCONNECTED`

- [ ] **Step 1: Write failing test**

```typescript
test('extension AUTH_HEADERS updates cookie manager', async () => {
  const extWs = connectExtension();
  extWs.send(JSON.stringify({ type: 'AUTH_HEADERS', payload: { headers: 'SID=abc' } }));
  expect(cookieManager.getCookies()).toBe('SID=abc');
});
test('extension STATE_UPDATE broadcasts to mobiles', async () => {
  const extWs = connectExtension();
  const mobWs = connectMobile();
  extWs.send(JSON.stringify({ type: 'STATE_UPDATE', payload: { track: {...}, playback: {...} } }));
  const msg = await waitForMessage(mobWs, 'STATE');
  expect(msg.payload.track).toBeDefined();
});
```

- [ ] **Step 2: Run test → FAIL**

- [ ] **Step 3: Implement extension-handler.ts**

Store cookies on `AUTH_HEADERS`. On `STATE_UPDATE` → call `StateBroadcaster.broadcast(roomId, state)`.

- [ ] **Step 4: Run test → PASS**

- [ ] **Step 5: Commit**

---

## Task 11: State Broadcaster

**Files:**
- Create: `server/src/ws/state-broadcaster.ts`
- Test: `tests/unit/state-broadcaster.test.ts`

**Interfaces:**
- Consumes: `ControlServer` room map
- Produces: `broadcast(roomId, state)`, `broadcastPlaybackUpdate(roomId, partial)`, `broadcastQueueUpdate(roomId, queue)`

- [ ] **Step 1: Write failing test**

```typescript
test('broadcast sends STATE to all mobiles in room', () => {
  const broadcaster = new StateBroadcaster(server.getRooms());
  const mob1 = mockWs(); const mob2 = mockWs();
  server.addMobile('ytm_abc123', mob1);
  server.addMobile('ytm_abc123', mob2);
  broadcaster.broadcast('ytm_abc123', { track: {...}, playback: {...} });
  expect(mob1.sent).toContainEqual(expect.objectContaining({ type: 'STATE' }));
  expect(mob2.sent).toContainEqual(expect.objectContaining({ type: 'STATE' }));
});
```

- [ ] **Step 2: Run test → FAIL**

- [ ] **Step 3: Implement state-broadcaster.ts**

Iterate mobiles in room, send JSON. Handle closed sockets gracefully.

- [ ] **Step 4: Run test → PASS**

- [ ] **Step 5: Commit**

---

## Task 12: Health Check & Graceful Shutdown

**Files:**
- Create: `server/src/routes/health.ts`
- Modify: `server/src/index.ts` (add shutdown handlers)

**Interfaces:**
- Produces: `GET /health` → `{ status: 'ok', uptimeMs, pythonBridge: 'connected'|'disconnected', rooms: number, mobiles: number, extensions: number }`
- Graceful: SIGTERM → stop accepting connections → close all WS → kill Python → exit(0)

- [ ] **Step 1: Write failing test**

```typescript
test('GET /health returns ok with metrics', async () => {
  const res = await request(app).get('/health');
  expect(res.status).toBe(200);
  expect(res.body.status).toBe('ok');
  expect(res.body.uptimeMs).toBeGreaterThan(0);
});
```

- [ ] **Step 2: Run test → FAIL**

- [ ] **Step 3: Implement health.ts + update index.ts**

- [ ] **Step 4: Run test → PASS**

- [ ] **Step 5: Commit**

---

## Task 13: Main Entry Point & Integration

**Files:**
- Modify: `server/src/index.ts`

**Interfaces:**
- Consumes: All above modules
- Produces: Running HTTP+WS server on `config.port`

- [ ] **Step 1: Wire all components in index.ts**

```typescript
// src/index.ts
import express from 'express';
import { createServer } from 'http';
import { loadConfig } from './config';
import { createLogger } from './utils/logger';
import { CookieManager } from './auth/cookie-manager';
import { PythonBridge } from './python-bridge';
import { ControlServer } from './ws/control-server';
import { StateBroadcaster } from './ws/state-broadcaster';
// ... routes
const config = loadConfig();
const logger = createLogger();
const cookieManager = new CookieManager(config.cookieTtlMs);
const pythonBridge = new PythonBridge(config.pythonPath, cookieManager);
const app = express();
const httpServer = createServer(app);
const controlServer = new ControlServer(httpServer, config, cookieManager, pythonBridge);
const stateBroadcaster = new StateBroadcaster(controlServer.getRooms());
// ... mount routes
httpServer.listen(config.port, () => logger.info('Server started', { port: config.port }));
```

- [ ] **Step 2: Manual test — start server, verify health, WS connect**

Run: `npm run dev`
Test: `curl http://localhost:8765/health`, `wscat -c ws://localhost:8765/ws/control?role=mobile&roomId=ytm_test`

- [ ] **Step 3: Commit**

---

## Task 14: End-to-End Integration Test (Optional)

**Files:**
- Create: `tests/integration/e2e.test.ts`

**Scenario:**
1. Start server
2. Connect extension (mock) → send AUTH_HEADERS
3. Connect mobile → verify STATE received
4. Mobile sends PLAY → extension receives COMMAND
5. Extension sends STATE_UPDATE → mobile receives STATE
6. Mobile calls REST `/api/search` → returns results
7. Mobile calls `/api/playback/stream/:videoId` → returns URL

- [ ] **Step 1: Write test**
- [ ] **Step 2: Run → PASS**
- [ ] **Step 3: Commit**

---

## Execution Order Summary

| Task | Depends On | Parallelizable |
|------|------------|----------------|
| 1: Scaffold | — | No (foundation) |
| 2: Logger/Errors | 1 | Yes (after 1) |
| 3: Cookie Manager | 1, 2 | Yes |
| 4: Python Bridge | 1, 2 | Yes |
| 5: Search/Library Routes | 3, 4 | Yes |
| 6: Playback Routes | 3, 4 | Yes |
| 7: Playlist Routes | 3, 4 | Yes |
| 8: WS Core | 1, 2, 3 | No (core) |
| 9: WS Mobile Handler | 8 | Yes |
| 10: WS Extension Handler | 8 | Yes |
| 11: State Broadcaster | 8 | Yes |
| 12: Health/Shutdown | 1 | Yes |
| 13: Main Entry | 5-12 | No (integration) |
| 14: E2E Test | 13 | No |

**Recommended Parallel Groups:** {2,3,4} → {5,6,7} → {9,10,11} → 13 → 14

---

## Definition of Done

- [ ] All unit tests pass (`npm test`)
- [ ] All integration tests pass (`npm test -- --testPathPattern=integration`)
- [ ] Server starts on port 8765
- [ ] `/health` returns 200
- [ ] WebSocket `/ws/control` accepts mobile + extension connections
- [ ] Mobile → Extension command flow works
- [ ] Extension → Mobile state broadcast works
- [ ] REST endpoints return correct shapes per OpenAPI spec
- [ ] Python bridge handles all methods without crashing
- [ ] Graceful shutdown on SIGTERM