import type { Server } from 'http';
import { withComponent, type Logger } from './utils/logger';

/** The parts of `ControlServer` shutdown needs; keeps this module test-friendly. */
export interface ClosableControlServer {
  close(): Promise<void>;
}

/** The parts of `PythonBridge` shutdown needs. */
export interface ClosablePythonBridge {
  close(): void;
}

export interface ShutdownDeps {
  logger: Logger;
  httpServer: Server;
  controlServer: ClosableControlServer;
  pythonBridge: ClosablePythonBridge;
  /** Called once with 0 when everything closed; defaults to `process.exit`. */
  exit?: (code: number) => void;
  /** Hard cap on the websocket close so a stuck socket cannot hang the process. */
  timeoutMs?: number;
}

export type ShutdownSignal = 'SIGTERM' | 'SIGINT';

/**
 * Spec: SIGTERM -> stop accepting connections -> close all WS -> kill Python -> exit(0).
 *
 * Returns an async handler so tests can await it. Repeated signals during an
 * in-flight shutdown are ignored (a second Ctrl+C must not restart the dance or
 * double-exit), and every step is best-effort: one failure still lets the
 * remaining steps run, because a half-closed server is worse than a clean exit.
 */
export function createShutdownHandler(deps: ShutdownDeps): (signal: ShutdownSignal) => Promise<void> {
  const logger = withComponent(deps.logger, 'shutdown');
  const exit = deps.exit ?? ((code: number) => process.exit(code));
  const timeoutMs = deps.timeoutMs ?? 5_000;
  let inFlight: Promise<void> | null = null;

  const closeWebsockets = async (): Promise<void> => {
    let timer: NodeJS.Timeout | undefined;
    const timeout = new Promise<void>((resolve) => {
      timer = setTimeout(() => {
        logger.warn('websocket close timed out', { timeoutMs });
        resolve();
      }, timeoutMs);
      // Never let the cap itself hold the event loop open.
      timer.unref?.();
    });
    try {
      await Promise.race([deps.controlServer.close(), timeout]);
    } catch (err) {
      logger.error('websocket close failed', { error: errorMessage(err) });
    } finally {
      if (timer) clearTimeout(timer);
    }
  };

  const stopListening = (): Promise<void> =>
    new Promise((resolve) => {
      deps.httpServer.close(() => resolve());
    });

  const run = async (signal: ShutdownSignal): Promise<void> => {
    logger.info('shutting down', { signal });

    // 1. Stop accepting new connections (in-flight requests may finish).
    try {
      await stopListening();
    } catch (err) {
      logger.error('http close failed', { error: errorMessage(err) });
    }

    // 2. Drop every WebSocket client.
    await closeWebsockets();

    // 3. Kill the ytmusicapi interpreter.
    try {
      deps.pythonBridge.close();
    } catch (err) {
      logger.error('python bridge close failed', { error: errorMessage(err) });
    }

    logger.info('shutdown complete');
    exit(0);
  };

  return (signal: ShutdownSignal): Promise<void> => {
    if (inFlight) {
      logger.warn('shutdown already in progress', { signal });
      return inFlight;
    }
    inFlight = run(signal);
    return inFlight;
  };
}

function errorMessage(err: unknown): string {
  return err instanceof Error ? err.message : String(err);
}
