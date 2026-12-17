import { createServer, type Server } from 'http';
import type { Express } from 'express';
import { createApp } from './app';
import { CookieManager } from './auth/cookie-manager';
import { loadConfig, type Config } from './config';
import { PythonBridge } from './python-bridge';
import { createShutdownHandler } from './shutdown';
import { createLogger, withComponent, type Logger } from './utils/logger';
import { ControlServer } from './ws/control-server';
import { ExtensionHandler } from './ws/extension-handler';
import { MobileHandler } from './ws/mobile-handler';
import { StateBroadcaster } from './ws/state-broadcaster';
import { StateStore } from './ws/state-store';

export interface YtMusicServerOptions {
  config?: Config;
  logger?: Logger;
  /** Defaults to a real bridge over `config.pythonPath`; tests inject a mock. */
  pythonBridge?: PythonBridge;
  cookieManager?: CookieManager;
  stateStore?: StateStore;
  /** Defaults to `process.exit`; tests inject a spy. */
  exit?: (code: number) => void;
}

/**
 * The whole runtime, wired once and shared by `index.ts` and the tests.
 *
 * One HTTP server carries both REST and the `/ws/control` upgrade, so the
 * Android app and the extension only ever need one port (8765 by default).
 */
export interface YtMusicServer {
  app: Express;
  httpServer: Server;
  controlServer: ControlServer;
  cookieManager: CookieManager;
  pythonBridge: PythonBridge;
  stateStore: StateStore;
  config: Config;
  /** Binds `config.port` (0 = ephemeral) and resolves with the real port. */
  listen(): Promise<number>;
  /** Spec SIGTERM path: stop accepting, close WS, kill python, exit(0). */
  shutdown(signal: 'SIGTERM' | 'SIGINT'): Promise<void>;
  /** Same teardown without exiting; used by tests and `index.ts` on crash. */
  close(): Promise<void>;
}

export function createYtMusicServer(options: YtMusicServerOptions = {}): YtMusicServer {
  const config = options.config ?? loadConfig();
  const logger = options.logger ?? createLogger({ level: config.logLevel });
  const startedAt = Date.now();

  const cookieManager = options.cookieManager ?? new CookieManager(config.cookieTtlMs);
  const pythonBridge =
    options.pythonBridge ??
    new PythonBridge({
      pythonPath: config.pythonPath,
      cookieManager,
      logger,
    });
  const stateStore = options.stateStore ?? new StateStore();

  const controlServer = new ControlServer({ config, logger, stateStore, cookieManager });
  const broadcaster = new StateBroadcaster(controlServer.getRooms());

  // Order matters: the extension handler owns cookie ingest, the mobile handler
  // forwards commands to whatever extension socket the room currently has.
  controlServer.setExtensionHandler(
    new ExtensionHandler({ cookieManager, broadcaster, stateStore, logger }),
  );
  controlServer.setMobileHandler(new MobileHandler({ control: controlServer, stateStore, logger }));

  const app = createApp({
    cookieManager,
    pythonBridge,
    stateStore,
    logger,
    config,
    roomCounts: () => controlServer.counts(),
    startedAt,
  });

  const httpServer = createServer(app);
  controlServer.start(httpServer);

  let closed: Promise<void> | null = null;

  const teardown = async (): Promise<void> => {
    // Both steps are idempotent; shutting down twice must not throw.
    await controlServer.close();
    await new Promise<void>((resolve) => {
      if (!httpServer.listening) {
        resolve();
        return;
      }
      httpServer.close(() => resolve());
    });
    pythonBridge.close();
  };

  const close = (): Promise<void> => {
    closed ??= teardown();
    return closed;
  };

  const shutdown = createShutdownHandler({
    logger,
    httpServer,
    controlServer,
    pythonBridge,
    exit: options.exit,
  });

  return {
    app,
    httpServer,
    controlServer,
    cookieManager,
    pythonBridge,
    stateStore,
    config,
    listen: () =>
      new Promise<number>((resolve, reject) => {
        httpServer.once('error', reject);
        httpServer.listen(config.port, () => {
          httpServer.off('error', reject);
          const address = httpServer.address();
          const port = typeof address === 'object' && address ? address.port : config.port;
          withComponent(logger, 'bootstrap').info('listening', {
            port,
            wsPath: '/ws/control',
            spec: 'ytmusic-remote/2.0',
          });
          resolve(port);
        });
      }),
    shutdown,
    close,
  };
}
