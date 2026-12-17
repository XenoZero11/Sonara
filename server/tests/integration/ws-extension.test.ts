import { ExtensionHandler } from '../../src/ws/extension-handler';
import { connect, makeWsHarness, silentLogger, waitUntil, type TestClient, type WsHarness } from './ws-helpers';

const ROOM = 'ytm_abc123';

const reportedState = {
  track: { videoId: 'dQw4w9WgXcQ', title: 'Never Gonna Give You Up', artist: 'Rick Astley' },
  playback: { isPlaying: true, positionMs: 45000, volume: 0.8, muted: false, shuffle: false, repeatMode: 'ALL' },
  queue: { currentIndex: 0, tracks: [{ videoId: 'dQw4w9WgXcQ', title: 'Never Gonna Give You Up' }] },
  feedback: { likeStatus: 'LIKE' },
};

/** Wires the extension handler the way index.ts will. */
function wire(harness: WsHarness): ExtensionHandler {
  const handler = new ExtensionHandler({
    cookieManager: harness.cookieManager,
    broadcaster: harness.broadcaster,
    stateStore: harness.stateStore,
    logger: silentLogger,
  });
  harness.control.setExtensionHandler(handler);
  return handler;
}

describe('ExtensionHandler', () => {
  let harness: WsHarness;
  let extension: TestClient;

  beforeEach(async () => {
    harness = await makeWsHarness();
    wire(harness);
    extension = await connect(harness.url(`role=extension&roomId=${ROOM}`));
  });

  afterEach(async () => {
    extension.close();
    await harness.close();
  });

  test('AUTH_HEADERS stores the cookie header', async () => {
    expect(harness.cookieManager.getCookies()).toBeNull();

    extension.send({ type: 'AUTH_HEADERS', payload: { headers: 'SID=abc; __Secure-3PAPISID=ghi' } });

    await waitUntil(() => harness.cookieManager.getCookies() === 'SID=abc; __Secure-3PAPISID=ghi');
    expect(harness.cookieManager.isValid()).toBe(true);
  });

  test('AUTH_HEADERS with an empty header clears the stored cookies', async () => {
    extension.send({ type: 'AUTH_HEADERS', payload: { headers: 'SID=abc' } });
    await waitUntil(() => harness.cookieManager.getCookies() === 'SID=abc');

    extension.send({ type: 'AUTH_HEADERS', payload: { headers: '' } });

    await waitUntil(() => harness.cookieManager.getCookies() === null);
  });

  test('AUTH_HEADERS without a headers string replies ERROR INVALID_REQUEST', async () => {
    extension.send({ type: 'AUTH_HEADERS', payload: {} });

    const error = await extension.waitFor('ERROR');
    expect(error.payload).toMatchObject({ code: 'INVALID_REQUEST' });
    expect(harness.cookieManager.getCookies()).toBeNull();
  });

  test('STATE_UPDATE broadcasts STATE to the mobiles in the room', async () => {
    const mobile = await connect(harness.url(`role=mobile&roomId=${ROOM}`));
    await mobile.waitFor('STATE');

    extension.send({ type: 'STATE_UPDATE', payload: reportedState });

    const update = await mobile.waitFor('STATE');
    expect(update.payload.track).toMatchObject({ videoId: 'dQw4w9WgXcQ' });
    expect(update.payload.playback.isPlaying).toBe(true);
    expect(update.payload.queue.currentIndex).toBe(0);
    mobile.close();
  });

  test('STATE_UPDATE also stores the state, so a later phone gets it on connect', async () => {
    extension.send({ type: 'STATE_UPDATE', payload: reportedState });
    await waitUntil(() => harness.stateStore.has(ROOM));

    const mobile = await connect(harness.url(`role=mobile&roomId=${ROOM}`));
    const state = await mobile.waitFor('STATE');

    expect(state.payload.track.videoId).toBe('dQw4w9WgXcQ');
    mobile.close();
  });

  test('STATE_UPDATE does not leak into another room', async () => {
    const other = await connect(harness.url('role=mobile&roomId=ytm_zzz999'));
    await other.waitFor('STATE');

    extension.send({ type: 'STATE_UPDATE', payload: reportedState });
    await waitUntil(() => harness.stateStore.has(ROOM));

    expect(other.inbox.filter((message) => message.type === 'STATE')).toHaveLength(0);
    expect(harness.stateStore.has('ytm_zzz999')).toBe(false);
    other.close();
  });

  test('PLAYBACK_UPDATE is broadcast as PLAYBACK_UPDATE and merged into the store', async () => {
    const mobile = await connect(harness.url(`role=mobile&roomId=${ROOM}`));
    await mobile.waitFor('STATE');
    extension.send({ type: 'STATE_UPDATE', payload: reportedState });
    await waitUntil(() => harness.stateStore.has(ROOM));

    extension.send({
      type: 'PLAYBACK_UPDATE',
      payload: { isPlaying: false, positionMs: 60000, volume: 0.5, muted: false, shuffle: true, repeatMode: 'ONE' },
    });

    const update = await mobile.waitFor('PLAYBACK_UPDATE');
    expect(update.payload).toMatchObject({
      isPlaying: false,
      positionMs: 60000,
      shuffle: true,
      repeatMode: 'ONE',
    });

    await waitUntil(() => harness.stateStore.get(ROOM).playback?.positionMs === 60000);
    // A delta must not wipe the rest of the snapshot.
    expect(harness.stateStore.get(ROOM).track?.videoId).toBe('dQw4w9WgXcQ');
    mobile.close();
  });

  test('QUEUE_UPDATE is broadcast and merged into the stored queue', async () => {
    const mobile = await connect(harness.url(`role=mobile&roomId=${ROOM}`));
    await mobile.waitFor('STATE');

    extension.send({
      type: 'QUEUE_UPDATE',
      payload: { currentIndex: 1, tracks: [{ videoId: 'abc12345678', title: 'Another Song' }] },
    });

    const update = await mobile.waitFor('QUEUE_UPDATE');
    expect(update.payload).toMatchObject({ currentIndex: 1 });

    await waitUntil(() => harness.stateStore.get(ROOM).queue.currentIndex === 1);
    expect(harness.stateStore.get(ROOM).queue.tracks).toHaveLength(1);
    mobile.close();
  });

  test('PHONE_CONNECTED and PHONE_DISCONNECTED are accepted without a reply', async () => {
    extension.send({ type: 'PHONE_CONNECTED', payload: { roomId: ROOM } });
    extension.send({ type: 'PHONE_DISCONNECTED', payload: { roomId: ROOM } });

    // Nothing to await: give the server a tick, then assert it stayed quiet.
    await new Promise((resolve) => setTimeout(resolve, 150));
    expect(extension.inbox).toHaveLength(0);
  });

  test('an unknown type replies ERROR INVALID_REQUEST', async () => {
    extension.send({ type: 'NOT_A_REAL_TYPE', payload: {} });

    const error = await extension.waitFor('ERROR');
    expect(error.payload).toMatchObject({ code: 'INVALID_REQUEST' });
  });

  test('a malformed STATE_UPDATE payload replies ERROR INVALID_REQUEST', async () => {
    extension.send({ type: 'STATE_UPDATE', payload: { playback: 'loud' } });

    const error = await extension.waitFor('ERROR');
    expect(error.payload).toMatchObject({ code: 'INVALID_REQUEST' });
    expect(harness.stateStore.has(ROOM)).toBe(false);
  });

  test('a malformed PLAYBACK_UPDATE payload replies ERROR INVALID_REQUEST', async () => {
    extension.send({ type: 'PLAYBACK_UPDATE', payload: { positionMs: 'soon' } });

    const error = await extension.waitFor('ERROR');
    expect(error.payload).toMatchObject({ code: 'INVALID_REQUEST' });
  });

  test('a malformed QUEUE_UPDATE payload replies ERROR INVALID_REQUEST', async () => {
    extension.send({ type: 'QUEUE_UPDATE', payload: { tracks: 'all of them' } });

    const error = await extension.waitFor('ERROR');
    expect(error.payload).toMatchObject({ code: 'INVALID_REQUEST' });
  });

  test('AUTH_HEADERS from a mobile connection is not accepted', async () => {
    const mobile = await connect(harness.url(`role=mobile&roomId=${ROOM}`));
    await mobile.waitFor('STATE');

    mobile.send({ type: 'AUTH_HEADERS', payload: { headers: 'SID=evil' } });

    // Give the server a tick: the mobile handler (task 9) is not wired here.
    await new Promise((resolve) => setTimeout(resolve, 150));
    expect(harness.cookieManager.getCookies()).toBeNull();
    mobile.close();
  });
});
