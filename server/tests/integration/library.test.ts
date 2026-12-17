import request from 'supertest';
import { makeHarness } from './helpers';

describe('GET /api/library/liked-songs', () => {
  test('returns the spec liked-songs shape', async () => {
    const { app, bridge } = makeHarness();
    bridge.getLikedSongs.mockResolvedValue({
      tracks: [
        {
          videoId: 'dQw4w9WgXcQ',
          title: 'Never Gonna Give You Up',
          artists: [{ name: 'Rick Astley', id: 'UCuAXFkgsw1L7xaCfnd5JJOw' }],
          duration: '3:32',
          durationSeconds: 212,
          likeStatus: 'LIKE',
          feedbackTokens: { add: 'A', remove: 'R' },
        },
      ],
      total: 1234,
    });

    const res = await request(app).get('/api/library/liked-songs');

    expect(res.status).toBe(200);
    expect(res.body.total).toBe(1234);
    expect(res.body.tracks[0]).toMatchObject({ videoId: 'dQw4w9WgXcQ', likeStatus: 'LIKE' });
  });

  test('defaults to limit 50 page 1 and honours overrides', async () => {
    const { app, bridge } = makeHarness();
    bridge.getLikedSongs.mockResolvedValue({ tracks: [] });

    await request(app).get('/api/library/liked-songs').expect(200);
    expect(bridge.getLikedSongs).toHaveBeenCalledWith(50, 1);

    await request(app).get('/api/library/liked-songs').query({ limit: '10', page: '2' }).expect(200);
    expect(bridge.getLikedSongs).toHaveBeenCalledWith(10, 2);
  });

  test('returns 401 without cookies', async () => {
    const { app, bridge } = makeHarness({ cookies: null });

    const res = await request(app).get('/api/library/liked-songs');

    expect(res.status).toBe(401);
    expect(res.body.error.code).toBe('UNAUTHENTICATED');
    expect(bridge.getLikedSongs).not.toHaveBeenCalled();
  });
});

describe('GET /api/library/playlists', () => {
  test('returns the spec playlists shape', async () => {
    const { app, bridge } = makeHarness();
    bridge.getLibraryPlaylists.mockResolvedValue({
      playlists: [
        {
          playlistId: 'PL1',
          title: 'My Favorites',
          description: 'Best tracks',
          thumbnails: [{ url: 'https://img/1.jpg' }],
          trackCount: 42,
          author: 'Me',
          isOwner: true,
        },
      ],
    });

    const res = await request(app).get('/api/library/playlists');

    expect(res.status).toBe(200);
    expect(res.body.playlists[0]).toMatchObject({ playlistId: 'PL1', trackCount: 42, isOwner: true });
  });

  test('returns 401 without cookies', async () => {
    const { app } = makeHarness({ cookies: null });

    const res = await request(app).get('/api/library/playlists');

    expect(res.status).toBe(401);
    expect(res.body.error.code).toBe('UNAUTHENTICATED');
  });
});

describe('GET /api/library/playlists/:playlistId', () => {
  test('returns playlist tracks with totalTracks', async () => {
    const { app, bridge } = makeHarness();
    bridge.getPlaylist.mockResolvedValue({
      playlistId: 'PL1',
      title: 'My Favorites',
      tracks: [{ videoId: 'v1', title: 'One', setVideoId: 'PL1_1' }],
      totalTracks: 42,
    });

    const res = await request(app).get('/api/library/playlists/PL1');

    expect(res.status).toBe(200);
    expect(res.body).toMatchObject({ playlistId: 'PL1', title: 'My Favorites', totalTracks: 42 });
    expect(res.body.tracks[0].setVideoId).toBe('PL1_1');
    expect(bridge.getPlaylist).toHaveBeenCalledWith('PL1', 100, 1);
  });

  test('passes limit and page through', async () => {
    const { app, bridge } = makeHarness();
    bridge.getPlaylist.mockResolvedValue({ playlistId: 'PL1', title: 'x', tracks: [] });

    await request(app).get('/api/library/playlists/PL1').query({ limit: '25', page: '2' }).expect(200);

    expect(bridge.getPlaylist).toHaveBeenCalledWith('PL1', 25, 2);
  });

  test('maps PLAYLIST_NOT_FOUND onto HTTP 404', async () => {
    const { app, bridge } = makeHarness();
    bridge.getPlaylist.mockRejectedValue({ code: 'PLAYLIST_NOT_FOUND', message: 'Playlist not found' });

    const res = await request(app).get('/api/library/playlists/nope');

    expect(res.status).toBe(404);
    expect(res.body).toEqual({ error: { code: 'PLAYLIST_NOT_FOUND', message: 'Playlist not found' } });
  });
});
