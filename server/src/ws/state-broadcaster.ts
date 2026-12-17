import type { WebSocket } from 'ws';
import { safeSend, type Envelope } from './message-types';
import type { Room } from './control-server';
import type { PlaybackSnapshot, PlaybackState, QueueSnapshot } from './state-store';

/**
 * Pushes state changes from the extension to every phone watching a room.
 *
 * Holds the ControlServer's live room map rather than a copy: rooms appear and
 * disappear as clients connect, so a snapshot taken at construction would go
 * stale immediately.
 */
export class StateBroadcaster {
  constructor(private readonly rooms: ReadonlyMap<string, Room>) {}

  /** Full snapshot (spec `STATE`). Returns how many mobiles were reached. */
  broadcast(roomId: string, state: PlaybackState): number {
    return this.send(roomId, { type: 'STATE', payload: state });
  }

  /** Playback-only delta, sent for every progress tick the extension reports. */
  broadcastPlaybackUpdate(roomId: string, playback: Partial<PlaybackSnapshot>): number {
    return this.send(roomId, { type: 'PLAYBACK_UPDATE', payload: playback });
  }

  /** Queue delta after the extension reorders or replaces the queue. */
  broadcastQueueUpdate(roomId: string, queue: Partial<QueueSnapshot>): number {
    return this.send(roomId, { type: 'QUEUE_UPDATE', payload: queue });
  }

  /** Pushes an error (e.g. expired cookies) to the phones in a room. */
  broadcastError(roomId: string, code: string, message: string): number {
    return this.send(roomId, { type: 'ERROR', payload: { code, message } });
  }

  private send(roomId: string, message: Envelope): number {
    const room = this.rooms.get(roomId);
    if (!room) return 0;

    let sent = 0;
    for (const mobile of room.mobiles) {
      if (safeSend(mobile as WebSocket, message)) sent += 1;
    }
    return sent;
  }
}
