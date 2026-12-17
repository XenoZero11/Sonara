import { Router, type Request, type Response } from 'express';
import type { AppDeps } from '../app';
import { asyncHandler, requireCookies } from './common';
import {
  optionalBodyEnum,
  optionalBodyString,
  requiredBodyString,
  requiredStringArray,
  requiredTrackMoves,
} from '../utils/body';

/** Spec `POST /api/playlists` privacyStatus values. */
const PRIVACY_STATUSES = ['PUBLIC', 'UNLISTED', 'PRIVATE'] as const;

export function createPlaylistsRouter(deps: AppDeps): Router {
  const router = Router();

  router.post(
    '/playlists',
    asyncHandler(async (req: Request, res: Response) => {
      requireCookies(deps);

      const title = requiredBodyString(req.body, 'title');
      const description = optionalBodyString(req.body, 'description');
      const privacyStatus = optionalBodyEnum(req.body, 'privacyStatus', PRIVACY_STATUSES, 'PRIVATE');
      const sourcePlaylistId = optionalBodyString(req.body, 'sourcePlaylistId');

      const result = await deps.pythonBridge.createPlaylist({ title, description, privacyStatus, sourcePlaylistId });
      res.status(201).json(result);
    }),
  );

  router.post(
    '/playlists/:playlistId/tracks',
    asyncHandler(async (req: Request, res: Response) => {
      requireCookies(deps);

      const videoIds = requiredStringArray(req.body, 'videoIds');
      const sourcePlaylistId = optionalBodyString(req.body, 'sourcePlaylistId');

      const result = await deps.pythonBridge.addPlaylistItems(req.params.playlistId, videoIds, sourcePlaylistId);
      res.json(result);
    }),
  );

  router.delete(
    '/playlists/:playlistId/tracks',
    asyncHandler(async (req: Request, res: Response) => {
      requireCookies(deps);

      const setVideoIds = requiredStringArray(req.body, 'setVideoIds');

      const result = await deps.pythonBridge.removePlaylistItems(req.params.playlistId, setVideoIds);
      res.json(result);
    }),
  );

  router.patch(
    '/playlists/:playlistId/reorder',
    asyncHandler(async (req: Request, res: Response) => {
      requireCookies(deps);

      const trackMoves = requiredTrackMoves(req.body);

      const result = await deps.pythonBridge.reorderPlaylist(req.params.playlistId, trackMoves);
      res.json(result);
    }),
  );

  return router;
}
