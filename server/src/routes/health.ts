import { Router } from 'express';
import type { AppDeps, RoomCounts } from '../app';

/** Shape `/health` exposes to the Android app and the desktop extension popup. */
export interface HealthReport extends RoomCounts {
  status: 'ok';
  uptimeMs: number;
  pythonBridge: 'connected' | 'disconnected';
}

export interface HealthRouterOptions {
  /** Process start, so `uptimeMs` survives a re-created router. Defaults to now. */
  startedAt?: number;
}

/**
 * `GET /health` — the only route that needs neither cookies nor the Python
 * process, so a phone can tell "server up, bridge down" from "server down".
 *
 * Mounted at both `/health` (the spec's path) and `/api/health` (the path the
 * Android client polls).
 */
export function createHealthRouter(deps: AppDeps, options: HealthRouterOptions = {}): Router {
  const startedAt = options.startedAt ?? Date.now();
  const router = Router();

  router.get('/', (_req, res) => {
    const counts = deps.roomCounts();
    const report: HealthReport = {
      status: 'ok',
      uptimeMs: Date.now() - startedAt,
      pythonBridge: deps.pythonBridge.isRunning() ? 'connected' : 'disconnected',
      rooms: counts.rooms,
      mobiles: counts.mobiles,
      extensions: counts.extensions,
    };
    res.status(200).json(report);
  });

  return router;
}
