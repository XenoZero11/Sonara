import 'package:flutter_test/flutter_test.dart';
import 'package:sonara/core/errors/app_exception.dart';
import 'package:sonara/features/auth/data/supabase_auth_gateway.dart';

void main() {
  test(
    'resolveSignUpAuthUser returns AuthUser when user and session exist',
    () {
      final user = resolveSignUpAuthUser(
        userId: 'u1',
        email: 'new@sonara.app',
        hasSession: true,
        fallbackEmail: 'fallback@sonara.app',
      );
      expect(user.userId, 'u1');
      expect(user.email, 'new@sonara.app');
    },
  );

  test('resolveSignUpAuthUser falls back to entered email when user email is missing', () {
    final user = resolveSignUpAuthUser(
      userId: 'u1',
      email: null,
      hasSession: true,
      fallbackEmail: 'entered@sonara.app',
    );
    expect(user.email, 'entered@sonara.app');
  });

  test(
    'resolveSignUpAuthUser rejects missing session with confirmation message',
    () {
      expect(
        () => resolveSignUpAuthUser(
          userId: 'u1',
          email: 'new@sonara.app',
          hasSession: false,
          fallbackEmail: 'new@sonara.app',
        ),
        throwsA(
          isA<AppException>().having(
            (e) => e.message,
            'message',
            'Please confirm your email, then sign in.',
          ),
        ),
      );
    },
  );

  test(
    'resolveSignUpAuthUser rejects missing user with confirmation message',
    () {
      expect(
        () => resolveSignUpAuthUser(
          userId: null,
          email: null,
          hasSession: true,
          fallbackEmail: 'new@sonara.app',
        ),
        throwsA(
          isA<AppException>().having(
            (e) => e.message,
            'message',
            'Please confirm your email, then sign in.',
          ),
        ),
      );
    },
  );
}
