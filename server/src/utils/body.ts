import { AppError } from './errors';

/**
 * JSON body validation for the mutating playlist routes.
 *
 * A route that trusts `req.body` will happily forward `undefined` ids to python
 * and turn a bad Android payload into a 500. These helpers answer 400 instead.
 */

function invalid(message: string): AppError {
  return new AppError('INVALID_REQUEST', 400, message);
}

function asObject(body: unknown, what = 'body'): Record<string, unknown> {
  if (typeof body !== 'object' || body === null || Array.isArray(body)) {
    throw invalid(`${what} must be a JSON object`);
  }
  return body as Record<string, unknown>;
}

export function optionalBodyString(body: unknown, name: string): string | undefined {
  const value = asObject(body)[name];
  if (value === undefined || value === null) return undefined;
  if (typeof value !== 'string' || value.trim() === '') throw invalid(`${name} must be a non-empty string`);
  return value.trim();
}

export function requiredBodyString(body: unknown, name: string): string {
  const value = optionalBodyString(body, name);
  if (value === undefined) throw invalid(`${name} is required`);
  return value;
}

/** Non-empty array of non-empty strings, e.g. `videoIds` / `setVideoIds`. */
export function requiredStringArray(body: unknown, name: string): string[] {
  const value = asObject(body)[name];
  if (!Array.isArray(value) || value.length === 0) throw invalid(`${name} must be a non-empty array`);
  return value.map((item, index) => {
    if (typeof item !== 'string' || item.trim() === '') {
      throw invalid(`${name}[${index}] must be a non-empty string`);
    }
    return item.trim();
  });
}

/** One of `allowed` (case-insensitive), defaulting when absent. */
export function optionalBodyEnum(body: unknown, name: string, allowed: readonly string[], fallback: string): string {
  const value = optionalBodyString(body, name);
  if (value === undefined) return fallback;
  const match = allowed.find((candidate) => candidate.toLowerCase() === value.toLowerCase());
  if (!match) throw invalid(`${name} must be one of: ${allowed.join(', ')}`);
  return match;
}

export interface BodyTrackMove {
  setVideoId: string;
  newIndex: number;
}

/** `[{setVideoId, newIndex}]` with non-negative integer indices, per spec. */
export function requiredTrackMoves(body: unknown, name = 'trackMoves'): BodyTrackMove[] {
  const value = asObject(body)[name];
  if (!Array.isArray(value) || value.length === 0) throw invalid(`${name} must be a non-empty array`);
  return value.map((item, index) => {
    const move = asObject(item, `${name}[${index}]`);
    const { setVideoId, newIndex } = move;
    if (typeof setVideoId !== 'string' || setVideoId.trim() === '') {
      throw invalid(`${name}[${index}].setVideoId must be a non-empty string`);
    }
    if (typeof newIndex !== 'number' || !Number.isInteger(newIndex) || newIndex < 0) {
      throw invalid(`${name}[${index}].newIndex must be a non-negative integer`);
    }
    return { setVideoId: setVideoId.trim(), newIndex };
  });
}
