import { Router, type Request, type Response } from 'express';
import type { AppDeps } from '../app';
import { asyncHandler, requireCookies } from './common';
import { optionalInt } from '../utils/query';

const LIKED_SONGS_LIMIT = 50;
const PLAYLIST_LIMIT = 100;

export function createLibraryRouter(deps: AppDeps): Router {
  const router = Router();

  router.get(
    '/liked-songs',
    asyncHandler(async (req: Request, res: Response) => {
      requireCookies(deps);

      const limit = optionalInt(req, 'limit', LIKED_SONGS_LIMIT, 500);
      const page = optionalInt(req, 'page', 1);

      res.json(await deps.pythonBridge.getLikedSongs(limit, page));
    }),
  );

  router.get(
    '/playlists',
    asyncHandler(async (_req: Request, res: Response) => {
      requireCookies(deps);

      res.json(await deps.pythonBridge.getLibraryPlaylists());
    }),
  );

  router.get(
    '/playlists/:playlistId',
    asyncHandler(async (req: Request, res: Response) => {
      requireCookies(deps);

      const limit = optionalInt(req, 'limit', PLAYLIST_LIMIT, 500);
      const page = optionalInt(req, 'page', 1);

      res.json(await deps.pythonBridge.getPlaylist(req.params.playlistId, limit, page));
    }),
  );

  return router;
}
