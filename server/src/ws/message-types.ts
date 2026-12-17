import type { WebSocket } from 'ws';

/**
 * Every message on `/ws/control` uses the spec's envelope:
 * `{ type, payload?, requestId? }` (see docs/.../2026-12-17-ytmusic-native-api-contract.md).
 */
export interface Envelope<T = unknown> {
  type: string;
  payload?: T;
  /** Android may send this to correlate a reply; echoed on ERROR responses. */
  requestId?: string;
  /**
   * Server -> extension only: the content script's own command name
   * (`toggle_play`, `next`, `seek`, ...). The plan's contract puts it at the
   * top level, next to `payload`, which still carries the arguments.
   */
  command?: string;
}

export type ClientRole = 'mobile' | 'extension';

export const ROLES: readonly ClientRole[] = ['mobile', 'extension'];

/** Spec: room IDs are emitted by the extension as `ytm_[a-z0-9]{6}`. */
export const ROOM_ID_PATTERN = /^ytm_[a-z0-9]{6}$/;

export const CONTROL_PATH = '/ws/control';

/** WebSocket close code for a bad role/roomId (RFC 6455 "policy violation"). */
export const CLOSE_POLICY_VIOLATION = 1008;

/** Mobile -> server command types (spec "Mobile → Server (Commands)"). */
export const MOBILE_COMMAND_TYPES = [
  'PLAY',
  'PAUSE',
  'TOGGLE_PLAY',
  'NEXT',
  'PREVIOUS',
  'SEEK',
  'SET_VOLUME',
  'SET_MUTED',
  'SET_SHUFFLE',
  'SET_REPEAT',
  'PLAY_TRACK',
  'PLAY_PLAYLIST',
  'PLAY_RADIO',
  'LIKE',
  'DISLIKE',
  'REQUEST_STATE',
  'PING',
] as const;

export type MobileCommandType = (typeof MOBILE_COMMAND_TYPES)[number];

/** Extension -> server message types (auth bridge + state ingest). */
export const EXTENSION_MESSAGE_TYPES = [
  'AUTH_HEADERS',
  'STATE_UPDATE',
  'PLAYBACK_UPDATE',
  'QUEUE_UPDATE',
  'PHONE_CONNECTED',
  'PHONE_DISCONNECTED',
] as const;

export type ExtensionMessageType = (typeof EXTENSION_MESSAGE_TYPES)[number];

/** Server -> mobile message types. */
export type ServerToMobileType = 'STATE' | 'PLAYBACK_UPDATE' | 'QUEUE_UPDATE' | 'ERROR' | 'PONG';

/** Server -> extension message types. */
export type ServerToExtensionType = 'COMMAND';

export interface ErrorPayload {
  code: string;
  message: string;
}

/**
 * Parses a raw socket frame into an envelope, or null when the client sent
 * something that is not a JSON object with a string `type`.
 */
export function parseEnvelope(raw: unknown): Envelope | null {
  if (typeof raw !== 'string') return null;
  let parsed: unknown;
  try {
    parsed = JSON.parse(raw);
  } catch {
    return null;
  }
  if (typeof parsed !== 'object' || parsed === null || Array.isArray(parsed)) return null;
  const envelope = parsed as Envelope;
  if (typeof envelope.type !== 'string' || envelope.type === '') return null;
  return envelope;
}

export function asRawString(raw: unknown): string {
  if (typeof raw === 'string') return raw;
  if (Buffer.isBuffer(raw)) return raw.toString('utf8');
  return String(raw);
}

/** Sends a message, swallowing the throw that a half-closed socket raises. */
export function safeSend(ws: WebSocket, message: Envelope): boolean {
  if (ws.readyState !== ws.OPEN) return false;
  try {
    ws.send(JSON.stringify(message));
    return true;
  } catch {
    // A socket can close between the readyState check and the write.
    return false;
  }
}
