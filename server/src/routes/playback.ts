import { Router, type Request, type Response } from 'express';
import type { AppDeps } from '../app';
import { asyncHandler, requireCookies } from './common';
import { optionalBool, optionalInt, optionalString } from '../utils/query';

/** Spec: watch-playlist `limit` defaults to 25. */
const DEFAULT_WATCH_LIMIT = 25;
const MAX_WATCH_LIMIT = 100;

export function createPlaybackRouter(deps: AppDeps): Router {
  const router = Router();

  router.get(
    '/stream/:videoId',
    asyncHandler(async (req: Request, res: Response) => {
      requireCookies(deps);

      // Stream URLs are signed for ~6h (spec Note 4); the bridge returns the
      // remaining lifetime so the Android app knows when to re-fetch.
      res.json(await deps.pythonBridge.getStreamUrl(req.params.videoId));
    }),
  );

  router.get(
    '/watch-playlist',
    asyncHandler(async (req: Request, res: Response) => {
      requireCookies(deps);

      const videoId = optionalString(req, 'videoId', '') || undefined;
      const radio = optionalBool(req, 'radio', false);
      const limit = optionalInt(req, 'limit', DEFAULT_WATCH_LIMIT, MAX_WATCH_LIMIT);

      res.json(await deps.pythonBridge.getWatchPlaylist({ videoId, radio, limit }));
    }),
  );

  /**
   * Polling fallback for a dropped WebSocket (spec Implementation Note 5).
   *
   * Intentionally cookie-free: the state already lives in memory, and a client
   * that dropped its socket is exactly the client whose cookies we may have just
   * rejected. `roomId` selects a room; without it the most recent room answers,
   * which is what a single-user Android app wants.
   */
  router.get(
    '/state',
    asyncHandler(async (req: Request, res: Response) => {
      const roomId = optionalString(req, 'roomId', '');
      const snapshot = roomId
        ? { roomId, state: deps.stateStore.get(roomId) }
        : deps.stateStore.getLatest();

      res.json({ ...snapshot.state, roomId: snapshot.roomId });
    }),
  );

  return router;
}
