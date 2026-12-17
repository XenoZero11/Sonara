export interface Logger {
  info: (msg: string, meta?: Record<string, unknown>) => void;
  warn: (msg: string, meta?: Record<string, unknown>) => void;
  error: (msg: string, meta?: Record<string, unknown>) => void;
  debug: (msg: string, meta?: Record<string, unknown>) => void;
}

export type LogLevel = 'debug' | 'info' | 'warn' | 'error';

/** Lower index wins: a logger at `warn` prints warn and error only. */
const LEVEL_RANK: Record<LogLevel, number> = { debug: 10, info: 20, warn: 30, error: 40 };

export interface CreateLoggerOptions {
  /** Sink for one serialized line per call. Defaults to stdout. */
  write?: (msg: string) => void;
  /** Minimum level to emit. Defaults to info (or $LOG_LEVEL when `level` is omitted). */
  level?: string;
}

function normalizeLevel(level: string | undefined): LogLevel {
  const candidate = (level ?? 'info').toLowerCase();
  return candidate in LEVEL_RANK ? (candidate as LogLevel) : 'info';
}

/**
 * Structured JSON logger: one line per call, `{timestamp, level, component, message, ...meta}`.
 * Spec Global Constraints require structured JSON on stdout so the lines are grep-able and
 * machine-parseable from the same stream the process already owns.
 */
export function createLogger(opts: CreateLoggerOptions = {}): Logger {
  const write = opts.write ?? ((msg: string) => process.stdout.write(`${msg}\n`));
  const minRank = LEVEL_RANK[normalizeLevel(opts.level ?? process.env.LOG_LEVEL)];

  function emit(level: LogLevel, component: string, msg: string, meta?: Record<string, unknown>): void {
    if (LEVEL_RANK[level] < minRank) return;
    // Spread meta first so it can never overwrite the fields the contract fixes.
    const record: Record<string, unknown> = {
      ...meta,
      timestamp: new Date().toISOString(),
      level,
      component,
      message: msg,
    };
    write(JSON.stringify(record));
  }

  return {
    info: (msg, meta) => emit('info', 'server', msg, meta),
    warn: (msg, meta) => emit('warn', 'server', msg, meta),
    error: (msg, meta) => emit('error', 'server', msg, meta),
    debug: (msg, meta) => emit('debug', 'server', msg, meta),
  };
}

/** A logger scoped to one subsystem, e.g. `logger.withComponent('python-bridge')`. */
export function withComponent(logger: Logger, component: string): Logger {
  const tagAndReturn = (fn: Logger['info'], level: LogLevel) => (msg: string, meta?: Record<string, unknown>) =>
    fn(msg, { ...meta, component });
  return {
    info: tagAndReturn(logger.info, 'info'),
    warn: tagAndReturn(logger.warn, 'warn'),
    error: tagAndReturn(logger.error, 'error'),
    debug: tagAndReturn(logger.debug, 'debug'),
  };
}

export const logger: Logger = createLogger();
