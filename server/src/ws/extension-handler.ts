import type { CookieManager } from '../auth/cookie-manager';
import type { Logger } from '../utils/logger';
import { withComponent } from '../utils/logger';
import { safeSend, type Envelope } from './message-types';
import type { ControlContext, MessageHandler } from './control-server';
import type { StateBroadcaster } from './state-broadcaster';
import type { FeedbackSnapshot, PlaybackSnapshot, QueueSnapshot, StatePatch, StateStore } from './state-store';
import type { Track } from '../python-bridge';

export interface ExtensionHandlerOptions {
  cookieManager: CookieManager;
  broadcaster: StateBroadcaster;
  stateStore: StateStore;
  logger: Logger;
}

function isPlainObject(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

/** A payload field that may be an object or explicit null, but nothing else. */
function optionalObject(value: unknown): boolean {
  return value === undefined || value === null || isPlainObject(value);
}

function reject(ctx: ControlContext, message: string): void {
  safeSend(ctx.ws, { type: 'ERROR', payload: { code: 'INVALID_REQUEST', message } });
}

/**
 * Turns an extension `STATE_UPDATE` payload into a full snapshot, or null when
 * the payload is not shaped like one. `queue` may be omitted; it defaults to the
 * empty queue so a track-only update still reads correctly.
 */
function toStatePatch(payload: unknown): StatePatch | null {
  if (!isPlainObject(payload)) return null;

  const { track, playback, queue, feedback } = payload;

  if (track !== undefined && track !== null && !isPlainObject(track)) return null;
  if (typeof track === 'object' && track !== null && typeof (track as Record<string, unknown>).videoId !== 'string') {
    return null;
  }
  if (!optionalObject(playback)) return null;
  if (!optionalObject(feedback)) return null;
  if (queue !== undefined && queue !== null) {
    if (!isPlainObject(queue)) return null;
    if (queue.tracks !== undefined && !Array.isArray(queue.tracks)) return null;
    if (queue.currentIndex !== undefined && typeof queue.currentIndex !== 'number') return null;
  }

  return {
    track: (track ?? null) as Track | null,
    playback: (playback ?? null) as PlaybackSnapshot | null,
    ...(queue !== undefined && queue !== null
      ? { queue: queue as Partial<QueueSnapshot> }
      : {}),
    feedback: (feedback ?? null) as FeedbackSnapshot | null,
  };
}

/**
 * Handles everything the Chrome extension sends on `/ws/control`.
 *
 * The extension is the source of truth for playback, so this handler only
 * forwards what it reports: cookies to the CookieManager, state to the
 * StateStore and the phones in the room.
 */
export class ExtensionHandler implements MessageHandler {
  private readonly cookieManager: CookieManager;
  private readonly broadcaster: StateBroadcaster;
  private readonly stateStore: StateStore;
  private readonly logger: Logger;

  constructor(options: ExtensionHandlerOptions) {
    this.cookieManager = options.cookieManager;
    this.broadcaster = options.broadcaster;
    this.stateStore = options.stateStore;
    this.logger = withComponent(options.logger, 'ws-extension');
  }

  handle(ctx: ControlContext, envelope: Envelope): void {
    switch (envelope.type) {
      case 'AUTH_HEADERS':
        this.onAuthHeaders(ctx, envelope);
        return;
      case 'STATE_UPDATE':
        this.onStateUpdate(ctx, envelope);
        return;
      case 'PLAYBACK_UPDATE':
        this.onPlaybackUpdate(ctx, envelope);
        return;
      case 'QUEUE_UPDATE':
        this.onQueueUpdate(ctx, envelope);
        return;
      case 'PHONE_CONNECTED':
      case 'PHONE_DISCONNECTED':
        // Informational only: the server already tracks mobiles per room.
        return;
      default:
        this.logger.warn('unknown extension message', { roomId: ctx.roomId, type: envelope.type });
        reject(ctx, `unknown message type ${envelope.type}`);
    }
  }

  private onAuthHeaders(ctx: ControlContext, envelope: Envelope): void {
    const payload = envelope.payload;
    if (!isPlainObject(payload) || typeof payload.headers !== 'string') {
      reject(ctx, 'AUTH_HEADERS payload needs a "headers" string');
      return;
    }
    this.cookieManager.setCookies(payload.headers);
    const stored = this.cookieManager.isValid();
    this.logger.info('extension pushed auth headers', { roomId: ctx.roomId, hasCookies: stored });
    if (!stored) this.broadcaster.broadcastError(ctx.roomId, 'UNAUTHENTICATED', 'extension sent an empty cookie header');
  }

  private onStateUpdate(ctx: ControlContext, envelope: Envelope): void {
    const patch = toStatePatch(envelope.payload);
    if (!patch) {
      reject(ctx, 'STATE_UPDATE payload must describe track/playback/queue');
      return;
    }
    const state = this.stateStore.patch(ctx.roomId, patch);
    const reached = this.broadcaster.broadcast(ctx.roomId, state);
    this.logger.debug('state update broadcast', { roomId: ctx.roomId, mobiles: reached });
  }

  private onPlaybackUpdate(ctx: ControlContext, envelope: Envelope): void {
    const payload = envelope.payload;
    if (!isPlainObject(payload)) {
      reject(ctx, 'PLAYBACK_UPDATE payload must be an object');
      return;
    }
    if (payload.isPlaying !== undefined && typeof payload.isPlaying !== 'boolean') {
      reject(ctx, 'PLAYBACK_UPDATE isPlaying must be a boolean');
      return;
    }
    if (payload.positionMs !== undefined && typeof payload.positionMs !== 'number') {
      reject(ctx, 'PLAYBACK_UPDATE positionMs must be a number');
      return;
    }

    const playback = payload as unknown as Partial<PlaybackSnapshot>;
    this.stateStore.patch(ctx.roomId, { playback: playback as PlaybackSnapshot });
    this.broadcaster.broadcastPlaybackUpdate(ctx.roomId, playback);
  }

  private onQueueUpdate(ctx: ControlContext, envelope: Envelope): void {
    const payload = envelope.payload;
    if (!isPlainObject(payload)) {
      reject(ctx, 'QUEUE_UPDATE payload must be an object');
      return;
    }
    if (payload.tracks !== undefined && !Array.isArray(payload.tracks)) {
      reject(ctx, 'QUEUE_UPDATE tracks must be an array');
      return;
    }
    if (payload.currentIndex !== undefined && typeof payload.currentIndex !== 'number') {
      reject(ctx, 'QUEUE_UPDATE currentIndex must be a number');
      return;
    }

    const queue = payload as unknown as Partial<QueueSnapshot>;
    this.stateStore.patch(ctx.roomId, { queue });
    this.broadcaster.broadcastQueueUpdate(ctx.roomId, queue);
  }
}
