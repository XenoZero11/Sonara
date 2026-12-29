import 'auth_models.dart';

abstract class AuthGateway {
  Future<AuthSession?> currentSession();
  Future<AuthUser> signUp(String email, String password);
  Future<AuthUser> signIn(String email, String password);
  Future<void> signOut();
}

/// Optional stream capability implemented by gateways backed by live auth
/// subscriptions (e.g. Supabase `onAuthStateChange`).
abstract interface class AuthStateStreamGateway {
  Stream<AuthSession?> get onAuthStateChange;
}
