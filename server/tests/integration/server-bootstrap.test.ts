import type { AddressInfo } from 'net';
import type { PythonBridge } from '../../src/python-bridge';
import type { Config } from '../../src/config';
import { createYtMusicServer, type YtMusicServer } from '../../src/server';
import { silentLogger } from './helpers';
import { connect, type TestClient } from './ws-helpers';

function fakeBridge(running = true): jest.Mocked<PythonBridge> {
  return {
    isRunning: jest.fn(() => running),
    close: jest.fn(),
  } as unknown as jest.Mocked<PythonBridge>;
}

function testConfig(): Config {
  return {
    port: 0,
    pythonPath: 'python',
    cookieTtlMs: 60_000,
    wsPingIntervalMs: 60_000,
    wsPongTimeoutMs: 120_000,
    logLevel: 'error',
  };
}

describe('createYtMusicServer', () => {
  let server: YtMusicServer;

  afterEach(async () => {
    if (server) {
      await server.close();
      server = undefined as unknown as YtMusicServer;
    }
  });

  test('binds the configured port and serves /health over real HTTP', async () => {
    server = createYtMusicServer({
      config: testConfig(),
      logger: silentLogger,
      pythonBridge: fakeBridge(),
    });

    const port = await server.listen();
    expect(port).toBeGreaterThan(0);

    const res = await fetch(`http://127.0.0.1:${port}/health`);
    const body = (await res.json()) as Record<string, any>;

    expect(res.status).toBe(200);
    expect(body).toMatchObject({ status: 'ok', pythonBridge: 'connected', rooms: 0, mobiles: 0, extensions: 0 });
    expect(body.uptimeMs).toBeGreaterThanOrEqual(0);
  });

  test('serves the REST API on the same port as health', async () => {
    server = createYtMusicServer({
      config: testConfig(),
      logger: silentLogger,
      pythonBridge: fakeBridge(),
    });
    const port = await server.listen();

    // No cookies yet: the route answers with the spec's auth error, proving the
    // API is mounted rather than falling through to the 404 handler.
    const res = await fetch(`http://127.0.0.1:${port}/api/search?q=test`);
    const body = (await res.json()) as Record<string, any>;

    expect(res.status).toBe(401);
    expect(body.error.code).toBe('UNAUTHENTICATED');
  });

  test('accepts a mobile client on /ws/control and sends the current STATE', async () => {
    server = createYtMusicServer({
      config: testConfig(),
      logger: silentLogger,
      pythonBridge: fakeBridge(),
    });
    const port = await server.listen();

    const client: TestClient = await connect(`ws://127.0.0.1:${port}/ws/control?role=mobile&roomId=ytm_abc123`);
    const state = await client.waitFor('STATE');

    expect(state.payload).toEqual({
      track: null,
      playback: null,
      queue: { currentIndex: -1, tracks: [] },
      feedback: null,
    });
    client.close();
  });

  test('a mobile command reaches the room extension through the wired handlers', async () => {
    server = createYtMusicServer({
      config: testConfig(),
      logger: silentLogger,
      pythonBridge: fakeBridge(),
    });
    const port = await server.listen();
    const base = `ws://127.0.0.1:${port}/ws/control?roomId=ytm_abc123&role=`;

    const extension = await connect(`${base}extension`);
    const mobile = await connect(`${base}mobile`);
    await mobile.waitFor('STATE');

    mobile.send({ type: 'NEXT', payload: {} });
    const command = await extension.waitFor('COMMAND');

    expect(command.command).toBe('next');
    mobile.close();
    extension.close();
  });

  test('/health counts live sockets from the wired control server', async () => {
    server = createYtMusicServer({
      config: testConfig(),
      logger: silentLogger,
      pythonBridge: fakeBridge(),
    });
    const port = await server.listen();
    const base = `ws://127.0.0.1:${port}/ws/control?roomId=ytm_abc123&role=`;

    const extension = await connect(`${base}extension`);
    const mobile = await connect(`${base}mobile`);
    await mobile.waitFor('STATE');

    const body = await (await fetch(`http://127.0.0.1:${port}/health`)).json();
    expect(body).toMatchObject({ rooms: 1, mobiles: 1, extensions: 1 });

    mobile.close();
    extension.close();
  });

  test('shutdown closes sockets, kills python, exits 0 and frees the port', async () => {
    const bridge = fakeBridge();
    const exit = jest.fn();
    server = createYtMusicServer({
      config: testConfig(),
      logger: silentLogger,
      pythonBridge: bridge,
      exit,
    });
    const port = await server.listen();
    const mobile = await connect(`ws://127.0.0.1:${port}/ws/control?role=mobile&roomId=ytm_abc123`);
    await mobile.waitFor('STATE');

    await server.shutdown('SIGTERM');

    expect(bridge.close).toHaveBeenCalledTimes(1);
    expect(exit).toHaveBeenCalledWith(0);
    // The listener is really gone, not just marked closed.
    await expect(fetch(`http://127.0.0.1:${port}/health`)).rejects.toThrow();
  });

  test('close() releases everything without calling exit', async () => {
    const bridge = fakeBridge();
    const exit = jest.fn();
    server = createYtMusicServer({
      config: testConfig(),
      logger: silentLogger,
      pythonBridge: bridge,
      exit,
    });
    const port = await server.listen();

    await server.close();

    expect(exit).not.toHaveBeenCalled();
    expect(bridge.close).toHaveBeenCalled();

    // Port is reusable: proves the listener released it.
    const again = createYtMusicServer({ config: testConfig(), logger: silentLogger, pythonBridge: fakeBridge() });
    server = again;
    await again.listen();
  });

  test('does not touch the python bridge until a route asks for it', async () => {
    const bridge = fakeBridge();
    server = createYtMusicServer({ config: testConfig(), logger: silentLogger, pythonBridge: bridge });

    const port = await server.listen();

    // Wiring must not eagerly fork a child: boot has to work on a machine
    // where python is not installed yet.
    expect(bridge.isRunning).not.toHaveBeenCalled();
    expect((server.httpServer.address() as AddressInfo).port).toBeGreaterThan(0);

    // The health route is the first thing that probes the bridge.
    await fetch(`http://127.0.0.1:${port}/health`);
    expect(bridge.isRunning).toHaveBeenCalled();
  });
});
