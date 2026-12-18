import { loadConfig } from '../../src/config';

describe('loadConfig', () => {
  test('loads config from env with defaults', () => {
    process.env.PORT = '9999';
    const cfg = loadConfig();
    expect(cfg.port).toBe(9999);
    expect(cfg.pythonPath).toBe('python');
    expect(cfg.wsPingIntervalMs).toBe(8000);
  });

  test('reads every documented env override', () => {
    process.env.PYTHON_PATH = 'py';
    process.env.COOKIE_TTL_MS = '1000';
    process.env.WS_PING_INTERVAL_MS = '100';
    process.env.WS_PONG_TIMEOUT_MS = '300';
    process.env.LOG_LEVEL = 'debug';

    const cfg = loadConfig();

    expect(cfg.pythonPath).toBe('py');
    expect(cfg.cookieTtlMs).toBe(1000);
    expect(cfg.wsPingIntervalMs).toBe(100);
    expect(cfg.wsPongTimeoutMs).toBe(300);
    expect(cfg.logLevel).toBe('debug');
  });

  test('falls back to the Sonara default port 8766 when PORT is unset', () => {
    expect(loadConfig().port).toBe(8766);
  });
});
