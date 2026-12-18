export interface Config {
  /** HTTP + WebSocket port. Sonara defaults to 8766 so it can run beside the original ytmusic-remote server on 8765. */
  port: number;
  /** Python interpreter used to spawn the ytmusicapi bridge. On Windows this is `python`, never `python3`. */
  pythonPath: string;
  /** How long a cookie header from the extension is trusted before we demand a fresh one. */
  cookieTtlMs: number;
  /** WebSocket ping interval. */
  wsPingIntervalMs: number;
  /** Drop a WebSocket client after this much silence. */
  wsPongTimeoutMs: number;
  logLevel: string;
}

function intFromEnv(name: string, fallback: number): number {
  const raw = process.env[name];
  if (raw === undefined || raw.trim() === '') return fallback;
  const parsed = Number.parseInt(raw, 10);
  return Number.isNaN(parsed) ? fallback : parsed;
}

export function loadConfig(): Config {
  return {
    port: intFromEnv('PORT', 8766),
    pythonPath: process.env.PYTHON_PATH || 'python',
    cookieTtlMs: intFromEnv('COOKIE_TTL_MS', 3_600_000),
    wsPingIntervalMs: intFromEnv('WS_PING_INTERVAL_MS', 8_000),
    wsPongTimeoutMs: intFromEnv('WS_PONG_TIMEOUT_MS', 20_000),
    logLevel: process.env.LOG_LEVEL || 'info',
  };
}
