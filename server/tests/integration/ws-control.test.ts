import http from 'http';
import type { AddressInfo } from 'net';
import { WebSocket, type RawData } from 'ws';
import { loadConfig } from '../../src/config';
import { ControlServer } from '../../src/ws/control-server';
import { StateStore } from '../../src/ws/state-store';
import { silentLogger } from './helpers';

interface WsHarness {
  server: http.Server;
  control: ControlServer;
  stateStore: StateStore;
  url: (query: string) => string;
  close: () => Promise<void>;
}

/**
 * Binds a real HTTP server on port 0 and attaches the control server, the way
 * index.ts will. Port 0 keeps the suite away from a running dev server on 8765.
 */
async function makeWsHarness(options: { pingIntervalMs?: number; pongTimeoutMs?: number } = {}): Promise<WsHarness> {
  const config = {
    ...loadConfig(),
    port: 0,
    wsPingIntervalMs: options.pingIntervalMs ?? 60_000,
    wsPongTimeoutMs: options.pongTimeoutMs ?? 120_000,
  };
  const stateStore = new StateStore();
  const server = http.createServer();
  const control = new ControlServer({ config, logger: silentLogger, stateStore });
  control.start(server);

  await new Promise<void>((resolve) => server.listen(0, '127.0.0.1', resolve));
  const port = (server.address() as AddressInfo).port;

  return {
    server,
    control,
    stateStore,
    url: (query: string) => `ws://127.0.0.1:${port}/ws/control?${query}`,
    close: async () => {
      await control.close();
      await new Promise<void>((resolve) => server.close(() => resolve()));
    },
  };
}

interface ParsedMessage {
  type: string;
  payload?: any;
  requestId?: string;
}

/**
 * A client that starts buffering frames the moment the socket object exists.
 *
 * The server sends STATE as soon as the handshake completes, and it may reject
 * a socket (close 1008) before the test gets around to awaiting anything, so
 * both messages and the close event are recorded from the start.
 */
interface TestClient {
  ws: WebSocket;
  inbox: ParsedMessage[];
  closeInfo: Promise<{ code: number }>;
  waitFor: (type: string, timeoutMs?: number) => Promise<ParsedMessage>;
  close: () => void;
}

function connect(url: string, options: { autoPong?: boolean } = {}): Promise<TestClient> {
  return new Promise((resolve, reject) => {
    // autoPong is false in the liveness test so the client can stay silent.
    const ws = new WebSocket(url, { autoPong: options.autoPong ?? true });
    const inbox: ParsedMessage[] = [];
    const waiters: Array<{ type: string; resolve: (m: ParsedMessage) => void }> = [];

    const closeInfo = new Promise<{ code: number }>((resolveClose) => {
      ws.once('close', (code: number) => resolveClose({ code }));
    });

    const client: TestClient = {
      ws,
      inbox,
      closeInfo,
      waitFor: (type, timeoutMs = 3_000) =>
        new Promise<ParsedMessage>((resolveMessage, rejectMessage) => {
          const bufferedIndex = inbox.findIndex((message) => message.type === type);
          if (bufferedIndex !== -1) {
            const [buffered] = inbox.splice(bufferedIndex, 1);
            resolveMessage(buffered);
            return;
          }
          const waiter = { type, resolve: (message: ParsedMessage) => resolveMessage(message) };
          waiters.push(waiter);
          setTimeout(() => {
            const index = waiters.indexOf(waiter);
            if (index !== -1) waiters.splice(index, 1);
            rejectMessage(new Error(`timed out waiting for ${type}`));
          }, timeoutMs);
        }),
      close: () => ws.close(),
    };

    ws.on('message', (raw: RawData) => {
      const parsed = JSON.parse(raw.toString()) as ParsedMessage;
      const waiterIndex = waiters.findIndex((waiter) => waiter.type === parsed.type);
      if (waiterIndex === -1) {
        inbox.push(parsed);
        return;
      }
      const [waiter] = waiters.splice(waiterIndex, 1);
      waiter.resolve(parsed);
    });

    ws.once('open', () => resolve(client));
    ws.once('error', reject);
  });
}

/**
 * Polls `predicate` until it holds. Socket cleanup happens on the server's own
 * tick after the client's close handshake, so asserting straight after
 * `closeInfo` resolves is a race.
 */
async function waitUntil(predicate: () => boolean, timeoutMs = 2_000): Promise<void> {
  const deadline = Date.now() + timeoutMs;
  while (Date.now() < deadline) {
    if (predicate()) return;
    await new Promise((resolve) => setTimeout(resolve, 20));
  }
  if (!predicate()) throw new Error('condition not met before timeout');
}

