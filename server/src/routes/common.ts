import type { NextFunction, Request, RequestHandler, Response } from 'express';
import type { AppDeps } from '../app';
import { AppError } from '../utils/errors';

/**
 * Spec: "Cookie Header (Required for all REST endpoints)". Every REST handler calls
 * this first so an expired cookie surfaces as 401 instead of a YouTube-side failure.
 */
export function requireCookies(deps: AppDeps): string {
  const cookies = deps.cookieManager.getCookies();
  if (!cookies) {
    throw new AppError('UNAUTHENTICATED', 401, 'No valid cookies; open the extension to authenticate');
  }
  return cookies;
}

/**
 * Express 4 does not catch rejected promises, so every async handler is wrapped:
 * a bridge rejection must reach the error handler instead of hanging the request.
 */
export function asyncHandler(
  fn: (req: Request, res: Response, next: NextFunction) => Promise<unknown>,
): RequestHandler {
  return (req, res, next) => {
    void fn(req, res, next).catch(next);
  };
}
