import http from 'http';
import type { AddressInfo } from 'net';
import { WebSocket, type RawData } from 'ws';
import { CookieManager } from '../../src/auth/cookie-manager';
import { loadConfig, type Config } from '../../src/config';
import { ControlServer } from '../../src/ws/control-server';
import { StateBroadcaster } from '../../src/ws/state-broadcaster';
import { StateStore } from '../../src/ws/state-store';
import { silentLogger } from './helpers';

export { silentLogger };

export interface WsHarnessOptions {
  pingIntervalMs?: number;
  pongTimeoutMs?: number;
  cookieTtlMs?: number;
}

export interface WsHarness {
  server: http.Server;
  control: ControlServer;
  stateStore: StateStore;
  broadcaster: StateBroadcaster;
  cookieManager: CookieManager;
  config: Config;
  url: (query: string) => string;
  close: () => Promise<void>;
}

/**
 * Binds a real HTTP server on port 0 and attaches the control server, the way
 * index.ts will. Port 0 keeps the suite away from a running dev server on 8766.
 */
export async function makeWsHarness(options: WsHarnessOptions = {}): Promise<WsHarness> {
  const config: Config = {
    ...loadConfig(),
    port: 0,
    wsPingIntervalMs: options.pingIntervalMs ?? 60_000,
    wsPongTimeoutMs: options.pongTimeoutMs ?? 120_000,
  };
  const stateStore = new StateStore();
  const cookieManager = new CookieManager(options.cookieTtlMs ?? 60_000);
  const server = http.createServer();
  const control = new ControlServer({ config, logger: silentLogger, stateStore });
  const broadcaster = new StateBroadcaster(control.getRooms());
  control.start(server);

  await new Promise<void>((resolve) => server.listen(0, '127.0.0.1', resolve));
  const port = (server.address() as AddressInfo).port;

  return {
    server,
    control,
    stateStore,
    broadcaster,
    cookieManager,
    config,
    url: (query: string) => `ws://127.0.0.1:${port}/ws/control?${query}`,
    close: async () => {
      await control.close();
      await new Promise<void>((resolve) => server.close(() => resolve()));
    },
  };
}

export interface ParsedMessage {
  type: string;
  payload?: any;
  requestId?: string;
  /** Present on server -> extension `COMMAND` messages. */
  command?: string;
}

/**
 * A client that starts buffering frames the moment the socket object exists.
 *
 * The server may send STATE or close a socket before the test awaits anything,
 * so both messages and the close event are recorded from the start.
 */
export interface TestClient {
  ws: WebSocket;
  inbox: ParsedMessage[];
  closeInfo: Promise<{ code: number }>;
  waitFor: (type: string, timeoutMs?: number) => Promise<ParsedMessage>;
  send: (message: Record<string, unknown>) => void;
  close: () => void;
}

export function connect(url: string, options: { autoPong?: boolean } = {}): Promise<TestClient> {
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
          // Cleared on resolve so a satisfied waiter never leaves a timer open.
          const timer = setTimeout(() => {
            const index = waiters.indexOf(waiter);
            if (index !== -1) waiters.splice(index, 1);
            rejectMessage(new Error(`timed out waiting for ${type}`));
          }, timeoutMs);
          waiter.resolve = (message: ParsedMessage) => {
            clearTimeout(timer);
            resolveMessage(message);
          };
          waiters.push(waiter);
        }),
      send: (message: Record<string, unknown>) => ws.send(JSON.stringify(message)),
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
export async function waitUntil(predicate: () => boolean, timeoutMs = 2_000): Promise<void> {
  const deadline = Date.now() + timeoutMs;
  while (Date.now() < deadline) {
    if (predicate()) return;
    await new Promise((resolve) => setTimeout(resolve, 20));
  }
  if (!predicate()) throw new Error('condition not met before timeout');
}
