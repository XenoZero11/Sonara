import type { Track } from '../python-bridge';

/**
 * The last state snapshot the extension reported for a room.
 *
 * Shapes match the spec's `STATE` payload (Server -> Mobile), so the same object
 * feeds the WebSocket broadcaster and the polling fallback
 * (`GET /api/playback/state`, spec Implementation Note 5) without translation.
 */

export interface PlaybackSnapshot {
  isPlaying: boolean;
  positionMs: number;
  volume?: number;
  muted?: boolean;
  shuffle?: boolean;
  repeatMode?: string;
  [key: string]: unknown;
}

export interface QueueSnapshot {
  currentIndex: number;
  tracks: Track[];
}

export interface FeedbackSnapshot {
  likeStatus?: string;
  [key: string]: unknown;
}

export interface PlaybackState {
  track: Track | null;
  playback: PlaybackSnapshot | null;
  queue: QueueSnapshot;
  feedback?: FeedbackSnapshot | null;
}

interface StoredState {
  state: PlaybackState;
  updatedAt: number;
}

export type StatePatch = Partial<Omit<PlaybackState, 'queue'>> & { queue?: Partial<QueueSnapshot> };

/** What a client sees before the extension has reported anything. */
export function emptyState(): PlaybackState {
  return { track: null, playback: null, queue: { currentIndex: -1, tracks: [] }, feedback: null };
}

function cloneState(state: PlaybackState): PlaybackState {
  return {
    track: state.track,
    playback: state.playback,
    queue: { currentIndex: state.queue.currentIndex, tracks: [...state.queue.tracks] },
    feedback: state.feedback ?? null,
  };
}

/**
 * In-memory per-room state.
 *
 * Deliberately tiny: the extension is the source of truth and pushes a full
 * snapshot, so the server never merges playback positions on its own. A restart
 * loses state, which the Android app handles by asking for `REQUEST_STATE`.
 */
export class StateStore {
  private readonly rooms = new Map<string, StoredState>();

  /** Replaces a room's snapshot and marks it the most recently updated room. */
  set(roomId: string, state: PlaybackState): void {
    this.rooms.set(roomId, { state: cloneState(state), updatedAt: Date.now() });
  }

  /**
   * Shallow-merges a partial update into a room's snapshot. Used for
   * `PLAYBACK_UPDATE` / `QUEUE_UPDATE` deltas that arrive without the full state.
   */
  patch(roomId: string, patch: StatePatch): PlaybackState {
    const current = this.rooms.get(roomId)?.state ?? emptyState();
    const next: PlaybackState = {
      track: patch.track !== undefined ? (patch.track as Track | null) : current.track,
      playback: (patch.playback !== undefined ? patch.playback : current.playback) as PlaybackSnapshot | null,
      queue: patch.queue
        ? {
            currentIndex: patch.queue.currentIndex ?? current.queue.currentIndex,
            tracks: patch.queue.tracks ? [...patch.queue.tracks] : [...current.queue.tracks],
          }
        : { currentIndex: current.queue.currentIndex, tracks: [...current.queue.tracks] },
      feedback: patch.feedback !== undefined ? patch.feedback : (current.feedback ?? null),
    };
    this.rooms.set(roomId, { state: next, updatedAt: Date.now() });
    return cloneState(next);
  }

  /** A room's snapshot, or the empty state when nothing has been reported. */
  get(roomId: string): PlaybackState {
    const stored = this.rooms.get(roomId);
    return stored ? cloneState(stored.state) : emptyState();
  }

  has(roomId: string): boolean {
    return this.rooms.has(roomId);
  }

  delete(roomId: string): void {
    this.rooms.delete(roomId);
  }

  clear(): void {
    this.rooms.clear();
  }

  get size(): number {
    return this.rooms.size;
  }

  /** The most recently updated snapshot across all rooms, or the empty state. */
  getLatest(): { roomId: string | null; state: PlaybackState } {
    let best: { roomId: string; stored: StoredState } | null = null;
    for (const [roomId, stored] of this.rooms) {
      if (!best || stored.updatedAt >= best.stored.updatedAt) {
        best = { roomId, stored };
      }
    }
    if (!best) return { roomId: null, state: emptyState() };
    return { roomId: best.roomId, state: cloneState(best.stored.state) };
  }
}
