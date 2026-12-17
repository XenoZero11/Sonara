import { spawn, ChildProcessWithoutNullStreams } from 'child_process';
import fs from 'fs';
import path from 'path';
import type { CookieManager } from './auth/cookie-manager';
import { ErrorCodes } from './utils/errors';
import { createLogger, withComponent, type Logger } from './utils/logger';

/** Spec shapes (docs/.../2026-12-17-ytmusic-native-api-contract.md) the bridge relays. */
export interface Track {
  videoId: string;
  title: string;
  artists?: Array<{ name: string; id?: string }>;
  album?: { name?: string; id?: string } | null;
  duration?: string;
  durationSeconds?: number;
  thumbnails?: Array<{ url: string; width?: number; height?: number }>;
  isExplicit?: boolean;
  likeStatus?: string;
  feedbackTokens?: Record<string, string> | null;
  setVideoId?: string;
  [key: string]: unknown;
}

export interface SearchResult {
  results: Track[];
  totalResults?: number;
  nextPageToken?: string;
}

export interface LikedSongsResult {
  tracks: Track[];
  total?: number;
}

export interface LibraryPlaylist {
  playlistId: string;
  title: string;
  description?: string;
  thumbnails?: Array<{ url: string; width?: number; height?: number }>;
  trackCount?: number;
  author?: string;
  isOwner?: boolean;
}

export interface LibraryPlaylistsResult {
  playlists: LibraryPlaylist[];
}

export interface PlaylistResult {
  playlistId: string;
  title: string;
  tracks: Track[];
  totalTracks?: number;
}

export interface StreamInfo {
  url: string;
  expiresIn: number;
  quality: string;
  mimeType: string;
}

export interface WatchPlaylistResult {
  tracks: Track[];
}

export interface CreatePlaylistResult {
  playlistId: string;
  title: string;
}

export interface MutationResult {
  success: boolean;
}

export interface TrackMove {
  setVideoId: string;
  newIndex: number;
}

export interface PythonBridgeOptions {
  /** Interpreter that runs `scriptPath`. `python` on this machine, `node` in unit tests. */
  pythonPath: string;
  cookieManager: CookieManager;
  /** Overrides the default `server/python/ytmusic_bridge.py` lookup (used by tests). */
  scriptPath?: string;
  logger?: Logger;
  /** Per-request ceiling; a hung python call must not hang an HTTP request forever. */
  requestTimeoutMs?: number;
}

interface PendingCall {
  resolve: (value: unknown) => void;
  reject: (reason: unknown) => void;
  timer: NodeJS.Timeout;
}

interface BridgeError {
  code: string;
  message: string;
}

function defaultScriptPath(): string {
  const candidates = [
    path.join(__dirname, '..', 'python', 'ytmusic_bridge.py'),
    path.join(process.cwd(), 'python', 'ytmusic_bridge.py'),
  ];
  return candidates.find((candidate) => fs.existsSync(candidate)) ?? candidates[0];
}

/**
 * Long-lived `python/ytmusic_bridge.py` child process spoken to over newline-delimited
 * JSON on stdin/stdout.
 *
 * One process is reused across requests (spawn cost is ~200ms for Python + ytmusicapi
 * imports), so every request carries an `id` and the bridge answers with the same id.
 * If the child dies the pending calls are rejected and the next call respawns it.
 */
export class PythonBridge {
  private child: ChildProcessWithoutNullStreams | null = null;
  private readonly pending = new Map<number, PendingCall>();
  private nextId = 1;
  private stdoutBuffer = '';
  private readonly scriptPath: string;
  private readonly logger: Logger;
  private readonly requestTimeoutMs: number;

  constructor(private readonly options: PythonBridgeOptions) {
    this.scriptPath = options.scriptPath ?? defaultScriptPath();
    this.logger = withComponent(options.logger ?? createLogger(), 'python-bridge');
    this.requestTimeoutMs = options.requestTimeoutMs ?? 60_000;
  }

  // ---- API surface: one method per plan Task 4 "Methods" entry -----------------

  search(query: string, filter = 'songs', limit = 20, page = 1): Promise<SearchResult> {
    return this.call('search', { query, filter, limit, page });
  }

  getLikedSongs(limit = 50, page = 1): Promise<LikedSongsResult> {
    return this.call('get_liked_songs', { limit, page });
  }

  getLibraryPlaylists(limit = 50): Promise<LibraryPlaylistsResult> {
    return this.call('get_library_playlists', { limit });
  }

  getPlaylist(playlistId: string, limit = 100, page = 1): Promise<PlaylistResult> {
    return this.call('get_playlist', { playlistId, limit, page });
  }

  getStreamUrl(videoId: string): Promise<StreamInfo> {
    return this.call('get_stream_url', { videoId });
  }

  getWatchPlaylist(options: { videoId?: string; radio?: boolean; limit?: number } = {}): Promise<WatchPlaylistResult> {
    return this.call('get_watch_playlist', {
      videoId: options.videoId ?? null,
      radio: options.radio ?? false,
      limit: options.limit ?? 25,
    });
  }

  createPlaylist(input: {
    title: string;
    description?: string;
    privacyStatus?: string;
    sourcePlaylistId?: string;
  }): Promise<CreatePlaylistResult> {
    return this.call('create_playlist', input);
  }

