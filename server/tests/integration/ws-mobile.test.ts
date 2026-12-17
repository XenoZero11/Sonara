import { MobileHandler } from '../../src/ws/mobile-handler';
import { connect, makeWsHarness, silentLogger, waitUntil, type TestClient, type WsHarness } from './ws-helpers';

const ROOM = 'ytm_abc123';

/** Wires the mobile handler the way index.ts will. */
function wire(harness: WsHarness): MobileHandler {
  const handler = new MobileHandler({
    control: harness.control,
    stateStore: harness.stateStore,
    logger: silentLogger,
  });
  harness.control.setMobileHandler(handler);
  return handler;
}

/**
 * Opens an extension and a mobile in the same room, with the mobile's initial
 * STATE already drained so the assertions only see what follows.
 */
async function pair(harness: WsHarness): Promise<{ extension: TestClient; mobile: TestClient }> {
  const extension = await connect(harness.url(`role=extension&roomId=${ROOM}`));
  const mobile = await connect(harness.url(`role=mobile&roomId=${ROOM}`));
  await mobile.waitFor('STATE');
  return { extension, mobile };
}

describe('MobileHandler', () => {
  let harness: WsHarness;
  let extension: TestClient;
  let mobile: TestClient;

  beforeEach(async () => {
    harness = await makeWsHarness();
    wire(harness);
  });

  afterEach(async () => {
    extension?.close();
    mobile?.close();
    await harness.close();
  });

  test('PLAY forwards COMMAND toggle_play to the room extension', async () => {
    ({ extension, mobile } = await pair(harness));

    mobile.send({ type: 'PLAY', payload: {} });

    const command = await extension.waitFor('COMMAND');
    // The plan pins this shape: `{ type: 'COMMAND', command, payload? }`.
    expect(command.type).toBe('COMMAND');
    expect(command.command).toBe('toggle_play');
  });

  test.each([
    ['PLAY', {}, 'toggle_play'],
    ['PAUSE', {}, 'pause'],
    ['TOGGLE_PLAY', {}, 'toggle_play'],
    ['NEXT', {}, 'next'],
    ['PREVIOUS', {}, 'prev'],
    ['LIKE', { videoId: 'dQw4w9WgXcQ' }, 'like'],
    ['DISLIKE', { videoId: 'dQw4w9WgXcQ' }, 'dislike'],
  ])('%s becomes the extension command %s', async (type, payload, expected) => {
    ({ extension, mobile } = await pair(harness));

    mobile.send({ type, payload });

    const command = await extension.waitFor('COMMAND');
    expect(command.command).toBe(expected);
  });

  test('SEEK converts positionMs to the extension time in seconds', async () => {
    ({ extension, mobile } = await pair(harness));

    mobile.send({ type: 'SEEK', payload: { positionMs: 45_000 } });

    const command = await extension.waitFor('COMMAND');
    expect(command.command).toBe('seek');
    expect(command.payload).toMatchObject({ positionMs: 45_000, time: 45 });
  });

  test('SET_VOLUME forwards the volume', async () => {
    ({ extension, mobile } = await pair(harness));

    mobile.send({ type: 'SET_VOLUME', payload: { volume: 0.8 } });

    const command = await extension.waitFor('COMMAND');
    expect(command.command).toBe('volume');
    expect(command.payload).toMatchObject({ volume: 0.8 });
  });

  test('SET_MUTED forwards the mute flag', async () => {
    ({ extension, mobile } = await pair(harness));

    mobile.send({ type: 'SET_MUTED', payload: { muted: true } });

    const command = await extension.waitFor('COMMAND');
    expect(command.command).toBe('mute');
    expect(command.payload).toMatchObject({ muted: true });
  });

  test('SET_SHUFFLE forwards the enabled flag', async () => {
    ({ extension, mobile } = await pair(harness));

    mobile.send({ type: 'SET_SHUFFLE', payload: { enabled: false } });

    const command = await extension.waitFor('COMMAND');
    expect(command.command).toBe('shuffle');
    expect(command.payload).toMatchObject({ enabled: false });
  });

  test('SET_REPEAT forwards the repeat mode', async () => {
    ({ extension, mobile } = await pair(harness));

    mobile.send({ type: 'SET_REPEAT', payload: { mode: 'ONE' } });

    const command = await extension.waitFor('COMMAND');
    expect(command.command).toBe('repeat');
    expect(command.payload).toMatchObject({ mode: 'ONE' });
  });

  test('SET_REPEAT rejects a mode outside NONE/ONE/ALL', async () => {
    ({ extension, mobile } = await pair(harness));

    mobile.send({ type: 'SET_REPEAT', payload: { mode: 'SOMETIMES' } });

    const error = await mobile.waitFor('ERROR');
    expect(error.payload).toMatchObject({ code: 'INVALID_REQUEST' });
    expect(extension.inbox.filter((message) => message.type === 'COMMAND')).toHaveLength(0);
  });

  test('PLAY_TRACK forwards the videoId and playlist', async () => {
    ({ extension, mobile } = await pair(harness));

    mobile.send({ type: 'PLAY_TRACK', payload: { videoId: 'dQw4w9WgXcQ', playlistId: 'PL123', index: 2 } });

    const command = await extension.waitFor('COMMAND');
    expect(command.command).toBe('play_track');
    expect(command.payload).toMatchObject({ videoId: 'dQw4w9WgXcQ', playlistId: 'PL123' });
  });

  test('PLAY_TRACK without a videoId replies ERROR INVALID_REQUEST', async () => {
    ({ extension, mobile } = await pair(harness));

    mobile.send({ type: 'PLAY_TRACK', payload: { index: 0 } });

    const error = await mobile.waitFor('ERROR');
    expect(error.payload).toMatchObject({ code: 'INVALID_REQUEST' });
  });

  test('PLAY_PLAYLIST forwards the playlist options', async () => {
    ({ extension, mobile } = await pair(harness));

    mobile.send({ type: 'PLAY_PLAYLIST', payload: { playlistId: 'PL123', shuffle: true, index: 3 } });

    const command = await extension.waitFor('COMMAND');
    expect(command.command).toBe('play_playlist');
    expect(command.payload).toMatchObject({ playlistId: 'PL123', shuffle: true });
  });

  test('PLAY_RADIO forwards the seed videoId', async () => {
    ({ extension, mobile } = await pair(harness));

    mobile.send({ type: 'PLAY_RADIO', payload: { videoId: 'dQw4w9WgXcQ' } });

    const command = await extension.waitFor('COMMAND');
    expect(command.command).toBe('play_radio');
    expect(command.payload).toMatchObject({ videoId: 'dQw4w9WgXcQ' });
  });

  test('REQUEST_STATE replies with the stored STATE, no extension involved', async () => {
    harness.stateStore.set(ROOM, {
      track: { videoId: 'dQw4w9WgXcQ', title: 'Never Gonna Give You Up' },
      playback: { isPlaying: true, positionMs: 45000 },
      queue: { currentIndex: 0, tracks: [] },
      feedback: null,
    });
    ({ extension, mobile } = await pair(harness));

    mobile.send({ type: 'REQUEST_STATE', payload: {} });

    const state = await mobile.waitFor('STATE');
    expect(state.payload.track.videoId).toBe('dQw4w9WgXcQ');
    expect(state.payload.playback.isPlaying).toBe(true);
    expect(extension.inbox.filter((message) => message.type === 'COMMAND')).toHaveLength(0);
  });

  test('PING replies PONG with a timestamp', async () => {
    ({ extension, mobile } = await pair(harness));

    const before = Date.now();
    mobile.send({ type: 'PING', payload: {} });

    const pong = await mobile.waitFor('PONG');
    expect(typeof pong.payload.timestamp).toBe('number');
    expect(pong.payload.timestamp).toBeGreaterThanOrEqual(before);
  });

  test('a command with no extension in the room replies ERROR EXTENSION_OFFLINE', async () => {
    mobile = await connect(harness.url(`role=mobile&roomId=${ROOM}`));
    await mobile.waitFor('STATE');

    mobile.send({ type: 'PLAY', payload: {} });

    const error = await mobile.waitFor('ERROR');
    expect(error.payload).toMatchObject({ code: 'EXTENSION_OFFLINE' });
  });

  test('commands stay in their own room', async () => {
    ({ extension, mobile } = await pair(harness));
    const otherExtension = await connect(harness.url('role=extension&roomId=ytm_zzz999'));

    mobile.send({ type: 'NEXT', payload: {} });
    await extension.waitFor('COMMAND');
    await new Promise((resolve) => setTimeout(resolve, 150));

    expect(otherExtension.inbox.filter((message) => message.type === 'COMMAND')).toHaveLength(0);
    otherExtension.close();
  });

  test('an unknown type replies ERROR INVALID_REQUEST', async () => {
    ({ extension, mobile } = await pair(harness));

    mobile.send({ type: 'NOT_A_REAL_TYPE', payload: {} });

    const error = await mobile.waitFor('ERROR');
    expect(error.payload).toMatchObject({ code: 'INVALID_REQUEST' });
  });

  test('a malformed SEEK payload replies ERROR INVALID_REQUEST', async () => {
    ({ extension, mobile } = await pair(harness));

    mobile.send({ type: 'SEEK', payload: { positionMs: 'soon' } });

    const error = await mobile.waitFor('ERROR');
    expect(error.payload).toMatchObject({ code: 'INVALID_REQUEST' });
  });

  test('SET_VOLUME rejects a volume outside 0..1', async () => {
    ({ extension, mobile } = await pair(harness));

    mobile.send({ type: 'SET_VOLUME', payload: { volume: 3 } });

    const error = await mobile.waitFor('ERROR');
    expect(error.payload).toMatchObject({ code: 'INVALID_REQUEST' });
  });

  test('REQUEST_STATE on a room nobody reported yet sends the empty state', async () => {
    mobile = await connect(harness.url(`role=mobile&roomId=${ROOM}`));
    await mobile.waitFor('STATE');

    mobile.send({ type: 'REQUEST_STATE', payload: {} });

    const state = await mobile.waitFor('STATE');
    expect(state.payload).toEqual({
      track: null,
      playback: null,
      queue: { currentIndex: -1, tracks: [] },
      feedback: null,
    });
  });

  test('a command from the extension socket is not treated as a mobile command', async () => {
    ({ extension, mobile } = await pair(harness));

    // The extension handler (task 10) is not wired here: the frame must not
    // reach the mobile as a COMMAND loop-back.
    extension.send({ type: 'PLAY', payload: {} });
    await new Promise((resolve) => setTimeout(resolve, 150));

    expect(extension.inbox.filter((message) => message.type === 'COMMAND')).toHaveLength(0);
    expect(mobile.inbox.filter((message) => message.type === 'COMMAND')).toHaveLength(0);
  });
});
