import 'package:flutter_test/flutter_test.dart';
import 'package:sonara/features/auth/domain/auth_models.dart';

void main() {
  test('AuthUser stores userId and email', () {
    const user = AuthUser(userId: 'u1', email: 'a@b.c');
    expect(user.userId, 'u1');
    expect(user.email, 'a@b.c');
  });

  test('AuthSession stores userId and email', () {
    const session = AuthSession(userId: 'u1', email: 'a@b.c');
    expect(session.userId, 'u1');
    expect(session.email, 'a@b.c');
  });

  test('AuthState sealed hierarchy', () {
    const AuthState loading = AuthLoading();
    const AuthState signedOut = AuthSignedOut();
    const signedIn = AuthSignedIn(
      AuthSession(userId: 'u1', email: 'a@b.c'),
    );

    expect(loading, isA<AuthState>());
    expect(signedOut, isA<AuthState>());
    expect(signedIn, isA<AuthState>());
    expect(signedIn.session.userId, 'u1');
    expect(signedIn.session.email, 'a@b.c');

    final labels = <AuthState>[loading, signedOut, signedIn].map((state) {
      return switch (state) {
        AuthLoading() => 'loading',
        AuthSignedOut() => 'signedOut',
        AuthSignedIn(:final session) => 'signedIn:${session.email}',
      };
    }).toList();
    expect(labels, ['loading', 'signedOut', 'signedIn:a@b.c']);
  });
}