  addPlaylistItems(playlistId: string, videoIds: string[], sourcePlaylistId?: string): Promise<MutationResult> {
    return this.call('add_playlist_items', { playlistId, videoIds, sourcePlaylistId: sourcePlaylistId ?? null });
  }

  removePlaylistItems(playlistId: string, setVideoIds: string[]): Promise<MutationResult> {
    return this.call('remove_playlist_items', { playlistId, setVideoIds });
  }

  reorderPlaylist(playlistId: string, trackMoves: TrackMove[]): Promise<MutationResult> {
    return this.call('reorder_playlist', { playlistId, trackMoves });
  }

  getArtist(browseId: string): Promise<Record<string, unknown>> {
    return this.call('get_artist', { browseId });
  }

  getAlbum(browseId: string): Promise<Record<string, unknown>> {
    return this.call('get_album', { browseId });
  }

  getHome(): Promise<Record<string, unknown>> {
    return this.call('get_home', {});
  }

  getSearchSuggestions(query: string): Promise<Record<string, unknown>> {
    return this.call('get_search_suggestions', { query });
  }

  /** True while a live child process is attached. `/health` reports this. */
  isRunning(): boolean {
    return this.child !== null;
  }

  /** Kills the interpreter; used by graceful shutdown and tests. */
  close(): void {
    this.failAll({ code: ErrorCodes.INTERNAL_ERROR, message: 'Bridge closed' });
    const child = this.child;
    this.child = null;
    if (child && !child.killed) {
      child.kill();
    }
  }

  // ---- transport --------------------------------------------------------------

  private call<T>(method: string, params: Record<string, unknown>): Promise<T> {
    const child = this.ensureChild();
    const id = this.nextId++;
    const cookies = this.options.cookieManager.getCookies();

    return new Promise<T>((resolve, reject) => {
      const timer = setTimeout(() => {
        this.pending.delete(id);
        this.logger.warn('Bridge request timed out', { method, id, timeoutMs: this.requestTimeoutMs });
        reject({ code: ErrorCodes.INTERNAL_ERROR, message: `Bridge request timed out: ${method}` } satisfies BridgeError);
      }, this.requestTimeoutMs);
      // Do not hold the process open just for this timer.
      timer.unref?.();

      this.pending.set(id, { resolve: resolve as (value: unknown) => void, reject, timer });

      const line = `${JSON.stringify({ method, params, cookies, id })}\n`;
      child.stdin.write(line, (err) => {
        if (!err) return;
        this.pending.delete(id);
        clearTimeout(timer);
        reject({ code: ErrorCodes.INTERNAL_ERROR, message: `Bridge write failed: ${err.message}` } satisfies BridgeError);
      });
    });
  }

  private ensureChild(): ChildProcessWithoutNullStreams {
    if (this.child) return this.child;

    this.logger.info('Spawning python bridge', { pythonPath: this.options.pythonPath, scriptPath: this.scriptPath });
    const child = spawn(this.options.pythonPath, [this.scriptPath], {
      stdio: ['pipe', 'pipe', 'pipe'],
      windowsHide: true,
    }) as ChildProcessWithoutNullStreams;

    child.stdout.setEncoding('utf8');
    child.stdout.on('data', (chunk: string) => this.onStdout(chunk));

    child.stderr.setEncoding('utf8');
    child.stderr.on('data', (chunk: string) => {
      this.logger.warn('Bridge stderr', { output: chunk.trim() });
    });

    child.on('error', (err) => {
      this.logger.error('Bridge process error', { error: err.message });
      if (this.child === child) this.child = null;
      this.failAll({ code: ErrorCodes.INTERNAL_ERROR, message: `Bridge process error: ${err.message}` });
    });

    child.on('exit', (code, signal) => {
      this.logger.warn('Bridge process exited', { code, signal });
      if (this.child === child) this.child = null;
      this.failAll({ code: ErrorCodes.INTERNAL_ERROR, message: `Bridge process exited (code ${code})` });
    });

    this.child = child;
    return child;
  }

  private onStdout(chunk: string): void {
    this.stdoutBuffer += chunk;
    let newline = this.stdoutBuffer.indexOf('\n');
    while (newline !== -1) {
      const line = this.stdoutBuffer.slice(0, newline).trim();
      this.stdoutBuffer = this.stdoutBuffer.slice(newline + 1);
      if (line) this.onLine(line);
      newline = this.stdoutBuffer.indexOf('\n');
    }
  }

  private onLine(line: string): void {
    let message: { id?: number; result?: unknown; error?: BridgeError };
    try {
      message = JSON.parse(line);
    } catch {
      // Python tracebacks or prints that leaked onto stdout: log, never crash.
      this.logger.warn('Unparseable bridge output', { output: line });
      return;
    }

    const pending = typeof message.id === 'number' ? this.pending.get(message.id) : undefined;
    if (!pending) {
      this.logger.warn('Bridge response for unknown id', { id: message.id });
      return;
    }

    this.pending.delete(message.id as number);
    clearTimeout(pending.timer);

    if (message.error) {
      pending.reject(message.error);
      return;
    }
    pending.resolve(message.result);
  }

  private failAll(error: BridgeError): void {
    for (const [id, pending] of this.pending) {
      clearTimeout(pending.timer);
      pending.reject(error);
      this.pending.delete(id);
    }
  }
}
