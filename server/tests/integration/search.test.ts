import request from 'supertest';
import { makeHarness } from './helpers';

describe('GET /api/search', () => {
  test('returns 200 with the spec search shape', async () => {
    const { app, bridge } = makeHarness();
    bridge.search.mockResolvedValue({
      results: [
        {
          videoId: 'dQw4w9WgXcQ',
          title: 'Never Gonna Give You Up',
          artists: [{ name: 'Rick Astley', id: 'UCuAXFkgsw1L7xaCfnd5JJOw' }],
          album: { name: 'Whenever You Need Somebody', id: 'MPREb_dcYZhAh5urI' },
          duration: '3:32',
          durationSeconds: 212,
          thumbnails: [{ url: 'https://img/1.jpg', width: 1280, height: 720 }],
          isExplicit: false,
        },
      ],
      totalResults: 150,
    });

    const res = await request(app).get('/api/search').query({ q: 'never gonna give you up' });

    expect(res.status).toBe(200);
    expect(res.body.results).toHaveLength(1);
    expect(res.body.results[0]).toMatchObject({
      videoId: 'dQw4w9WgXcQ',
      title: 'Never Gonna Give You Up',
      durationSeconds: 212,
    });
    expect(res.body.totalResults).toBe(150);
  });

  test('defaults filter to songs, limit to 20 and page to 1', async () => {
    const { app, bridge } = makeHarness();
    bridge.search.mockResolvedValue({ results: [] });

    await request(app).get('/api/search').query({ q: 'test' }).expect(200);

    expect(bridge.search).toHaveBeenCalledWith('test', 'songs', 20, 1);
  });

  test('passes explicit filter, limit and page through to the bridge', async () => {
    const { app, bridge } = makeHarness();
    bridge.search.mockResolvedValue({ results: [] });

    await request(app).get('/api/search').query({ q: 'chill', filter: 'albums', limit: '5', page: '3' }).expect(200);

    expect(bridge.search).toHaveBeenCalledWith('chill', 'albums', 5, 3);
  });

  test('rejects a missing q with 400 instead of searching for nothing', async () => {
    const { app, bridge } = makeHarness();

    const res = await request(app).get('/api/search');

    expect(res.status).toBe(400);
    expect(res.body.error.code).toBe('INVALID_REQUEST');
    expect(bridge.search).not.toHaveBeenCalled();
  });

  test('caps limit at the spec maximum of 50', async () => {
    const { app, bridge } = makeHarness();
    bridge.search.mockResolvedValue({ results: [] });

    await request(app).get('/api/search').query({ q: 'x', limit: '500' }).expect(200);

    expect(bridge.search).toHaveBeenCalledWith('x', 'songs', 50, 1);
  });

  test('rejects an unknown filter with 400', async () => {
    const { app } = makeHarness();

    const res = await request(app).get('/api/search').query({ q: 'x', filter: 'movies' });

    expect(res.status).toBe(400);
    expect(res.body.error.code).toBe('INVALID_REQUEST');
  });

  test('returns 401 when the extension has not pushed cookies', async () => {
    const { app, bridge } = makeHarness({ cookies: null });

    const res = await request(app).get('/api/search').query({ q: 'test' });

    expect(res.status).toBe(401);
    expect(res.body.error.code).toBe('UNAUTHENTICATED');
    expect(bridge.search).not.toHaveBeenCalled();
  });

  test('maps a bridge RATE_LIMITED rejection onto HTTP 429', async () => {
    const { app, bridge } = makeHarness();
    bridge.search.mockRejectedValue({ code: 'RATE_LIMITED', message: 'Too many requests' });

    const res = await request(app).get('/api/search').query({ q: 'test' });

    expect(res.status).toBe(429);
    expect(res.body).toEqual({ error: { code: 'RATE_LIMITED', message: 'Too many requests' } });
  });
});
