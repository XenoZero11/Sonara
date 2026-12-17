import { StateBroadcaster } from '../../src/ws/state-broadcaster';
import type { Room } from '../../src/ws/control-server';
import { emptyState, type PlaybackState } from '../../src/ws/state-store';

/**
 * Minimal stand-in for a connected socket: the broadcaster only reads
 * `readyState`, `OPEN` and calls `send`.
 */
interface MockSocket {
  sent: Array<Record<string, unknown>>;
  readyState: number;
  OPEN: number;
  send: (data: string) => void;
}

function mockWs(readyState = 1): MockSocket {
  const ws: MockSocket = {
    sent: [],
    readyState,
    OPEN: 1,
    send(data: string) {
      ws.sent.push(JSON.parse(data) as Record<string, unknown>);
    },
  };
  return ws;
}

function roomsWith(roomId: string, mobiles: MockSocket[]): Map<string, Room> {
  return new Map([[roomId, { extension: null, mobiles: new Set(mobiles as never) }]]);
}

const state: PlaybackState = {
  track: { videoId: 'dQw4w9WgXcQ', title: 'Never Gonna Give You Up' },
  playback: { isPlaying: true, positionMs: 45000, volume: 0.8, muted: false, shuffle: false, repeatMode: 'ALL' },
  queue: { currentIndex: 0, tracks: [{ videoId: 'dQw4w9WgXcQ', title: 'Never Gonna Give You Up' }] },
  feedback: { likeStatus: 'LIKE' },
};

describe('StateBroadcaster', () => {
  test('broadcast sends STATE to all mobiles in room', () => {
    const mob1 = mockWs();
    const mob2 = mockWs();
    const broadcaster = new StateBroadcaster(roomsWith('ytm_abc123', [mob1, mob2]));

    const sent = broadcaster.broadcast('ytm_abc123', state);

    expect(sent).toBe(2);
    expect(mob1.sent).toContainEqual(expect.objectContaining({ type: 'STATE' }));
    expect(mob2.sent).toContainEqual(expect.objectContaining({ type: 'STATE' }));
    expect(mob1.sent[0]?.payload).toEqual(state);
  });

  test('broadcast to an unknown room reaches nobody and does not throw', () => {
    const broadcaster = new StateBroadcaster(roomsWith('ytm_abc123', [mockWs()]));

    expect(broadcaster.broadcast('ytm_zzzzzz', state)).toBe(0);
  });

  test('a closed socket is skipped, not written to', () => {
    const open = mockWs();
    const closed = mockWs(3);
    const broadcaster = new StateBroadcaster(roomsWith('ytm_abc123', [open, closed]));

    expect(broadcaster.broadcast('ytm_abc123', state)).toBe(1);
    expect(closed.sent).toHaveLength(0);
    expect(open.sent).toHaveLength(1);
  });

  test('broadcastPlaybackUpdate sends PLAYBACK_UPDATE with the playback payload', () => {
    const mob = mockWs();
    const broadcaster = new StateBroadcaster(roomsWith('ytm_abc123', [mob]));

    broadcaster.broadcastPlaybackUpdate('ytm_abc123', { isPlaying: false, positionMs: 9000 });

    expect(mob.sent).toEqual([{ type: 'PLAYBACK_UPDATE', payload: { isPlaying: false, positionMs: 9000 } }]);
  });

  test('broadcastQueueUpdate sends QUEUE_UPDATE with the queue payload', () => {
    const mob = mockWs();
    const broadcaster = new StateBroadcaster(roomsWith('ytm_abc123', [mob]));

    broadcaster.broadcastQueueUpdate('ytm_abc123', { currentIndex: 1, tracks: [{ videoId: 'abc12345678', title: 'Another Song' }] });

    expect(mob.sent).toEqual([
      { type: 'QUEUE_UPDATE', payload: { currentIndex: 1, tracks: [{ videoId: 'abc12345678', title: 'Another Song' }] } },
    ]);
  });

  test('broadcastError reaches the mobiles with code and message', () => {
    const mob = mockWs();
    const broadcaster = new StateBroadcaster(roomsWith('ytm_abc123', [mob]));

    broadcaster.broadcastError('ytm_abc123', 'UNAUTHENTICATED', 'no cookies from the extension yet');

    expect(mob.sent).toEqual([
      { type: 'ERROR', payload: { code: 'UNAUTHENTICATED', message: 'no cookies from the extension yet' } },
    ]);
  });

  test('the room map is read live, so mobiles that join later are included', () => {
    const mob1 = mockWs();
    const rooms = roomsWith('ytm_abc123', [mob1]);
    const broadcaster = new StateBroadcaster(rooms);

    const mob2 = mockWs();
    rooms.get('ytm_abc123')?.mobiles.add(mob2 as never);

    expect(broadcaster.broadcast('ytm_abc123', emptyState())).toBe(2);
    expect(mob2.sent).toHaveLength(1);
  });
});
