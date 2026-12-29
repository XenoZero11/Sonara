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

  if (error is AuthRetryableFetchException && error.statusCode == null) {
    return _networkError;
  }

  final message = error is AuthException ? error.message : error.toString();

  if (error is AuthException) {
    final code = error.code;
    if (code == 'invalid_credentials' ||
        message.contains('Invalid login credentials')) {
      return 'Invalid email or password.';
    }
    if (code == 'user_already_exists' ||
        message.contains('User already registered')) {
      return 'An account with this email already exists.';
    }
    if (code == 'email_not_confirmed' ||
        message.contains('Email not confirmed')) {
      return 'Please confirm your email before signing in.';
    }
  }

  if (message.contains('SocketException') ||
      message.contains('TimeoutException') ||
      message.contains('Failed host lookup') ||
      message.contains('Failed to fetch') ||
      message.contains('ClientException')) {
    return _networkError;
  }

  return fallback;
}
