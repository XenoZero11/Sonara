import { Router } from 'express';
import os from 'os';
import type { AppDeps } from '../app';

export interface PairingReport {
  serverUrls: string[];
}

export function createPairingRouter(
  deps: AppDeps,
  options?: {
    networkInterfaces?: () => NodeJS.Dict<os.NetworkInterfaceInfo[]>;
  }
): Router {
  const router = Router();

  router.get('/', (_req, res) => {
    const ifaces = options?.networkInterfaces?.() ?? os.networkInterfaces();
    const urls = new Set<string>();

    if (ifaces) {
      for (const infos of Object.values(ifaces)) {
        if (!infos) continue;
        for (const info of infos) {
          if (!info.family) continue;
          const isIpv4 = info.family === 'IPv4' || (info.family as unknown) === 4;
          if (!isIpv4 || info.internal) continue;

          const url = `http://${info.address}:${deps.config.port}`;
          if (urls.has(url)) continue;
          urls.add(url);
        }
      }
    }

    res.status(200).json({ serverUrls: [...urls] });
  });

  return router;
}
