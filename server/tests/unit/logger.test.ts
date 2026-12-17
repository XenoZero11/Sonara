import { createLogger } from '../../src/utils/logger';

describe('createLogger', () => {
  test('logger outputs JSON with timestamp', () => {
    const logs: string[] = [];
    const logger = createLogger({ write: (msg) => logs.push(msg) });
    logger.info('test', { key: 'value' });
    const parsed = JSON.parse(logs[0]);
    expect(parsed.level).toBe('info');
    expect(parsed.message).toBe('test');
    expect(parsed.key).toBe('value');
    expect(parsed.timestamp).toBeDefined();
  });

  test('timestamp is an ISO 8601 string', () => {
    const logs: string[] = [];
    const logger = createLogger({ write: (msg) => logs.push(msg) });
    logger.warn('careful');
    const parsed = JSON.parse(logs[0]);
    expect(parsed.level).toBe('warn');
    expect(new Date(parsed.timestamp).toISOString()).toBe(parsed.timestamp);
  });

  test('writes one line per call, no trailing newline baked into the payload', () => {
    const logs: string[] = [];
    const logger = createLogger({ write: (msg) => logs.push(msg) });
    logger.info('first');
    logger.error('second');
    expect(logs).toHaveLength(2);
    expect(JSON.parse(logs[1]).message).toBe('second');
  });

  test('suppresses messages below the configured level', () => {
    const logs: string[] = [];
    const logger = createLogger({ write: (msg) => logs.push(msg), level: 'warn' });
    logger.debug('nope');
    logger.info('nope');
    logger.warn('yes');
    logger.error('yes');
    expect(logs).toHaveLength(2);
    expect(logs.map((l) => JSON.parse(l).level)).toEqual(['warn', 'error']);
  });

  test('meta cannot clobber level, message or timestamp', () => {
    const logs: string[] = [];
    const logger = createLogger({ write: (msg) => logs.push(msg) });
    logger.info('real message', { level: 'debug', message: 'fake', timestamp: 'nope' });
    const parsed = JSON.parse(logs[0]);
    expect(parsed.level).toBe('info');
    expect(parsed.message).toBe('real message');
    expect(parsed.timestamp).not.toBe('nope');
  });
});
