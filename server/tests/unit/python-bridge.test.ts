import path from 'path';
import { PythonBridge } from '../../src/python-bridge';
import { CookieManager } from '../../src/auth/cookie-manager';
import { createLogger } from '../../src/utils/logger';

const fakeScript = path.join(__dirname, '..', 'fixtures', 'fake-ytmusic-bridge.js');
const silentLogger = createLogger({ level: 'error', write: () => undefined });

function makeBridge(cookieManager: CookieManager): PythonBridge {
  // `process.execPath` + a node script keeps the real spawn/correlation code
  // under test on Windows, where `echo` cannot answer a correlated request.
  return new PythonBridge({
    pythonPath: process.execPath,
    scriptPath: fakeScript,
    cookieManager,
    logger: silentLogger,
  });
}

describe('PythonBridge', () => {
  let cookieManager: CookieManager;
  let bridge: PythonBridge;

  beforeEach(() => {
    cookieManager = new CookieManager(60_000);
    cookieManager.setCookies('SID=abc; HSID=def');
    bridge = makeBridge(cookieManager);
  });

  afterEach(() => {
    bridge.close();
  });

  test('search returns a results array and forwards the cookie header', async () => {
    const result = await bridge.search('test', 'songs', 20);

    expect(Array.isArray(result.results)).toBe(true);
    expect(result.results[0]).toMatchObject({ title: 'test' });
    expect((result as unknown as { echoCookies: string }).echoCookies).toBe('SID=abc; HSID=def');
  });

  test('correlates concurrent requests that come back out of order', async () => {
    const [slow, fast, third] = await Promise.all([
      bridge.search('slow', 'songs', 20),
      bridge.search('fast', 'songs', 20),
      bridge.getLibraryPlaylists(),
    ]);

    expect(slow.results[0]).toMatchObject({ title: 'slow' });
    expect(fast.results[0]).toMatchObject({ title: 'fast' });
    expect(third.playlists[0]).toMatchObject({ playlistId: 'PL1' });
  });

  test('rejects with the python error code instead of hanging', async () => {
    await expect(bridge.getPlaylist('missing')).rejects.toMatchObject({
      code: 'PLAYLIST_NOT_FOUND',
      message: 'Playlist not found',
    });
  });

  test('rejects pending calls and respawns after the python process dies', async () => {
    await expect(bridge.search('crash', 'songs', 20)).rejects.toMatchObject({ code: 'INTERNAL_ERROR' });

    // A dead bridge must not poison the next request: it restarts on demand.
    const recovered = await bridge.search('after-crash', 'songs', 20);
    expect(recovered.results[0]).toMatchObject({ title: 'after-crash' });
  });

  test('getStreamUrl returns the spec stream shape', async () => {
    const stream = await bridge.getStreamUrl('lYBUbBu4W08');

    expect(stream.url).toContain('googlevideo.com');
    expect(stream.expiresIn).toBeGreaterThan(0);
    expect(stream).toMatchObject({ quality: 'high', mimeType: 'audio/webm' });
  });
});
