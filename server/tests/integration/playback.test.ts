import request from 'supertest';
import { makeHarness } from './helpers';

describe('GET /api/playback/stream/:videoId', () => {
  test('returns the signed url the bridge produced', async () => {
    const { app, bridge } = makeHarness();
    bridge.getStreamUrl.mockResolvedValue({
      url: 'https://rr3---sn-abc.googlevideo.com/videoplayback?expire=1766000000',
      expiresIn: 21600,
      quality: 'bestaudio',
      mimeType: 'audio/webm',
    });

    const res = await request(app).get('/api/playback/stream/dQw4w9WgXcQ');

    expect(res.status).toBe(200);
    expect(res.body.url).toContain('googlevideo.com');
    expect(res.body.expiresIn).toBe(21600);
    expect(bridge.getStreamUrl).toHaveBeenCalledWith('dQw4w9WgXcQ');
  });

  test('returns 401 without cookies', async () => {
    const { app, bridge } = makeHarness({ cookies: null });

    const res = await request(app).get('/api/playback/stream/dQw4w9WgXcQ');

    expect(res.status).toBe(401);
    expect(res.body.error.code).toBe('UNAUTHENTICATED');
    expect(bridge.getStreamUrl).not.toHaveBeenCalled();
  });

  test('maps a bridge TRACK_UNAVAILABLE onto HTTP 404', async () => {
    const { app, bridge } = makeHarness();
    bridge.getStreamUrl.mockRejectedValue({ code: 'TRACK_UNAVAILABLE', message: 'Video unavailable' });

    const res = await request(app).get('/api/playback/stream/blocked');

    expect(res.status).toBe(404);
    expect(res.body).toEqual({ error: { code: 'TRACK_UNAVAILABLE', message: 'Video unavailable' } });
  });
});

describe('GET /api/playback/watch-playlist', () => {
  test('passes videoId through and defaults radio to false and limit to 25', async () => {
    const { app, bridge } = makeHarness();
    bridge.getWatchPlaylist.mockResolvedValue({ tracks: [] });

    await request(app).get('/api/playback/watch-playlist').query({ videoId: 'dQw4w9WgXcQ' }).expect(200);

    expect(bridge.getWatchPlaylist).toHaveBeenCalledWith({ videoId: 'dQw4w9WgXcQ', radio: false, limit: 25 });
  });

  test('returns the spec track shape', async () => {
    const { app, bridge } = makeHarness();
    bridge.getWatchPlaylist.mockResolvedValue({
      tracks: [
        {
          videoId: 'v1',
          title: 'Next Up',
          artists: [{ name: 'Someone' }],
          duration: '3:32',
          durationSeconds: 212,
        },
      ],
    });

    const res = await request(app).get('/api/playback/watch-playlist').query({ radio: 'true' });

    expect(res.status).toBe(200);
    expect(res.body.tracks[0]).toMatchObject({ videoId: 'v1', durationSeconds: 212 });
    expect(bridge.getWatchPlaylist).toHaveBeenCalledWith({ videoId: undefined, radio: true, limit: 25 });
  });

  test('accepts radio=1 and radio=false', async () => {
    const { app, bridge } = makeHarness();
    bridge.getWatchPlaylist.mockResolvedValue({ tracks: [] });

    await request(app).get('/api/playback/watch-playlist').query({ radio: '1' }).expect(200);
    expect(bridge.getWatchPlaylist).toHaveBeenLastCalledWith({ videoId: undefined, radio: true, limit: 25 });

    await request(app).get('/api/playback/watch-playlist').query({ radio: 'false' }).expect(200);
    expect(bridge.getWatchPlaylist).toHaveBeenLastCalledWith({ videoId: undefined, radio: false, limit: 25 });
  });

  test('rejects an unparsable radio value with 400', async () => {
    const { app } = makeHarness();

    const res = await request(app).get('/api/playback/watch-playlist').query({ radio: 'maybe' });

    expect(res.status).toBe(400);
    expect(res.body.error.code).toBe('INVALID_REQUEST');
  });

  test('returns 401 without cookies', async () => {
    const { app } = makeHarness({ cookies: null });

    const res = await request(app).get('/api/playback/watch-playlist');

    expect(res.status).toBe(401);
    expect(res.body.error.code).toBe('UNAUTHENTICATED');
  });
});

describe('GET /api/playback/state', () => {
  test('returns an empty state before the extension reports anything', async () => {
    const { app } = makeHarness();

    const res = await request(app).get('/api/playback/state');

    expect(res.status).toBe(200);
    expect(res.body.track).toBeNull();
    expect(res.body.playback).toBeNull();
    expect(res.body.queue).toEqual({ currentIndex: -1, tracks: [] });
  });

  test('returns the latest state the extension pushed', async () => {
    const { app, stateStore } = makeHarness();
    stateStore.set('ytm_abc123', {
      track: { videoId: 'dQw4w9WgXcQ', title: 'Never Gonna Give You Up' },
      playback: { isPlaying: true, positionMs: 12000, volume: 0.8, muted: false, shuffle: false, repeatMode: 'ALL' },
      queue: { currentIndex: 0, tracks: [{ videoId: 'dQw4w9WgXcQ', title: 'Never Gonna Give You Up' }] },
      feedback: { likeStatus: 'LIKE' },
    });

    const res = await request(app).get('/api/playback/state');

    expect(res.status).toBe(200);
    expect(res.body.track).toMatchObject({ videoId: 'dQw4w9WgXcQ', title: 'Never Gonna Give You Up' });
    expect(res.body.playback).toMatchObject({ isPlaying: true, positionMs: 12000 });
    expect(res.body.queue).toMatchObject({ currentIndex: 0 });
    expect(res.body.feedback).toEqual({ likeStatus: 'LIKE' });
  });

  test('?roomId selects one room while the default reports the most recent one', async () => {
    const { app, stateStore } = makeHarness();
    stateStore.set('ytm_aaa', { track: { videoId: 'aaa', title: 'A' }, playback: null, queue: { currentIndex: -1, tracks: [] } });
    stateStore.set('ytm_bbb', { track: { videoId: 'bbb', title: 'B' }, playback: null, queue: { currentIndex: -1, tracks: [] } });

    await request(app)
      .get('/api/playback/state')
      .query({ roomId: 'ytm_aaa' })
      .expect(200)
      .expect((res) => expect(res.body.track.videoId).toBe('aaa'));

    const latest = await request(app).get('/api/playback/state').expect(200);
    expect(latest.body.track.videoId).toBe('bbb');
  });

  test('state polling does not require cookies (works while re-authenticating)', async () => {
    const { app } = makeHarness({ cookies: null });

    await request(app).get('/api/playback/state').expect(200);
  });
});
