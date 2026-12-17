import request from 'supertest';
import { makeHarness } from './helpers';

describe('POST /api/playlists', () => {
  test('creates a playlist and returns 201 with playlistId + title', async () => {
    const { app, bridge } = makeHarness();
    bridge.createPlaylist.mockResolvedValue({ playlistId: 'PLnew123', title: 'Test' });

    const res = await request(app)
      .post('/api/playlists')
      .send({ title: 'Test', description: 'Created from Android', privacyStatus: 'PRIVATE' });

    expect(res.status).toBe(201);
    expect(res.body).toEqual({ playlistId: 'PLnew123', title: 'Test' });
    expect(bridge.createPlaylist).toHaveBeenCalledWith({
      title: 'Test',
      description: 'Created from Android',
      privacyStatus: 'PRIVATE',
      sourcePlaylistId: undefined,
    });
  });

  test('defaults privacyStatus to PRIVATE and passes sourcePlaylistId through', async () => {
    const { app, bridge } = makeHarness();
    bridge.createPlaylist.mockResolvedValue({ playlistId: 'PLcopy', title: 'Clone' });

    await request(app)
      .post('/api/playlists')
      .send({ title: 'Clone', sourcePlaylistId: 'PLsource' })
      .expect(201);

    expect(bridge.createPlaylist).toHaveBeenCalledWith({
      title: 'Clone',
      description: undefined,
      privacyStatus: 'PRIVATE',
      sourcePlaylistId: 'PLsource',
    });
  });

  test('rejects a missing title with 400 and never calls the bridge', async () => {
    const { app, bridge } = makeHarness();

    const res = await request(app).post('/api/playlists').send({ description: 'no title' });

    expect(res.status).toBe(400);
    expect(res.body.error.code).toBe('INVALID_REQUEST');
    expect(bridge.createPlaylist).not.toHaveBeenCalled();
  });

  test('rejects an unknown privacyStatus with 400', async () => {
    const { app } = makeHarness();

    const res = await request(app).post('/api/playlists').send({ title: 'x', privacyStatus: 'SECRET' });

    expect(res.status).toBe(400);
    expect(res.body.error.code).toBe('INVALID_REQUEST');
  });

  test('returns 401 without cookies', async () => {
    const { app } = makeHarness({ cookies: null });

    const res = await request(app).post('/api/playlists').send({ title: 'Test' });

    expect(res.status).toBe(401);
    expect(res.body.error.code).toBe('UNAUTHENTICATED');
  });
});

describe('POST /api/playlists/:playlistId/tracks', () => {
  test('adds tracks and returns success', async () => {
    const { app, bridge } = makeHarness();
    bridge.addPlaylistItems.mockResolvedValue({ success: true });

    const res = await request(app)
      .post('/api/playlists/PL1/tracks')
      .send({ videoIds: ['a', 'b'] });

    expect(res.status).toBe(200);
    expect(res.body).toEqual({ success: true });
    expect(bridge.addPlaylistItems).toHaveBeenCalledWith('PL1', ['a', 'b'], undefined);
  });

  test('passes sourcePlaylistId through for a move', async () => {
    const { app, bridge } = makeHarness();
    bridge.addPlaylistItems.mockResolvedValue({ success: true });

    await request(app).post('/api/playlists/PL1/tracks').send({ videoIds: ['a'], sourcePlaylistId: 'PL2' }).expect(200);

    expect(bridge.addPlaylistItems).toHaveBeenCalledWith('PL1', ['a'], 'PL2');
  });

  test('rejects an empty or missing videoIds with 400', async () => {
    const { app, bridge } = makeHarness();

    await request(app).post('/api/playlists/PL1/tracks').send({ videoIds: [] }).expect(400);
    await request(app).post('/api/playlists/PL1/tracks').send({}).expect(400);

    expect(bridge.addPlaylistItems).not.toHaveBeenCalled();
  });

  test('maps a bridge PLAYLIST_NOT_FOUND onto HTTP 404', async () => {
    const { app, bridge } = makeHarness();
    bridge.addPlaylistItems.mockRejectedValue({ code: 'PLAYLIST_NOT_FOUND', message: 'Playlist not found' });

    const res = await request(app).post('/api/playlists/nope/tracks').send({ videoIds: ['a'] });

    expect(res.status).toBe(404);
    expect(res.body.error.code).toBe('PLAYLIST_NOT_FOUND');
  });

  test('returns 401 without cookies', async () => {
    const { app } = makeHarness({ cookies: null });

    await request(app).post('/api/playlists/PL1/tracks').send({ videoIds: ['a'] }).expect(401);
  });
});

describe('DELETE /api/playlists/:playlistId/tracks', () => {
  test('removes tracks by setVideoId', async () => {
    const { app, bridge } = makeHarness();
    bridge.removePlaylistItems.mockResolvedValue({ success: true });

    const res = await request(app)
      .delete('/api/playlists/PL1/tracks')
      .send({ setVideoIds: ['PL1_1', 'PL1_2'] });

    expect(res.status).toBe(200);
    expect(res.body).toEqual({ success: true });
    expect(bridge.removePlaylistItems).toHaveBeenCalledWith('PL1', ['PL1_1', 'PL1_2']);
  });

  test('rejects an empty setVideoIds with 400', async () => {
    const { app, bridge } = makeHarness();

    await request(app).delete('/api/playlists/PL1/tracks').send({ setVideoIds: [] }).expect(400);

    expect(bridge.removePlaylistItems).not.toHaveBeenCalled();
  });

  test('returns 401 without cookies', async () => {
    const { app } = makeHarness({ cookies: null });

    await request(app).delete('/api/playlists/PL1/tracks').send({ setVideoIds: ['x'] }).expect(401);
  });
});

describe('PATCH /api/playlists/:playlistId/reorder', () => {
  test('applies trackMoves', async () => {
    const { app, bridge } = makeHarness();
    bridge.reorderPlaylist.mockResolvedValue({ success: true });

    const trackMoves = [
      { setVideoId: 'PL1_1', newIndex: 0 },
      { setVideoId: 'PL1_2', newIndex: 1 },
    ];

    const res = await request(app).patch('/api/playlists/PL1/reorder').send({ trackMoves });

    expect(res.status).toBe(200);
    expect(res.body).toEqual({ success: true });
    expect(bridge.reorderPlaylist).toHaveBeenCalledWith('PL1', trackMoves);
  });

  test('rejects trackMoves with a non-integer or negative newIndex', async () => {
    const { app, bridge } = makeHarness();

    await request(app)
      .patch('/api/playlists/PL1/reorder')
      .send({ trackMoves: [{ setVideoId: 'PL1_1', newIndex: -1 }] })
      .expect(400);

    await request(app)
      .patch('/api/playlists/PL1/reorder')
      .send({ trackMoves: [{ setVideoId: 'PL1_1', newIndex: 'first' }] })
      .expect(400);

    expect(bridge.reorderPlaylist).not.toHaveBeenCalled();
  });

  test('rejects a missing trackMoves with 400', async () => {
    const { app } = makeHarness();

    const res = await request(app).patch('/api/playlists/PL1/reorder').send({});

    expect(res.status).toBe(400);
    expect(res.body.error.code).toBe('INVALID_REQUEST');
  });

  test('returns 401 without cookies', async () => {
    const { app } = makeHarness({ cookies: null });

    await request(app)
      .patch('/api/playlists/PL1/reorder')
      .send({ trackMoves: [{ setVideoId: 'x', newIndex: 0 }] })
      .expect(401);
  });
});
