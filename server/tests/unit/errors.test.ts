import { AppError, ErrorCodes, toAppError } from '../../src/utils/errors';

describe('AppError', () => {
  test('carries code, statusCode and details', () => {
    const err = new AppError('UNAUTHENTICATED', 401, 'No valid cookies', { hint: 'reauth' });
    expect(err).toBeInstanceOf(Error);
    expect(err).toBeInstanceOf(AppError);
    expect(err.name).toBe('AppError');
    expect(err.code).toBe('UNAUTHENTICATED');
    expect(err.statusCode).toBe(401);
    expect(err.message).toBe('No valid cookies');
    expect(err.details).toEqual({ hint: 'reauth' });
  });

  test('ErrorCodes contain every code in the spec table', () => {
    expect(ErrorCodes).toMatchObject({
      UNAUTHENTICATED: 'UNAUTHENTICATED',
      RATE_LIMITED: 'RATE_LIMITED',
      TRACK_UNAVAILABLE: 'TRACK_UNAVAILABLE',
      PLAYLIST_NOT_FOUND: 'PLAYLIST_NOT_FOUND',
      INTERNAL_ERROR: 'INTERNAL_ERROR',
    });
  });

  test('INVALID_REQUEST is additive and maps to 400', () => {
    const err = toAppError(new AppError(ErrorCodes.INVALID_REQUEST, 400, 'limit must be a positive integer'));
    expect(err.code).toBe('INVALID_REQUEST');
    expect(err.statusCode).toBe(400);
  });
});

describe('toAppError', () => {
  test('passes an AppError through untouched', () => {
    const original = new AppError('PLAYLIST_NOT_FOUND', 404, 'gone');
    expect(toAppError(original)).toBe(original);
  });

  test('maps a python bridge auth failure to UNAUTHENTICATED/401', () => {
    const err = toAppError({ code: 'UNAUTHENTICATED', message: 'cookie expired' });
    expect(err.code).toBe('UNAUTHENTICATED');
    expect(err.statusCode).toBe(401);
    expect(err.message).toBe('cookie expired');
  });

  test('maps an unknown error to INTERNAL_ERROR/500', () => {
    const err = toAppError(new Error('boom'));
    expect(err.code).toBe('INTERNAL_ERROR');
    expect(err.statusCode).toBe(500);
    expect(err.message).toBe('boom');
  });

  test('maps a bare string to INTERNAL_ERROR/500', () => {
    const err = toAppError('something odd');
    expect(err.code).toBe('INTERNAL_ERROR');
    expect(err.statusCode).toBe(500);
    expect(err.message).toBe('something odd');
  });
});
