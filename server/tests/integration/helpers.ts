import type { Express } from 'express';
import { createApp } from '../../src/app';
import { CookieManager } from '../../src/auth/cookie-manager';
import { loadConfig } from '../../src/config';
import type { PythonBridge } from '../../src/python-bridge';
import { createLogger } from '../../src/utils/logger';
import { StateStore } from '../../src/ws/state-store';

/** Logger that never writes, so failing-path tests stay quiet. */
export const silentLogger = createLogger({ level: 'error', write: () => undefined });

export const VALID_COOKIES = 'SID=abc; HSID=def; __Secure-3PAPISID=ghi';

export interface TestHarness {
  app: Express;
  cookieManager: CookieManager;
  /** Latest state per room; the polling fallback and WS STATE reads come from here. */
  stateStore: StateStore;
  /** The mock bridge: assert call args with `bridge.search.mock.calls`. */
  bridge: jest.Mocked<PythonBridge>;
}

export interface TestHarnessOptions {
  cookies?: string | null;
  /** Reported by `/health`; defaults to all zeros (no WS server in these tests). */
  counts?: { rooms: number; mobiles: number; extensions: number };
}

/**
 * Builds the real Express app with a jest-mocked PythonBridge.
 *
 * Routes, auth checks, validation and the error handler are all real; only the
 * python child process is faked so no test depends on YouTube or cookies.
 */
export function makeHarness(options: TestHarnessOptions = {}): TestHarness {
  const cookieManager = new CookieManager(60_000);
  const cookies = options.cookies === undefined ? VALID_COOKIES : options.cookies;
  if (cookies) cookieManager.setCookies(cookies);

  const stateStore = new StateStore();

  const bridge = {
    search: jest.fn(),
    getLikedSongs: jest.fn(),
    getLibraryPlaylists: jest.fn(),
    getPlaylist: jest.fn(),
    getStreamUrl: jest.fn(),
    getWatchPlaylist: jest.fn(),
    createPlaylist: jest.fn(),
    addPlaylistItems: jest.fn(),
    removePlaylistItems: jest.fn(),
    reorderPlaylist: jest.fn(),
    isRunning: jest.fn(() => true),
    close: jest.fn(),
  } as unknown as jest.Mocked<PythonBridge>;

  const app = createApp({
    cookieManager,
    pythonBridge: bridge,
    stateStore,
    logger: silentLogger,
    config: { ...loadConfig(), port: 0 },
    roomCounts: () => options.counts ?? { rooms: 0, mobiles: 0, extensions: 0 },
  });

  return { app, cookieManager, stateStore, bridge };
}
