import type { IncomingMessage, Server as HttpServer } from 'http';
import type { Duplex } from 'stream';
import { WebSocketServer, WebSocket, type RawData } from 'ws';
import type { Config } from '../config';
import type { CookieManager } from '../auth/cookie-manager';
import { withComponent, type Logger } from '../utils/logger';
import type { StateStore } from './state-store';
import {
  CLOSE_POLICY_VIOLATION,
  CONTROL_PATH,
  ROLES,
  ROOM_ID_PATTERN,
  asRawString,
  parseEnvelope,
  safeSend,
  type ClientRole,
  type Envelope,
} from './message-types';

/** One room = one desktop browser tab plus the phones controlling it. */
export interface Room {
  extension: WebSocket | null;
  mobiles: Set<WebSocket>;
}

/** What a message handler knows about the socket it is serving. */
export interface ControlContext {
  role: ClientRole;
  roomId: string;
  ws: WebSocket;
}

/**
 * A per-role message handler. Task 9 (mobile) and Task 10 (extension) supply
 * these; the core server stays free of command semantics.
 */
export interface MessageHandler {
  handle(ctx: ControlContext, envelope: Envelope): void | Promise<void>;
}

export interface ControlServerOptions {
  config: Config;
  logger: Logger;
  stateStore: StateStore;
  /** Task 9. When absent, mobile commands are ignored (still counted as connected). */
  mobileHandler?: MessageHandler;
  /** Task 10. When absent, extension messages are ignored. */
  extensionHandler?: MessageHandler;
  /** Overridable for tests; defaults to `options.config`. */
  cookieManager?: CookieManager;
}

interface RoomCounts {
  rooms: number;
  mobiles: number;
  extensions: number;
}

interface PingState {
  /** When the outstanding ping was sent, or null while awaiting the next one. */
  pendingSince: number | null;
}

/**
 * The `/ws/control` endpoint: room bookkeeping, role validation, liveness.
 *
 * Runs in `noServer` mode so the same HTTP server on port 8766 carries REST and
 * WebSocket traffic (spec pins one port, `ws://<DESKTOP_IP>:8766/ws/control`).
 */
export class ControlServer {
  private readonly rooms = new Map<string, Room>();
  private readonly logger: Logger;
  private readonly config: Config;
  private readonly stateStore: StateStore;
  private mobileHandler?: MessageHandler;
  private extensionHandler?: MessageHandler;
  /** Set after construction: a handler needs this server's own room map. */
  setMobileHandler(handler: MessageHandler | undefined): void {
    this.mobileHandler = handler;
  }

  setExtensionHandler(handler: MessageHandler | undefined): void {
    this.extensionHandler = handler;
  }
  private readonly wss: WebSocketServer;
  private readonly pingState = new Map<WebSocket, PingState>();
  private heartbeatTimer: NodeJS.Timeout | null = null;
  private httpServer: HttpServer | null = null;
  constructor(options: ControlServerOptions) {
    this.config = options.config;
    this.logger = withComponent(options.logger, 'ws-control');
    this.stateStore = options.stateStore;
    this.mobileHandler = options.mobileHandler;
    this.extensionHandler = options.extensionHandler;
    this.wss = new WebSocketServer({ noServer: true });
  }

  /** Attaches the upgrade listener to an existing HTTP server. */
  start(httpServer: HttpServer): void {
    this.httpServer = httpServer;
    httpServer.on('upgrade', this.handleUpgrade);
    this.startHeartbeat();
    this.logger.info('control server attached', { path: CONTROL_PATH });
  }

  /** The live room map. Read-only for callers; the broadcaster only iterates. */
  getRooms(): ReadonlyMap<string, Room> {
    return this.rooms;
  }

  counts(): RoomCounts {
    let mobiles = 0;
    let extensions = 0;
    for (const room of this.rooms.values()) {
      mobiles += room.mobiles.size;
      if (room.extension) extensions += 1;
    }
    return { rooms: this.rooms.size, mobiles, extensions };
  }

  /** Registers a mobile in a room, creating the room on first sight. */
  addMobile(roomId: string, ws: WebSocket): Room {
    const room = this.ensureRoom(roomId);
    room.mobiles.add(ws);
    return room;
  }

  removeMobile(roomId: string, ws: WebSocket): void {
    const room = this.rooms.get(roomId);
    if (!room) return;
    room.mobiles.delete(ws);
    this.pruneRoom(roomId);
  }

  /** Installs (or replaces) the room's extension. Returns the socket replaced, if any. */
  setExtension(roomId: string, ws: WebSocket): WebSocket | null {
    const room = this.ensureRoom(roomId);
    const previous = room.extension;
    room.extension = ws;
    return previous === ws ? null : previous;
  }

  clearExtension(roomId: string, ws: WebSocket): void {
    const room = this.rooms.get(roomId);
    if (!room) return;
    // Only the owning socket may vacate the slot.
    if (room.extension === ws) room.extension = null;
    this.pruneRoom(roomId);
  }

  /** Sends one envelope to every mobile in a room. Returns how many were reached. */
  sendToMobiles(roomId: string, message: Envelope): number {
    const room = this.rooms.get(roomId);
    if (!room) return 0;
    let sent = 0;
    for (const mobile of room.mobiles) {
      if (safeSend(mobile, message)) sent += 1;
    }
    return sent;
  }

  /** Sends one envelope to the room's extension. Returns whether it was reached. */
  sendToExtension(roomId: string, message: Envelope): boolean {
    const room = this.rooms.get(roomId);
    if (!room?.extension) return false;
    return safeSend(room.extension, message);
  }

