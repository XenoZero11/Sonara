import 'package:supabase_flutter/supabase_flutter.dart'
    show AuthChangeEvent, SupabaseClient;

import '../../../core/errors/app_exception.dart';
import '../domain/auth_gateway.dart';
import '../domain/auth_models.dart';

class SupabaseAuthGateway implements AuthGateway, AuthStateStreamGateway {
  SupabaseAuthGateway(this._client);

  final SupabaseClient _client;

  @override
  Stream<AuthSession?> get onAuthStateChange {
    return _client.auth.onAuthStateChange.where((data) {
      return data.event == AuthChangeEvent.signedIn ||
          data.event == AuthChangeEvent.signedOut ||
          data.event == AuthChangeEvent.tokenRefreshed ||
          data.event == AuthChangeEvent.userUpdated;
    }).map((data) {
      final session = data.session;
      if (data.event == AuthChangeEvent.signedOut || session == null) {
        return null;
      }
      return AuthSession(
        userId: session.user.id,
        email: session.user.email ?? '',
      );
    });
  }

  @override
  Future<AuthSession?> currentSession() async {
    try {
      final session = _client.auth.currentSession;
      if (session == null) return null;
      final user = session.user;
      return AuthSession(userId: user.id, email: user.email ?? '');
    } catch (_) {
      return null;
    }
  }

  @override
  Future<AuthUser> signIn(String email, String password) async {
    final response = await _client.auth.signInWithPassword(
      email: email,
      password: password,
    );
    final user = response.user ?? _client.auth.currentUser;
    if (user == null) {
      throw const AppException('Sign in did not produce a user session.');
    }
    return AuthUser(userId: user.id, email: user.email ?? email);
  }

  @override
  Future<AuthUser> signUp(String email, String password) async {
    final response = await _client.auth.signUp(
      email: email,
      password: password,
    );
    return resolveSignUpAuthUser(
      userId: response.user?.id,
      email: response.user?.email,
      hasSession: response.session != null,
      fallbackEmail: email,
    );
  }

  @override
  Future<void> signOut() async {
    await _client.auth.signOut();
  }
}

/// Maps a sign-up response to an [AuthUser], or throws when Supabase did not
/// establish a session (for example, when email confirmation is required).
AuthUser resolveSignUpAuthUser({
  required String? userId,
  required String? email,
  required bool hasSession,
  required String fallbackEmail,
}) {
  if (userId == null || !hasSession) {
    throw const AppException('Please confirm your email, then sign in.');
  }
  return AuthUser(userId: userId, email: email ?? fallbackEmail);
}
