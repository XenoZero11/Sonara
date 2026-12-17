export const ErrorCodes = {
  /**
   * Additive code, not in the spec's table: the spec never says what a bad query
   * string (`?limit=abc`, missing `q`) should return. 400 is the honest answer for a
   * request the server refuses to send to YouTube.
   */
  INVALID_REQUEST: 'INVALID_REQUEST',
  UNAUTHENTICATED: 'UNAUTHENTICATED',
  RATE_LIMITED: 'RATE_LIMITED',
  TRACK_UNAVAILABLE: 'TRACK_UNAVAILABLE',
  PLAYLIST_NOT_FOUND: 'PLAYLIST_NOT_FOUND',
  INTERNAL_ERROR: 'INTERNAL_ERROR',
} as const;

export type ErrorCode = (typeof ErrorCodes)[keyof typeof ErrorCodes];

/** HTTP status per spec's "Error Codes (REST + WS)" table. */
const STATUS_BY_CODE: Record<string, number> = {
  INVALID_REQUEST: 400,
  UNAUTHENTICATED: 401,
  RATE_LIMITED: 429,
  TRACK_UNAVAILABLE: 404,
  PLAYLIST_NOT_FOUND: 404,
  INTERNAL_ERROR: 500,
};

export class AppError extends Error {
  constructor(
    public code: string,
    public statusCode: number,
    message: string,
    public details?: unknown,
  ) {
    super(message);
    this.name = 'AppError';
    Object.setPrototypeOf(this, AppError.prototype);
  }
}

interface ErrorLike {
  code?: unknown;
  message?: unknown;
}

function isErrorLike(value: unknown): value is ErrorLike {
  return typeof value === 'object' && value !== null && ('code' in value || 'message' in value);
}

/**
 * Normalizes anything thrown anywhere in the stack (python bridge rejections carry a
 * `{code, message}` object, not an Error) into an AppError with the spec's status mapping.
 */
export function toAppError(err: unknown): AppError {
  if (err instanceof AppError) return err;

  let code: string = ErrorCodes.INTERNAL_ERROR;
  let message = 'Internal server error';
  let details: unknown;

  if (typeof err === 'string') {
    message = err;
  } else if (err instanceof Error) {
    message = err.message || message;
    const errCode = (err as unknown as ErrorLike).code;
    if (typeof errCode === 'string' && errCode in STATUS_BY_CODE) code = errCode;
  } else if (isErrorLike(err)) {
    if (typeof err.code === 'string' && err.code in STATUS_BY_CODE) code = err.code;
    if (typeof err.message === 'string' && err.message) message = err.message;
    details = err;
  }

  return new AppError(code, STATUS_BY_CODE[code] ?? 500, message, details);
}
