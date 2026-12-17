import request from 'supertest';
import { makeHarness } from './helpers';

describe('GET /health', () => {
  test('returns ok with uptime and bridge status', async () => {
    const { app } = makeHarness();

    const res = await request(app).get('/health');

    expect(res.status).toBe(200);
    expect(res.body.status).toBe('ok');
    expect(typeof res.body.uptimeMs).toBe('number');
    expect(res.body.uptimeMs).toBeGreaterThan(0);
    expect(res.body.pythonBridge).toBe('connected');
  });

  test('reports a stopped bridge as disconnected', async () => {
    const { app, bridge } = makeHarness();
    bridge.isRunning.mockReturnValue(false);

    const res = await request(app).get('/health');

    expect(res.body.pythonBridge).toBe('disconnected');
  });

  test('reports zero rooms when no websocket server is wired', async () => {
    const { app } = makeHarness();

    const res = await request(app).get('/health');

    expect(res.body).toMatchObject({ rooms: 0, mobiles: 0, extensions: 0 });
  });

  test('reports live room counts from the control server', async () => {
    const { app } = makeHarness({ counts: { rooms: 2, mobiles: 3, extensions: 1 } });

    const res = await request(app).get('/health');

    expect(res.body).toMatchObject({ rooms: 2, mobiles: 3, extensions: 1 });
  });

  test('is also reachable under the /api prefix', async () => {
    const { app } = makeHarness();

    const res = await request(app).get('/api/health');

    expect(res.status).toBe(200);
    expect(res.body.status).toBe('ok');
  });

  test('is cookie-free', async () => {
    const { app } = makeHarness({ cookies: null });

    const res = await request(app).get('/health');

    expect(res.status).toBe(200);
  });
});
