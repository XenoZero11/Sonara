import type { Logger } from '../utils/logger';
import { withComponent } from '../utils/logger';
import { safeSend, type Envelope } from './message-types';
import type { ControlContext, ControlServer, MessageHandler } from './control-server';
import type { StateStore } from './state-store';

export interface MobileHandlerOptions {
  /** Used to reach the room's extension socket. */
  control: ControlServer;
  /** Serves `REQUEST_STATE` without waking the extension. */
  stateStore: StateStore;
  logger: Logger;
}

/** What the extension tab is told to do, plus the arguments it needs. */
interface ExtensionCommand {
  command: string;
  payload: Record<string, unknown>;
}

type BuildResult = { ok: true; value: ExtensionCommand } | { ok: false; message: string };

function ok(value: ExtensionCommand): BuildResult {
  return { ok: true, value };
}

function fail(message: string): BuildResult {
  return { ok: false, message };
}

function isPlainObject(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

function isFiniteNumber(value: unknown): value is number {
  return typeof value === 'number' && Number.isFinite(value);
}

/** Builds a command that needs no arguments (the extension flips its own UI). */
function bare(command: string): BuildResult {
  return ok({ command, payload: {} });
}

function withVideoId(type: string, payload: Record<string, unknown>): BuildResult {
  if (typeof payload.videoId !== 'string' || payload.videoId === '') {
    return fail(`${type} needs a "videoId" string`);
  }
  return ok({ command: type.toLowerCase(), payload: { videoId: payload.videoId } });
}

function buildSeek(payload: Record<string, unknown>): BuildResult {
  const { positionMs } = payload;
  if (!isFiniteNumber(positionMs) || positionMs < 0) {
    return fail('SEEK needs a non-negative "positionMs" number');
  }
  // The content script sets `video.currentTime`, which is in seconds.
  return ok({ command: 'seek', payload: { positionMs, time: positionMs / 1000 } });
}

function buildSetVolume(payload: Record<string, unknown>): BuildResult {
  const { volume } = payload;
  if (!isFiniteNumber(volume) || volume < 0 || volume > 1) {
    return fail('SET_VOLUME needs a "volume" number between 0 and 1');
  }
  return ok({ command: 'volume', payload: { volume } });
}

function buildSetMuted(payload: Record<string, unknown>): BuildResult {
  const { muted } = payload;
  if (typeof muted !== 'boolean') return fail('SET_MUTED needs a "muted" boolean');
  return ok({ command: 'mute', payload: { muted } });
}

function buildSetShuffle(payload: Record<string, unknown>): BuildResult {
  const { enabled } = payload;
  if (typeof enabled !== 'boolean') return fail('SET_SHUFFLE needs an "enabled" boolean');
  return ok({ command: 'shuffle', payload: { enabled } });
}

const REPEAT_MODES = ['NONE', 'ONE', 'ALL'] as const;

function buildSetRepeat(payload: Record<string, unknown>): BuildResult {
  const { mode } = payload;
  if (typeof mode !== 'string' || !REPEAT_MODES.includes(mode as (typeof REPEAT_MODES)[number])) {
    return fail(`SET_REPEAT needs a "mode" of ${REPEAT_MODES.join('/')}`);
  }
  return ok({ command: 'repeat', payload: { mode } });
}

function buildPlayTrack(payload: Record<string, unknown>): BuildResult {
  if (typeof payload.videoId !== 'string' || payload.videoId === '') {
    return fail('PLAY_TRACK needs a "videoId" string');
  }
  const args: Record<string, unknown> = { videoId: payload.videoId };
  if (payload.playlistId !== undefined) {
    if (typeof payload.playlistId !== 'string') return fail('PLAY_TRACK "playlistId" must be a string');
    args.playlistId = payload.playlistId;
  }
  if (payload.index !== undefined) {
    if (!isFiniteNumber(payload.index) || payload.index < 0) {
      return fail('PLAY_TRACK "index" must be a non-negative number');
    }
    args.index = payload.index;
  }
  return ok({ command: 'play_track', payload: args });
}

function buildPlayPlaylist(payload: Record<string, unknown>): BuildResult {
  if (typeof payload.playlistId !== 'string' || payload.playlistId === '') {
    return fail('PLAY_PLAYLIST needs a "playlistId" string');
  }
  const args: Record<string, unknown> = { playlistId: payload.playlistId };
  if (payload.shuffle !== undefined) {
    if (typeof payload.shuffle !== 'boolean') return fail('PLAY_PLAYLIST "shuffle" must be a boolean');
    args.shuffle = payload.shuffle;
  }
  if (payload.index !== undefined) {
    if (!isFiniteNumber(payload.index) || payload.index < 0) {
      return fail('PLAY_PLAYLIST "index" must be a non-negative number');
    }
    args.index = payload.index;
  }
  return ok({ command: 'play_playlist', payload: args });
}

/**
 * The command vocabulary the extension's content script acts on.
 *
 * `PLAY` maps to `toggle_play` because the plan pins it that way and the
 * extension's play button is a single toggle.
 */
const BUILDERS: Record<string, (payload: Record<string, unknown>) => BuildResult> = {
  PLAY: () => bare('toggle_play'),
  PAUSE: () => bare('pause'),
  TOGGLE_PLAY: () => bare('toggle_play'),
  NEXT: () => bare('next'),
  PREVIOUS: () => bare('prev'),
  LIKE: (payload) => withVideoId('LIKE', payload),
  DISLIKE: (payload) => withVideoId('DISLIKE', payload),
  SEEK: buildSeek,
  SET_VOLUME: buildSetVolume,
  SET_MUTED: buildSetMuted,
  SET_SHUFFLE: buildSetShuffle,
  SET_REPEAT: buildSetRepeat,
  PLAY_TRACK: buildPlayTrack,
  PLAY_PLAYLIST: buildPlayPlaylist,
  PLAY_RADIO: (payload) => {
    if (typeof payload.videoId !== 'string' || payload.videoId === '') {
      return fail('PLAY_RADIO needs a "videoId" string');
    }
    return ok({ command: 'play_radio', payload: { videoId: payload.videoId } });
  },
};

/**
 * Handles the commands an Android phone sends on `/ws/control`.
 *
 * The server owns no playback logic: every command is translated into the
 * extension's own vocabulary and forwarded to the desktop tab in the same room.
 * Only `REQUEST_STATE` and `PING` are answered locally, so a phone can still
 * read the last known state while the extension tab is closed.
 */
export class MobileHandler implements MessageHandler {
  private readonly control: ControlServer;
  private readonly stateStore: StateStore;
  private readonly logger: Logger;

  constructor(options: MobileHandlerOptions) {
    this.control = options.control;
    this.stateStore = options.stateStore;
    this.logger = withComponent(options.logger, 'ws-mobile');
  }

  handle(ctx: ControlContext, envelope: Envelope): void {
    if (envelope.type === 'REQUEST_STATE') {
      this.sendState(ctx, envelope);
      return;
    }
    if (envelope.type === 'PING') {
      this.sendPong(ctx, envelope);
      return;
    }

    const builder = BUILDERS[envelope.type];
    if (!builder) {
      this.logger.warn('unknown mobile message', { roomId: ctx.roomId, type: envelope.type });
      this.reject(ctx, envelope, `unknown message type ${envelope.type}`);
      return;
    }

    const payload = envelope.payload === undefined ? {} : envelope.payload;
    if (!isPlainObject(payload)) {
      this.reject(ctx, envelope, `${envelope.type} payload must be an object`);
      return;
    }

    const result = builder(payload);
    if (!result.ok) {
      this.reject(ctx, envelope, result.message);
      return;
    }

    const delivered = this.control.sendToExtension(ctx.roomId, {
      type: 'COMMAND',
      // Top-level `command`, matching the plan's contract and the extension's
      // own message shape (`{ type: 'COMMAND', command, payload }`).
      command: result.value.command,
      payload: result.value.payload,
      ...(envelope.requestId !== undefined ? { requestId: envelope.requestId } : {}),
    });

    if (!delivered) {
      this.reject(ctx, envelope, 'no extension is connected to this room', 'EXTENSION_OFFLINE');
      return;
    }
    this.logger.debug('forwarded command to extension', {
      roomId: ctx.roomId,
      type: envelope.type,
      command: result.value.command,
    });
  }

  private sendState(ctx: ControlContext, envelope: Envelope): void {
    safeSend(ctx.ws, {
      type: 'STATE',
      payload: this.stateStore.get(ctx.roomId),
      ...(envelope.requestId !== undefined ? { requestId: envelope.requestId } : {}),
    });
  }

  private sendPong(ctx: ControlContext, envelope: Envelope): void {
    safeSend(ctx.ws, {
      type: 'PONG',
      payload: { timestamp: Date.now() },
      ...(envelope.requestId !== undefined ? { requestId: envelope.requestId } : {}),
    });
  }

  private reject(ctx: ControlContext, envelope: Envelope, message: string, code = 'INVALID_REQUEST'): void {
    safeSend(ctx.ws, {
      type: 'ERROR',
      payload: { code, message },
      ...(envelope.requestId !== undefined ? { requestId: envelope.requestId } : {}),
    });
  }
}
