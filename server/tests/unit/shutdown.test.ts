import type { AddressInfo } from 'net';
import net from 'net';
import { createServer, type Server } from 'http';
import { createShutdownHandler } from '../../src/shutdown';
import { silentLogger } from '../integration/helpers';

interface FakeControl {
  close: jest.Mock<Promise<void>, []>;
}

function fakeControl(): FakeControl {
  return { close: jest.fn(async () => undefined) };
}

function fakeBridge(running = true) {
  const bridge = {
    isRunning: jest.fn(() => running),
    close: jest.fn(),
  };
  return bridge;
}

/** Binds a throwaway HTTP server on port 0 so `close()` has something real to do. */
function listeningServer(): Promise<Server> {
  const server = createServer((_req, res) => res.end('ok'));
  return new Promise((resolve) => {
    server.listen(0, '127.0.0.1', () => resolve(server));
  });
}

function portOf(server: Server): number {
  return (server.address() as AddressInfo).port;
}

describe('graceful shutdown', () => {
  test('stops the HTTP listener, closes websockets and kills python', async () => {
    const server = await listeningServer();
    const control = fakeControl();
    const bridge = fakeBridge();
    const exit = jest.fn();
    const shutdown = createShutdownHandler({
      logger: silentLogger,
      httpServer: server,
      controlServer: control,
      pythonBridge: bridge,
      exit,
      timeoutMs: 2_000,
    });

    await shutdown('SIGTERM');

    expect(server.listening).toBe(false);
    expect(control.close).toHaveBeenCalledTimes(1);
    expect(bridge.close).toHaveBeenCalledTimes(1);
    expect(exit).toHaveBeenCalledWith(0);
  });

  test('the port is free again after shutdown', async () => {
    const server = await listeningServer();
    const port = portOf(server);
    const shutdown = createShutdownHandler({
      logger: silentLogger,
      httpServer: server,
      controlServer: fakeControl(),
      pythonBridge: fakeBridge(),
      exit: jest.fn(),
      timeoutMs: 2_000,
    });

    await shutdown('SIGTERM');

    // Re-binding proves the listener actually released the port.
    const again = createServer();
    await new Promise<void>((resolve, reject) => {
      again.once('error', reject);
      again.listen(port, '127.0.0.1', () => resolve());
    });
    await new Promise<void>((resolve) => again.close(() => resolve()));
  });

  test('a second signal is ignored while shutdown is in flight', async () => {
    const server = await listeningServer();
    const control = fakeControl();
    const bridge = fakeBridge();
    const exit = jest.fn();
    const shutdown = createShutdownHandler({
      logger: silentLogger,
      httpServer: server,
      controlServer: control,
      pythonBridge: bridge,
      exit,
      timeoutMs: 2_000,
    });

    await Promise.all([shutdown('SIGTERM'), shutdown('SIGINT'), shutdown('SIGTERM')]);

    expect(control.close).toHaveBeenCalledTimes(1);
    expect(bridge.close).toHaveBeenCalledTimes(1);
    expect(exit).toHaveBeenCalledTimes(1);
  });

  test('a hang in the websocket close does not block exit', async () => {
    const server = await listeningServer();
    const control = { close: jest.fn(() => new Promise<void>(() => undefined)) };
    const bridge = fakeBridge();
    const exit = jest.fn();
    const shutdown = createShutdownHandler({
      logger: silentLogger,
      httpServer: server,
      controlServer: control,
      pythonBridge: bridge,
      exit,
      timeoutMs: 50,
    });

    await shutdown('SIGTERM');

    expect(exit).toHaveBeenCalledWith(0);
    expect(bridge.close).toHaveBeenCalledTimes(1);
  });

  test('still closes python when the websocket close throws', async () => {
    const server = await listeningServer();
    const control = { close: jest.fn(async () => Promise.reject(new Error('boom'))) };
    const bridge = fakeBridge();
    const exit = jest.fn();
    const shutdown = createShutdownHandler({
      logger: silentLogger,
      httpServer: server,
      controlServer: control,
      pythonBridge: bridge,
      exit,
      timeoutMs: 2_000,
    });

    await shutdown('SIGTERM');

    expect(bridge.close).toHaveBeenCalledTimes(1);
    expect(exit).toHaveBeenCalledWith(0);
  });

  test('an open upgraded socket cannot block shutdown', async () => {
    const server = await listeningServer();
    // Resolve once the request is actually upgraded: a socket still parsing
    // HTTP is closed by `server.close()` anyway, only an upgraded one hangs it.
    let onUpgrade: () => void = () => undefined;
    const upgraded = new Promise<void>((resolve) => {
      onUpgrade = resolve;
    });
    server.on('upgrade', () => onUpgrade());
    const port = portOf(server);
    // An upgraded websocket stays tracked by the http server's connection
    // count, so `server.close(cb)` never fires while it is open; shutdown
    // has to drop the websockets first and cap the wait instead of hanging.
    const socket = net.connect(port, '127.0.0.1');
    await new Promise<void>((resolve, reject) => {
      socket.once('connect', () => {
        socket.write(
          'GET /ws HTTP/1.1\r\nHost: 127.0.0.1\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n' +
            'Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\nSec-WebSocket-Version: 13\r\n\r\n',
        );
        resolve();
      });
      socket.once('error', reject);
    });
    await upgraded;

    const control = fakeControl();
    const bridge = fakeBridge();
    const exit = jest.fn();
    const shutdown = createShutdownHandler({
      logger: silentLogger,
      httpServer: server,
      controlServer: control,
      pythonBridge: bridge,
      exit,
      timeoutMs: 50,
    });

    await shutdown('SIGTERM');

    expect(control.close).toHaveBeenCalledTimes(1);
    expect(bridge.close).toHaveBeenCalledTimes(1);
    expect(exit).toHaveBeenCalledWith(0);
    socket.destroy();
  });
});
