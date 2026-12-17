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
  /** Hard cap on each close step so a stuck socket cannot hang the process. */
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

  /** Races a close step against the cap so one stuck socket cannot block exit. */
  const capped = async (step: Promise<unknown>, label: string): Promise<void> => {
    let timer: NodeJS.Timeout | undefined;
    const timeout = new Promise<'timeout'>((resolve) => {
      timer = setTimeout(() => {
        logger.warn(`${label} timed out`, { timeoutMs });
        resolve('timeout');
      }, timeoutMs);
      // Never let the cap itself hold the event loop open.
      timer.unref?.();
    });
    try {
      await Promise.race([step, timeout]);
    } finally {
      if (timer) clearTimeout(timer);
    }
  };

  const closeWebsockets = async (): Promise<void> => {
    try {
      await capped(deps.controlServer.close(), 'websocket close');
    } catch (err) {
      logger.error('websocket close failed', { error: errorMessage(err) });
    }
  };

  const run = async (signal: ShutdownSignal): Promise<void> => {
    logger.info('shutting down', { signal });

    // 1. Stop accepting new connections. `close()` stops the listener right
    //    away, but its callback only fires once every connection is gone and
    //    live websockets would hold it open forever, so the callback is only
    //    awaited after step 2 drops those sockets.
    const listenerClosed = new Promise<void>((resolve, reject) => {
      deps.httpServer.close((err) => (err ? reject(err) : resolve()));
    });
    // Attach a handler now: a rejection while step 2 runs must not surface as
    // an unhandled rejection and take the process down.
    listenerClosed.catch(() => undefined);

    // 2. Drop every WebSocket client; that also releases their TCP connections.
    await closeWebsockets();

    // 3. Keep-alive HTTP connections from browsers would still keep the
    //    listener pending, and they carry no state worth draining.
    deps.httpServer.closeIdleConnections?.();

    try {
      await capped(listenerClosed, 'http close');
    } catch (err) {
      logger.error('http close failed', { error: errorMessage(err) });
    }

    // 4. Kill the ytmusicapi interpreter.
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