  async close(): Promise<void> {
    this.stopHeartbeat();
    if (this.httpServer) {
      this.httpServer.off('upgrade', this.handleUpgrade);
      this.httpServer = null;
    }
    for (const room of this.rooms.values()) {
      for (const mobile of room.mobiles) mobile.terminate();
      room.extension?.terminate();
    }
    this.rooms.clear();
    this.pingState.clear();
    await new Promise<void>((resolve) => this.wss.close(() => resolve()));
  }

  // ---- upgrade + connection ---------------------------------------------------

  private readonly handleUpgrade = (req: IncomingMessage, socket: Duplex, head: Buffer): void => {
    let url: URL;
    try {
      url = new URL(req.url ?? '', 'http://localhost');
    } catch {
      socket.destroy();
      return;
    }

    if (url.pathname !== CONTROL_PATH) {
      socket.destroy();
      return;
    }

    const role = url.searchParams.get('role');
    const roomId = url.searchParams.get('roomId');

    this.wss.handleUpgrade(req, socket, head, (ws) => {
      // Validate after the handshake so the client sees a close code instead of
      // a bare HTTP 400, which the Android WebSocket API reports as "abnormal".
      if (!role || !ROLES.includes(role as ClientRole)) {
        this.logger.warn('rejecting websocket: bad role', { role, roomId });
        ws.close(CLOSE_POLICY_VIOLATION, 'role must be mobile or extension');
        return;
      }
      if (!roomId || !ROOM_ID_PATTERN.test(roomId)) {
        this.logger.warn('rejecting websocket: bad roomId', { role, roomId });
        ws.close(CLOSE_POLICY_VIOLATION, 'roomId must match ytm_[a-z0-9]{6}');
        return;
      }

      this.onConnection(ws, role as ClientRole, roomId);
    });
  };

  private onConnection(ws: WebSocket, role: ClientRole, roomId: string): void {
    this.pingState.set(ws, { pendingSince: null });
    ws.on('pong', () => this.onPong(ws));
    ws.on('error', (err) => this.logger.warn('websocket error', { role, roomId, error: err.message }));
    ws.on('message', (raw: RawData) => this.onMessage(ws, role, roomId, raw));
    ws.on('close', () => this.onClose(ws, role, roomId));

    if (role === 'extension') {
      const replaced = this.setExtension(roomId, ws);
      if (replaced) {
        // A refreshed tab must not leave a zombie owner behind.
        replaced.close(1000, 'replaced by a newer extension connection');
      }
      this.logger.info('extension connected', { roomId, ...this.counts() });
      return;
    }

    this.addMobile(roomId, ws);
    this.logger.info('mobile connected', { roomId, ...this.counts() });
    // Spec: the mobile gets the full state the moment it connects.
    safeSend(ws, { type: 'STATE', payload: this.stateStore.get(roomId) });
  }

  private onClose(ws: WebSocket, role: ClientRole, roomId: string): void {
    this.pingState.delete(ws);
    if (role === 'extension') this.clearExtension(roomId, ws);
    else this.removeMobile(roomId, ws);
    this.logger.info('client disconnected', { role, roomId, ...this.counts() });
  }

  private onMessage(ws: WebSocket, role: ClientRole, roomId: string, raw: RawData): void {
    const envelope = parseEnvelope(asRawString(raw));
    if (!envelope) {
      safeSend(ws, {
        type: 'ERROR',
        payload: { code: 'INVALID_REQUEST', message: 'expected a JSON object with a string "type"' },
      });
      return;
    }

    const handler = role === 'mobile' ? this.mobileHandler : this.extensionHandler;
    if (!handler) return;

    const ctx: ControlContext = { role, roomId, ws };
    void Promise.resolve(handler.handle(ctx, envelope)).catch((err: unknown) => {
      const message = err instanceof Error ? err.message : String(err);
      this.logger.error('message handler failed', { role, roomId, type: envelope.type, error: message });
      safeSend(ws, { type: 'ERROR', payload: { code: 'INTERNAL_ERROR', message } });
    });
  }

  // ---- liveness ---------------------------------------------------------------

  private startHeartbeat(): void {
    if (this.heartbeatTimer) return;
    const intervalMs = Math.max(10, this.config.wsPingIntervalMs);
    const timeoutMs = this.config.wsPongTimeoutMs;
    this.heartbeatTimer = setInterval(() => {
      const now = Date.now();
      for (const [ws, state] of this.pingState) {
        if (ws.readyState !== ws.OPEN) continue;
        if (state.pendingSince !== null && now - state.pendingSince >= timeoutMs) {
          this.logger.warn('terminating unresponsive client', { silentMs: now - state.pendingSince });
          ws.terminate();
          continue;
        }
        if (state.pendingSince === null) {
          state.pendingSince = now;
          ws.ping();
        }
      }
    }, intervalMs);
    // Never keep the process alive just for the heartbeat.
    this.heartbeatTimer.unref?.();
  }

  private stopHeartbeat(): void {
    if (!this.heartbeatTimer) return;
    clearInterval(this.heartbeatTimer);
    this.heartbeatTimer = null;
  }

  private onPong(ws: WebSocket): void {
    const state = this.pingState.get(ws);
    if (state) state.pendingSince = null;
  }

  // ---- rooms ------------------------------------------------------------------

  private ensureRoom(roomId: string): Room {
    let room = this.rooms.get(roomId);
    if (!room) {
      room = { extension: null, mobiles: new Set() };
      this.rooms.set(roomId, room);
    }
    return room;
  }

  /** Rooms exist only while someone is in them. */
  private pruneRoom(roomId: string): void {
    const room = this.rooms.get(roomId);
    if (!room) return;
    if (room.extension === null && room.mobiles.size === 0) this.rooms.delete(roomId);
  }
}
