import 'package:supabase_flutter/supabase_flutter.dart';

import 'app_exception.dart';

const _networkError = 'Network error. Check your connection and try again.';

/// Converts an arbitrary error into a short user-facing message.
///
/// [AppException] messages pass through unchanged. Known Supabase auth errors
/// and network failures are mapped to friendly copy; everything else returns
/// [fallback].
String friendlyErrorMessage(Object error, {required String fallback}) {
  if (error is AppException) return error.message;

  final message = error is AuthException ? error.message : error.toString();

  if (error is AuthException) {
    if (message.contains('Invalid login credentials')) {
      return 'Invalid email or password.';
    }
    if (message.contains('User already registered')) {
      return 'An account with this email already exists.';
    }
    if (message.contains('Email not confirmed')) {
      return 'Please confirm your email before signing in.';
    }
  }

  if (message.contains('SocketException') ||
      message.contains('TimeoutException') ||
      message.contains('Failed host lookup')) {
    return _networkError;
  }

  return fallback;
}
