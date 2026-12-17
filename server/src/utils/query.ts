import type { Request } from 'express';
import { AppError } from './errors';

/**
 * Query-string parsing for the REST routes.
 *
 * Express gives every query value as `string | string[] | ParsedQs`, so a route that
 * casts `req.query.limit as string` silently accepts `?limit=abc` and sends `NaN` to
 * python. These helpers reject that with a 400 before any bridge call.
 */

function rawValue(req: Request, name: string): string | undefined {
  const value = req.query[name];
  if (value === undefined) return undefined;
  if (typeof value === 'string') return value.trim() === '' ? undefined : value.trim();
  if (Array.isArray(value)) return rawValue({ query: { [name]: value[0] } } as Request, name);
  throw invalid(`${name} must be a single value`);
}

function invalid(message: string): AppError {
  return new AppError('INVALID_REQUEST', 400, message);
}

export function requiredString(req: Request, name: string): string {
  const value = rawValue(req, name);
  if (!value) throw invalid(`${name} is required`);
  return value;
}

export function optionalString(req: Request, name: string, fallback: string): string {
  return rawValue(req, name) ?? fallback;
}

/** One of `allowed` (case-insensitive), else `fallback`. */
export function optionalEnum(req: Request, name: string, allowed: readonly string[], fallback: string): string {
  const value = rawValue(req, name);
  if (value === undefined) return fallback;
  const match = allowed.find((candidate) => candidate.toLowerCase() === value.toLowerCase());
  if (!match) throw invalid(`${name} must be one of: ${allowed.join(', ')}`);
  return match;
}

/** Positive integer clamped to `max`. */
export function optionalInt(req: Request, name: string, fallback: number, max?: number): number {
  const value = rawValue(req, name);
  if (value === undefined) return fallback;
  const parsed = Number(value);
  if (!Number.isInteger(parsed) || parsed < 1) throw invalid(`${name} must be a positive integer`);
  return max === undefined ? parsed : Math.min(parsed, max);
}

const TRUE_VALUES = ['1', 'true', 'yes', 'on'];
const FALSE_VALUES = ['0', 'false', 'no', 'off'];

/** Accepts `1/true/yes/on` and `0/false/no/off`; anything else is a 400. */
export function optionalBool(req: Request, name: string, fallback: boolean): boolean {
  const value = rawValue(req, name);
  if (value === undefined) return fallback;
  const normalized = value.toLowerCase();
  if (TRUE_VALUES.includes(normalized)) return true;
  if (FALSE_VALUES.includes(normalized)) return false;
  throw invalid(`${name} must be a boolean (true/false)`);
}