describe('ControlServer connections', () => {
  let harness: WsHarness;

  beforeEach(async () => {
    harness = await makeWsHarness();
  });

  afterEach(async () => {
    await harness.close();
  });

  test('mobile client connects and receives STATE', async () => {
    const client = await connect(harness.url('role=mobile&roomId=ytm_abc123'));

    const message = await client.waitFor('STATE');

    expect(message.payload).toEqual({
      track: null,
      playback: null,
      queue: { currentIndex: -1, tracks: [] },
      feedback: null,
    });
    client.close();
  });

  test('STATE on connect carries the state the extension already reported', async () => {
    harness.stateStore.set('ytm_abc123', {
      track: { videoId: 'dQw4w9WgXcQ', title: 'Never Gonna Give You Up' },
      playback: { isPlaying: true, positionMs: 45000, volume: 0.8, muted: false, shuffle: false, repeatMode: 'ALL' },
      queue: { currentIndex: 0, tracks: [{ videoId: 'dQw4w9WgXcQ', title: 'Never Gonna Give You Up' }] },
      feedback: { likeStatus: 'LIKE' },
    });

    const client = await connect(harness.url('role=mobile&roomId=ytm_abc123'));
    const message = await client.waitFor('STATE');

    expect(message.payload.track).toMatchObject({ videoId: 'dQw4w9WgXcQ' });
    expect(message.payload.playback.isPlaying).toBe(true);
    expect(message.payload.queue.currentIndex).toBe(0);
    client.close();
  });

  test('an extension and two mobiles share one room', async () => {
    const ext = await connect(harness.url('role=extension&roomId=ytm_abc123'));
    const mob1 = await connect(harness.url('role=mobile&roomId=ytm_abc123'));
    const mob2 = await connect(harness.url('role=mobile&roomId=ytm_abc123'));
    await mob2.waitFor('STATE');

    expect(harness.control.counts()).toEqual({ rooms: 1, mobiles: 2, extensions: 1 });
    const room = harness.control.getRooms().get('ytm_abc123');
    expect(room?.extension).not.toBeNull();
    expect(room?.mobiles.size).toBe(2);

    ext.close();
    mob1.close();
    mob2.close();
  });

  test('dropping a client empties its slot', async () => {
    const ext = await connect(harness.url('role=extension&roomId=ytm_abc123'));
    const mob = await connect(harness.url('role=mobile&roomId=ytm_abc123'));
    await mob.waitFor('STATE');

    ext.close();
    mob.close();
    await Promise.all([ext.closeInfo, mob.closeInfo]);

    await waitUntil(() => harness.control.getRooms().get('ytm_abc123') === undefined);
    expect(harness.control.counts()).toEqual({ rooms: 0, mobiles: 0, extensions: 0 });
  });

  test('a second extension in the same room replaces the first', async () => {
    const first = await connect(harness.url('role=extension&roomId=ytm_abc123'));
    const second = await connect(harness.url('role=extension&roomId=ytm_abc123'));

    // The old bridge tab must not linger: only one extension owns a room.
    await first.closeInfo;
    const room = harness.control.getRooms().get('ytm_abc123');
    expect(room?.extension).not.toBeNull();
    expect(harness.control.counts().extensions).toBe(1);

    second.close();
  });

  test('rejects a missing role with close code 1008', async () => {
    const client = await connect(harness.url('roomId=ytm_abc123'));

    expect((await client.closeInfo).code).toBe(1008);
    expect(harness.control.counts().rooms).toBe(0);
  });

  test('rejects an unknown role with close code 1008', async () => {
    const client = await connect(harness.url('role=tablet&roomId=ytm_abc123'));

    expect((await client.closeInfo).code).toBe(1008);
  });

  test('rejects a malformed roomId with close code 1008', async () => {
    const client = await connect(harness.url('role=mobile&roomId=living-room'));

    expect((await client.closeInfo).code).toBe(1008);
  });

  test('accepts the spec roomId format ytm_[a-z0-9]{6}', async () => {
    const client = await connect(harness.url('role=mobile&roomId=ytm_x7k2p9'));

    await expect(client.waitFor('STATE')).resolves.toBeDefined();
    client.close();
  });

  test('other paths are not upgraded', async () => {
    const url = harness.url('role=mobile&roomId=ytm_abc123').replace('/ws/control', '/nope');
    await expect(connect(url)).rejects.toThrow();
  });
});

describe('ControlServer liveness', () => {
  test('a client that never answers a ping is disconnected', async () => {
    const harness = await makeWsHarness({ pingIntervalMs: 60, pongTimeoutMs: 120 });
    try {
      const client = await connect(harness.url('role=mobile&roomId=ytm_abc123'), { autoPong: false });
      await client.waitFor('STATE');

      const { code } = await client.closeInfo;

      // 1006 (abnormal) is what ws reports after terminate(); 1008/1001 are clean.
      expect([1001, 1006, 1008]).toContain(code);
      await waitUntil(() => harness.control.counts().mobiles === 0);
    } finally {
      await harness.close();
    }
  });

  test('a client answering pings stays connected', async () => {
    const harness = await makeWsHarness({ pingIntervalMs: 60, pongTimeoutMs: 200 });
    try {
      const client = await connect(harness.url('role=mobile&roomId=ytm_abc123'));
      await client.waitFor('STATE');
      await new Promise((resolve) => setTimeout(resolve, 500));

      expect(client.ws.readyState).toBe(WebSocket.OPEN);
      expect(harness.control.counts().mobiles).toBe(1);

      client.close();
    } finally {
      await harness.close();
    }
  });
});
