/// Authenticated user identity.
class AuthUser {
  const AuthUser({required this.userId, required this.email});

  final String userId;
  final String email;
}

/// Active Supabase session identity.
class AuthSession {
  const AuthSession({required this.userId, required this.email});

  final String userId;
  final String email;
}

/// Authentication state following the session status of the user.
sealed class AuthState {
  const AuthState();
}

class AuthLoading extends AuthState {
  const AuthLoading();
}

class AuthSignedOut extends AuthState {
  const AuthSignedOut();
}

class AuthSignedIn extends AuthState {
  const AuthSignedIn(this.session);

  final AuthSession session;
}
