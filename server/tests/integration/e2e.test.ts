import type { AddressInfo } from 'net';
import type { PythonBridge } from '../../src/python-bridge';
import type { Config } from '../../src/config';
import { createYtMusicServer, type YtMusicServer } from '../../src/server';
import { silentLogger, VALID_COOKIES } from './helpers';
import { connect, type TestClient } from './ws-helpers';

const ROOM = 'ytm_e2e001';
const TRACK = {
  videoId: 'dQw4w9WgXcQ',
  title: 'Never Gonna Give You Up',
  artists: [{ name: 'Rick Astley', id: 'UCuAXFkgsw1L7xaCfnd5JJOw' }],
  album: { name: 'Whenever You Need Somebody', id: 'MPREb_dcYZhAh5urI' },
  duration: '3:32',
  durationSeconds: 212,
  thumbnails: [{ url: 'https://img/1.jpg', width: 1280, height: 720 }],
  isExplicit: false,
};

function testConfig(): Config {
  return {
    port: 0,
    pythonPath: 'python',
    cookieTtlMs: 60_000,
    wsPingIntervalMs: 60_000,
    wsPongTimeoutMs: 120_000,
    logLevel: 'error',
  };
}

/** A bridge fake that answers the two REST calls this scenario makes. */
function fakeBridge(): jest.Mocked<PythonBridge> {
  return {
    search: jest.fn(async () => ({ results: [TRACK], totalResults: 1 })),
    getStreamUrl: jest.fn(async () => ({
      url: 'https://rr3---sn-abc.googlevideo.com/videoplayback?expire=1766000000',
      expiresIn: 21600,
      quality: 'bestaudio',
      mimeType: 'audio/webm',
    })),
    isRunning: jest.fn(() => true),
    close: jest.fn(),
  } as unknown as jest.Mocked<PythonBridge>;
}

/**
 * The spec's happy path end to end over one real port:
 * extension auth -> mobile sees state -> mobile command -> extension executes ->
 * extension reports state -> mobile sees it -> REST reads with those cookies.
 */
describe('end-to-end remote control flow', () => {
  let server: YtMusicServer;
  let extension: TestClient;
  let mobile: TestClient;
  let port: number;

  beforeAll(async () => {
    server = createYtMusicServer({
      config: testConfig(),
      logger: silentLogger,
      pythonBridge: fakeBridge(),
    });
    port = await server.listen();
    const base = `ws://127.0.0.1:${port}/ws/control?roomId=${ROOM}&role=`;
    extension = await connect(`${base}extension`);
    mobile = await connect(`${base}mobile`);
  });

  afterAll(async () => {
    extension?.close();
    mobile?.close();
    if (server) await server.close();
  });

  test('the extension hands the server its cookies', async () => {
    expect(server.cookieManager.isValid()).toBe(false);

    extension.send({ type: 'AUTH_HEADERS', payload: { headers: VALID_COOKIES } });

    const deadline = Date.now() + 2_000;
    while (!server.cookieManager.isValid() && Date.now() < deadline) {
      await new Promise((resolve) => setTimeout(resolve, 20));
    }
    expect(server.cookieManager.isValid()).toBe(true);
    expect((server.httpServer.address() as AddressInfo).port).toBe(port);
  });

  test('the mobile receives the current state as soon as it connects', async () => {
    const state = await mobile.waitFor('STATE');

    // No extension report yet, so the snapshot is the spec's empty state.
    expect(state.payload).toEqual({
      track: null,
      playback: null,
      queue: { currentIndex: -1, tracks: [] },
      feedback: null,
    });
  });

  test('a mobile PLAY reaches the extension as a COMMAND', async () => {
    mobile.send({ type: 'PLAY', payload: {} });

    const command = await extension.waitFor('COMMAND');

    expect(command.command).toBe('toggle_play');
    expect(command.payload).toEqual({});
  });

  test('an extension STATE_UPDATE is broadcast to the mobile', async () => {
    extension.send({
      type: 'STATE_UPDATE',
      payload: {
        track: TRACK,
        playback: { isPlaying: true, positionMs: 0, volume: 0.8, repeatMode: 'NONE' },
        queue: { currentIndex: 0, tracks: [TRACK] },
        feedback: { likeStatus: 'LIKE' },
      },
    });

    const state = await mobile.waitFor('STATE');

    expect(state.payload.track).toMatchObject({ videoId: TRACK.videoId, title: TRACK.title });
    expect(state.payload.playback).toMatchObject({ isPlaying: true, positionMs: 0 });
    expect(state.payload.queue).toMatchObject({ currentIndex: 0 });
    expect(state.payload.queue.tracks).toHaveLength(1);
    expect(state.payload.feedback).toMatchObject({ likeStatus: 'LIKE' });
  });

  test('REST /api/search answers on the same port with those cookies', async () => {
    const res = await fetch(`http://127.0.0.1:${port}/api/search?q=never+gonna`);

    expect(res.status).toBe(200);
    const body = (await res.json()) as Record<string, any>;
    expect(body.results).toHaveLength(1);
    expect(body.results[0]).toMatchObject({ videoId: TRACK.videoId, title: TRACK.title });
  });

  test('REST /api/playback/stream/:videoId returns a signed url', async () => {
    const res = await fetch(`http://127.0.0.1:${port}/api/playback/stream/${TRACK.videoId}`);

    expect(res.status).toBe(200);
    const body = (await res.json()) as Record<string, any>;
    expect(body.url).toContain('googlevideo.com');
    expect(body.expiresIn).toBe(21600);
    expect(body.mimeType).toBe('audio/webm');
    expect(server.pythonBridge.getStreamUrl).toHaveBeenCalledWith(TRACK.videoId);
  });

  test('the polling fallback reports the same state as the socket', async () => {
    const res = await fetch(`http://127.0.0.1:${port}/api/playback/state?roomId=${ROOM}`);

    expect(res.status).toBe(200);
    const body = (await res.json()) as Record<string, any>;
    expect(body.track.videoId).toBe(TRACK.videoId);
  });
});
