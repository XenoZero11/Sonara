import { Router, type Request, type Response } from 'express';
import type { AppDeps } from '../app';
import { asyncHandler, requireCookies } from './common';
import { optionalEnum, optionalInt, requiredString } from '../utils/query';

/** Spec `GET /api/search` filter values. */
const SEARCH_FILTERS = ['songs', 'artists', 'albums', 'playlists', 'videos'] as const;

/** Spec: default 20, max 50. */
const DEFAULT_LIMIT = 20;
const MAX_LIMIT = 50;

export function createSearchRouter(deps: AppDeps): Router {
  const router = Router();

  router.get(
    '/search',
    asyncHandler(async (req: Request, res: Response) => {
      requireCookies(deps);

      const q = requiredString(req, 'q');
      const filter = optionalEnum(req, 'filter', SEARCH_FILTERS, 'songs');
      const limit = optionalInt(req, 'limit', DEFAULT_LIMIT, MAX_LIMIT);
      const page = optionalInt(req, 'page', 1);

      // The bridge reads the cookie header from its CookieManager, so the header is
      // not threaded through the call signature.
      const result = await deps.pythonBridge.search(q, filter, limit, page);
      res.json(result);
    }),
  );

  return router;
}
