import 'dart:async';

import 'package:flutter_test/flutter_test.dart';
import 'package:sonara/core/errors/app_exception.dart';
import 'package:sonara/core/errors/friendly_error.dart';
import 'package:sonara/core/utils/formatters.dart';
import 'package:supabase_flutter/supabase_flutter.dart';

void main() {
  group('escapeLikePattern', () {
    test('escapes backslash first then percent and underscore', () {
      expect(escapeLikePattern(r'a\%_b'), r'a\\\%\_b');
    });

    test('leaves plain text untouched', () {
      expect(escapeLikePattern('hello world'), 'hello world');
    });
  });

  group('buildSearchFilter', () {
    test('quotes each ilike pattern for title, artist, album', () {
      expect(
        buildSearchFilter(r'%a,b"c%'),
        r'title.ilike."%a,b\"c%",artist.ilike."%a,b\"c%",album.ilike."%a,b\"c%"',
      );
    });

    test('escapes backslashes and double quotes for PostgREST', () {
      expect(
        buildSearchFilter(r'%a\"b%'),
        r'title.ilike."%a\\\"b%",artist.ilike."%a\\\"b%",album.ilike."%a\\\"b%"',
      );
    });
  });

  group('defaultTitleFromFileName', () {
    test('strips last extension and falls back to Untitled', () {
      expect(defaultTitleFromFileName('My Song.mp3'), 'My Song');
      expect(defaultTitleFromFileName('a.b.mp3'), 'a.b');
      expect(defaultTitleFromFileName('.mp3'), 'Untitled');
      expect(defaultTitleFromFileName('   '), 'Untitled');
      expect(defaultTitleFromFileName('noext'), 'noext');
    });

    test('trims surrounding whitespace', () {
      expect(defaultTitleFromFileName('  My Song .mp3  '), 'My Song');
    });
  });

  group('formatDuration', () {
    test('renders m:ss with zero padding', () {
      expect(formatDuration(0), '0:00');
      expect(formatDuration(212000), '3:32');
      expect(formatDuration(3599999), '59:59');
    });

    test('truncates sub-second milliseconds', () {
      expect(formatDuration(59999), '0:59');
      expect(formatDuration(60000), '1:00');
    });
  });

  group('formatPlayedAt', () {
    test('formats ISO locally and falls back to raw string', () {
      expect(formatPlayedAt('2026-12-18T10:30:45'), '2026-12-18 10:30');
      expect(formatPlayedAt('not-a-date'), 'not-a-date');
    });

    test('zero-pads month, day, hour, and minute', () {
      expect(formatPlayedAt('2026-01-02T03:04:05'), '2026-01-02 03:04');
    });
  });

  group('clampDurationMs', () {
    test('clamps negative and over Int.MAX_VALUE', () {
      expect(clampDurationMs(-5), 0);
      expect(clampDurationMs(2147483648), 2147483647);
    });

    test('keeps values inside the range', () {
      expect(clampDurationMs(0), 0);
      expect(clampDurationMs(212000), 212000);
      expect(clampDurationMs(2147483647), 2147483647);
    });
  });

  group('AppException', () {
    test('implements Exception and keeps message', () {
      const e = AppException('boom');
      expect(e, isA<Exception>());
      expect(e.message, 'boom');

      const v = ValidationException('Title is required.');
      expect(v, isA<AppException>());
      expect(v.message, 'Title is required.');
    });
  });

  group('friendlyErrorMessage', () {
    test('returns AppException and ValidationException messages as-is', () {
      expect(
        friendlyErrorMessage(const AppException('Disk full'), fallback: 'FB'),
        'Disk full',
      );
      expect(
        friendlyErrorMessage(
          const ValidationException('Title is required.'),
          fallback: 'FB',
        ),
        'Title is required.',
      );
    });

    test('maps known AuthException messages', () {
      expect(
        friendlyErrorMessage(
          const AuthException('Invalid login credentials'),
          fallback: 'FB',
        ),
        'Invalid email or password.',
      );
      expect(
        friendlyErrorMessage(
          const AuthException('User already registered'),
          fallback: 'FB',
        ),
        'An account with this email already exists.',
      );
      expect(
        friendlyErrorMessage(
          const AuthException('Email not confirmed'),
          fallback: 'FB',
        ),
        'Please confirm your email before signing in.',
      );
    });

    test('maps network failures', () {
      expect(
        friendlyErrorMessage(
          Exception('SocketException: Failed to connect'),
          fallback: 'FB',
        ),
        'Network error. Check your connection and try again.',
      );
      expect(
        friendlyErrorMessage(
          TimeoutException('slow'),
          fallback: 'FB',
        ),
        'Network error. Check your connection and try again.',
      );
      expect(
        friendlyErrorMessage(
          Exception('Failed host lookup: example.com'),
          fallback: 'FB',
        ),
        'Network error. Check your connection and try again.',
      );
    });

    test('falls back for unknown errors', () {
      expect(
        friendlyErrorMessage(Exception('something odd'), fallback: 'Try again.'),
        'Try again.',
      );
      expect(friendlyErrorMessage('raw string', fallback: 'FB'), 'FB');
    });
  });
}
