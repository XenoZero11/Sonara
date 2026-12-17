import type { Express, NextFunction, Request, RequestHandler, Response } from 'express';
import { loadConfig, type Config } from './config';
import type { CookieManager } from './auth/cookie-manager';
import type { PythonBridge } from './python-bridge';
import { AppError, toAppError } from './utils/errors';
import { createLogger, type Logger } from './utils/logger';

/** Dependencies every route module receives; keeps route files free of singletons. */
export interface AppDeps {
  cookieManager: CookieManager;
  pythonBridge: PythonBridge;
  logger: Logger;
  config: Config;
}

export interface CreateAppOptions {
  cookieManager: CookieManager;
  pythonBridge: PythonBridge;
  logger?: Logger;
  config?: Config;
}

/**
 * Builds the Express app without binding a port so integration tests can drive it
 * through supertest. `src/index.ts` is the only place that calls `listen()`.
 */
export function createApp(options: CreateAppOptions): Express {
  // Imported lazily so a route module can never create a require cycle with app.ts.
  const express = require('express') as typeof import('express');
  const app = express();

  const deps: AppDeps = {
    cookieManager: options.cookieManager,
    pythonBridge: options.pythonBridge,
    logger: options.logger ?? createLogger(),
    config: options.config ?? loadConfig(),
  };

  app.use(express.json({ limit: '1mb' }));
  app.use(corsAllowAll);

  const { createSearchRouter } = require('./routes/search') as typeof import('./routes/search');
  const { createLibraryRouter } = require('./routes/library') as typeof import('./routes/library');

  app.use('/api', createSearchRouter(deps));
  app.use('/api/library', createLibraryRouter(deps));

  app.use(notFoundHandler);
  app.use(errorHandler(deps.logger));

  return app;
}

/** Spec Global Constraints: the Android app and extension are not same-origin. */
const corsAllowAll: RequestHandler = (req, res, next) => {
  res.setHeader('Access-Control-Allow-Origin', '*');
  res.setHeader('Access-Control-Allow-Methods', 'GET,POST,PATCH,DELETE,OPTIONS');
  res.setHeader('Access-Control-Allow-Headers', 'Content-Type, Cookie');
  if (req.method === 'OPTIONS') {
    res.status(204).end();
    return;
  }
  next();
};

const notFoundHandler: RequestHandler = (req, res) => {
  res.status(404).json({ error: { code: 'INTERNAL_ERROR', message: `Not found: ${req.method} ${req.path}` } });
};

/**
 * Single place that turns any thrown value (AppError, python bridge `{code, message}`,
 * unknown crash) into the spec's `{error: {code, message}}` body with the mapped status.
 */
export function errorHandler(logger: Logger) {
  return (err: unknown, req: Request, res: Response, next: NextFunction): void => {
    const appError: AppError = toAppError(err);
    if (appError.statusCode >= 500) {
      logger.error('Request failed', {
        method: req.method,
        path: req.path,
        code: appError.code,
        message: appError.message,
      });
    }
    if (res.headersSent) {
      next(err);
      return;
    }
    res.status(appError.statusCode).json({ error: { code: appError.code, message: appError.message } });
  };
}
