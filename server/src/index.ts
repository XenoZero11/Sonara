import { loadConfig } from './config';
import { createYtMusicServer } from './server';
import { createLogger, withComponent } from './utils/logger';

/**
 * Process entry point. All wiring lives in `server.ts`; this file only binds
 * the port and forwards termination signals to the graceful shutdown path
 * (SIGTERM -> stop accepting -> close WS -> kill python -> exit 0).
 */
const config = loadConfig();
const logger = withComponent(createLogger({ level: config.logLevel }), 'index');
const server = createYtMusicServer({ config, logger });

server.listen().catch((err: unknown) => {
  logger.error('failed to start', { error: err instanceof Error ? err.message : String(err) });
  void server.close().finally(() => process.exit(1));
});

process.on('SIGTERM', () => void server.shutdown('SIGTERM'));
process.on('SIGINT', () => void server.shutdown('SIGINT'));

// An unexpected crash must not leave a python child or a bound port behind.
process.on('uncaughtException', (err: Error) => {
  logger.error('uncaught exception', { error: err.message, stack: err.stack });
  void server.shutdown('SIGTERM');
});
