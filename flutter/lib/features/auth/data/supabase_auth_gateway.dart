import 'package:supabase_flutter/supabase_flutter.dart' show SupabaseClient;

import '../../../core/errors/app_exception.dart';
import '../domain/auth_gateway.dart';
import '../domain/auth_models.dart';

class SupabaseAuthGateway implements AuthGateway {
  SupabaseAuthGateway(this._client);

  final SupabaseClient _client;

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
    final user = response.user;
    if (user == null) {
      throw const AppException(
        'Sign up did not return a user. Please confirm your email and sign in.',
      );
    }
    return AuthUser(userId: user.id, email: user.email ?? email);
  }

  @override
  Future<void> signOut() async {
    await _client.auth.signOut();
  }
}
