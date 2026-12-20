import 'dart:async';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:sonara/core/errors/app_exception.dart';
import 'package:sonara/features/auth/domain/auth_gateway.dart';
import 'package:sonara/features/auth/domain/auth_models.dart';
import 'package:sonara/features/auth/presentation/auth_providers.dart';

class FakeAuthGateway implements AuthGateway {
  AuthSession? session;
  Object? currentSessionError;
  Completer<AuthSession?>? currentSessionCompleter;
  int currentSessionCalls = 0;

  AuthUser signInUser = const AuthUser(userId: 'u1', email: 'demo@sonara.app');
  Object? signInError;
  final List<(String, String)> signInCalls = [];

  AuthUser signUpUser = const AuthUser(userId: 'u2', email: 'new@sonara.app');
  Object? signUpError;
  final List<(String, String)> signUpCalls = [];

  Object? signOutError;
  int signOutCalls = 0;

  @override
  Future<AuthSession?> currentSession() async {
    currentSessionCalls++;
    final pending = currentSessionCompleter;
    if (pending != null) return pending.future;
    final error = currentSessionError;
    if (error != null) throw error;
    return session;
  }

  @override
  Future<AuthUser> signIn(String email, String password) async {
    signInCalls.add((email, password));
    final error = signInError;
    if (error != null) throw error;
    return signInUser;
  }

  @override
  Future<AuthUser> signUp(String email, String password) async {
    signUpCalls.add((email, password));
    final error = signUpError;
    if (error != null) throw error;
    return signUpUser;
  }

  @override
  Future<void> signOut() async {
    signOutCalls++;
    final error = signOutError;
    if (error != null) throw error;
  }
}

class SyncThrowingAuthGateway implements AuthGateway {
  int currentSessionCalls = 0;
  int signInCalls = 0;
  int signUpCalls = 0;
  int signOutCalls = 0;

  @override
  Future<AuthSession?> currentSession() {
    currentSessionCalls++;
    throw StateError('sync currentSession');
  }

  @override
  Future<AuthUser> signIn(String email, String password) {
    signInCalls++;
    throw StateError('sync signIn');
  }

  @override
  Future<AuthUser> signUp(String email, String password) {
    signUpCalls++;
    throw StateError('sync signUp');
  }

  @override
  Future<void> signOut() {
    signOutCalls++;
    throw StateError('sync signOut');
  }
}

void main() {
  late FakeAuthGateway fake;
  late ProviderContainer container;

  setUp(() {
    fake = FakeAuthGateway();
    container = ProviderContainer(
      overrides: [authGatewayProvider.overrideWithValue(fake)],
    );
    addTearDown(container.dispose);
  });

  test('build starts AuthLoading and schedules initialization', () async {
    fake.session = const AuthSession(userId: 'u1', email: 'demo@sonara.app');
    expect(container.read(sessionControllerProvider), isA<AuthLoading>());
    expect(fake.currentSessionCalls, 0);
    await Future<void>.delayed(Duration.zero);
    expect(fake.currentSessionCalls, 1);
    final state = container.read(sessionControllerProvider);
    expect(state, isA<AuthSignedIn>());
    expect((state as AuthSignedIn).session.email, 'demo@sonara.app');
  });

  test('ensureInitialized restores session once and is idempotent', () async {
    fake.session = const AuthSession(userId: 'u1', email: 'demo@sonara.app');
    final c = container.read(sessionControllerProvider.notifier);
    await c.ensureInitialized();
    await c.ensureInitialized();
    expect(container.read(sessionControllerProvider), isA<AuthSignedIn>());
    expect(fake.currentSessionCalls, 1);
    expect(c.currentUserId, 'u1');
  });

  test('ensureInitialized shares a single in-flight request', () async {
    final completer = Completer<AuthSession?>();
    fake.currentSessionCompleter = completer;
    final c = container.read(sessionControllerProvider.notifier);
    final first = c.ensureInitialized();
    final second = c.ensureInitialized();
    completer.complete(
      const AuthSession(userId: 'u1', email: 'demo@sonara.app'),
    );
    await Future.wait([first, second]);
    expect(fake.currentSessionCalls, 1);
    expect(c.currentUserId, 'u1');
    expect(container.read(sessionControllerProvider), isA<AuthSignedIn>());
  });

  test('ensureInitialized maps null session to SignedOut', () async {
    final c = container.read(sessionControllerProvider.notifier);
    await c.ensureInitialized();
    expect(container.read(sessionControllerProvider), isA<AuthSignedOut>());
    expect(fake.currentSessionCalls, 1);
    expect(c.currentUserId, isNull);
  });

  test(
    'ensureInitialized maps exception to SignedOut and allows retry',
    () async {
      fake.currentSessionError = Exception('storage corrupted');
      final c = container.read(sessionControllerProvider.notifier);
      await c.ensureInitialized();
      expect(container.read(sessionControllerProvider), isA<AuthSignedOut>());
      expect(fake.currentSessionCalls, 1);

      fake.currentSessionError = null;
      fake.session = const AuthSession(userId: 'u1', email: 'demo@sonara.app');
      await c.ensureInitialized();
      expect(fake.currentSessionCalls, 2);
      expect(container.read(sessionControllerProvider), isA<AuthSignedIn>());
      expect(c.currentUserId, 'u1');
    },
  );

  test(
    'ensureInitialized handles throwing authGatewayProvider and allows retry',
    () async {
      var providerReads = 0;
      final retryContainer = ProviderContainer(
        overrides: [
          authGatewayProvider.overrideWith((ref) {
            providerReads++;
            if (providerReads == 1) {
              throw StateError('supabase not initialized');
            }
            return fake;
          }),
        ],
      );
      addTearDown(retryContainer.dispose);
      fake.session = const AuthSession(userId: 'u1', email: 'demo@sonara.app');

      final c = retryContainer.read(sessionControllerProvider.notifier);
      await c.ensureInitialized();
      expect(
        retryContainer.read(sessionControllerProvider),
        isA<AuthSignedOut>(),
      );
      expect(providerReads, 1);
      expect(fake.currentSessionCalls, 0);

      retryContainer.invalidate(authGatewayProvider);
      await c.ensureInitialized();
      expect(providerReads, 2);
      expect(fake.currentSessionCalls, 1);
      expect(
        retryContainer.read(sessionControllerProvider),
        isA<AuthSignedIn>(),
      );
      expect(c.currentUserId, 'u1');
    },
  );

  test(
    'ensureInitialized survives synchronous gateway throws and retries',
    () async {
      final throwing = SyncThrowingAuthGateway();
      final retryContainer = ProviderContainer(
        overrides: [authGatewayProvider.overrideWithValue(throwing)],
      );
      addTearDown(retryContainer.dispose);

      final c = retryContainer.read(sessionControllerProvider.notifier);
      await c.ensureInitialized();
      expect(
        retryContainer.read(sessionControllerProvider),
        isA<AuthSignedOut>(),
      );
      expect(throwing.currentSessionCalls, 1);

      await c.ensureInitialized();
      expect(
        retryContainer.read(sessionControllerProvider),
        isA<AuthSignedOut>(),
      );
      expect(throwing.currentSessionCalls, 2);
      expect(c.currentUserId, isNull);
    },
  );

  test('signIn validates email and password before gateway', () async {
    final c = container.read(sessionControllerProvider.notifier);
    await expectLater(
      c.signIn('  ', '123456'),
      throwsA(
        isA<ValidationException>().having(
          (e) => e.message,
          'message',
          'Email is required',
        ),
      ),
    );
    await expectLater(
      c.signIn('a@b.c', '12345'),
      throwsA(
        isA<ValidationException>().having(
          (e) => e.message,
          'message',
          'Password must be at least 6 characters',
        ),
      ),
    );
    expect(fake.signInCalls, isEmpty);
  });

  test('signUp validates email and password before gateway', () async {
    final c = container.read(sessionControllerProvider.notifier);
    await expectLater(
      c.signUp('   ', '123456'),
      throwsA(
        isA<ValidationException>().having(
          (e) => e.message,
          'message',
          'Email is required',
        ),
      ),
    );
    await expectLater(
      c.signUp('a@b.c', '123'),
      throwsA(
        isA<ValidationException>().having(
          (e) => e.message,
          'message',
          'Password must be at least 6 characters',
        ),
      ),
    );
    expect(fake.signUpCalls, isEmpty);
  });

  test('signIn trims email and sets SignedIn', () async {
    final c = container.read(sessionControllerProvider.notifier);
    await c.signIn(' demo@sonara.app ', 'sonara12345');
    expect(fake.signInCalls.single, ('demo@sonara.app', 'sonara12345'));
    final state = container.read(sessionControllerProvider);
    expect(state, isA<AuthSignedIn>());
    expect((state as AuthSignedIn).session.userId, 'u1');
    expect(state.session.email, 'demo@sonara.app');
    expect(c.currentUserId, 'u1');
  });

  test('signUp trims email and sets SignedIn from gateway user', () async {
    final c = container.read(sessionControllerProvider.notifier);
    await c.signUp(' new@sonara.app ', 'sonara12345');
    expect(fake.signUpCalls.single, ('new@sonara.app', 'sonara12345'));
    final state = container.read(sessionControllerProvider);
    expect(state, isA<AuthSignedIn>());
    expect((state as AuthSignedIn).session.userId, 'u2');
    expect(state.session.email, 'new@sonara.app');
    expect(c.currentUserId, 'u2');
  });

  test(
    'signIn and signUp wrap throwing authGatewayProvider as AppException',
    () async {
      final retryContainer = ProviderContainer(
        overrides: [
          authGatewayProvider.overrideWith((ref) {
            throw StateError('supabase not initialized');
          }),
        ],
      );
      addTearDown(retryContainer.dispose);
      final c = retryContainer.read(sessionControllerProvider.notifier);
      await c.ensureInitialized();
      expect(
        retryContainer.read(sessionControllerProvider),
        isA<AuthSignedOut>(),
      );

      await expectLater(
        c.signIn('a@b.c', '123456'),
        throwsA(
          isA<AppException>().having(
            (e) => e.message,
            'message',
            'Authentication failed.',
          ),
        ),
      );
      await expectLater(
        c.signUp('a@b.c', '123456'),
        throwsA(
          isA<AppException>().having(
            (e) => e.message,
            'message',
            'Authentication failed.',
          ),
        ),
      );
      expect(
        retryContainer.read(sessionControllerProvider),
        isA<AuthSignedOut>(),
      );
    },
  );

  test(
    'synchronous gateway throws in signIn and signOut are wrapped',
    () async {
      final throwing = SyncThrowingAuthGateway();
      final retryContainer = ProviderContainer(
        overrides: [authGatewayProvider.overrideWithValue(throwing)],
      );
      addTearDown(retryContainer.dispose);
      final c = retryContainer.read(sessionControllerProvider.notifier);
      await c.ensureInitialized();
      expect(
        retryContainer.read(sessionControllerProvider),
        isA<AuthSignedOut>(),
      );

      await expectLater(
        c.signIn('a@b.c', '123456'),
        throwsA(
          isA<AppException>().having(
            (e) => e.message,
            'message',
            'Authentication failed.',
          ),
        ),
      );
      await expectLater(
        c.signOut(),
        throwsA(
          isA<AppException>().having(
            (e) => e.message,
            'message',
            'Could not log out.',
          ),
        ),
      );
      expect(throwing.signInCalls, 1);
      expect(throwing.signOutCalls, 1);
      expect(
        retryContainer.read(sessionControllerProvider),
        isA<AuthSignedOut>(),
      );
    },
  );

  test(
    'signOut clears state when authGatewayProvider construction throws',
    () async {
      var failProvider = false;
      final retryContainer = ProviderContainer(
        overrides: [
          authGatewayProvider.overrideWith((ref) {
            if (failProvider) {
              throw StateError('supabase not initialized');
            }
            return fake;
          }),
        ],
      );
      addTearDown(retryContainer.dispose);
      final c = retryContainer.read(sessionControllerProvider.notifier);
      await c.signIn('demo@sonara.app', 'sonara12345');
      expect(
        retryContainer.read(sessionControllerProvider),
        isA<AuthSignedIn>(),
      );

      failProvider = true;
      retryContainer.invalidate(authGatewayProvider);
      await expectLater(
        c.signOut(),
        throwsA(
          isA<AppException>().having(
            (e) => e.message,
            'message',
            'Could not log out.',
          ),
        ),
      );
      expect(
        retryContainer.read(sessionControllerProvider),
        isA<AuthSignedOut>(),
      );
      expect(c.currentUserId, isNull);
    },
  );

  test(
    'signIn failure wraps friendly error and leaves previous state',
    () async {
      fake.session = const AuthSession(userId: 'u1', email: 'demo@sonara.app');
      final c = container.read(sessionControllerProvider.notifier);
      await c.ensureInitialized();
      fake.signInError = Exception('network');
      await expectLater(
        c.signIn('a@b.c', '123456'),
        throwsA(
          isA<AppException>().having(
            (e) => e.message,
            'message',
            'Authentication failed.',
          ),
        ),
      );
      expect(container.read(sessionControllerProvider), isA<AuthSignedIn>());
      expect(c.currentUserId, 'u1');
    },
  );

  test('signUp failure on signed out keeps SignedOut', () async {
    final c = container.read(sessionControllerProvider.notifier);
    await c.ensureInitialized();
    expect(container.read(sessionControllerProvider), isA<AuthSignedOut>());
    fake.signUpError = Exception('network');
    await expectLater(
      c.signUp('a@b.c', '123456'),
      throwsA(
        isA<AppException>().having(
          (e) => e.message,
          'message',
          'Authentication failed.',
        ),
      ),
    );
    expect(container.read(sessionControllerProvider), isA<AuthSignedOut>());
  });

  test(
    'signUp without session surfaces confirmation message and stays SignedOut',
    () async {
      final c = container.read(sessionControllerProvider.notifier);
      await c.ensureInitialized();
      expect(container.read(sessionControllerProvider), isA<AuthSignedOut>());
      fake.signUpError = const AppException(
        'Please confirm your email, then sign in.',
      );
      await expectLater(
        c.signUp('new@sonara.app', 'sonara12345'),
        throwsA(
          isA<AppException>().having(
            (e) => e.message,
            'message',
            'Please confirm your email, then sign in.',
          ),
        ),
      );
      expect(container.read(sessionControllerProvider), isA<AuthSignedOut>());
      expect(c.currentUserId, isNull);
    },
  );

  test('signOut clears state and calls gateway once', () async {
    fake.session = const AuthSession(userId: 'u1', email: 'demo@sonara.app');
    final c = container.read(sessionControllerProvider.notifier);
    await c.ensureInitialized();
    await c.signOut();
    expect(fake.signOutCalls, 1);
    expect(container.read(sessionControllerProvider), isA<AuthSignedOut>());
    expect(c.currentUserId, isNull);
  });

  test('signOut always clears local state even when gateway throws', () async {
    fake.session = const AuthSession(userId: 'u1', email: 'demo@sonara.app');
    final c = container.read(sessionControllerProvider.notifier);
    await c.ensureInitialized();
    expect(container.read(sessionControllerProvider), isA<AuthSignedIn>());
    fake.signOutError = Exception('network');
    await expectLater(
      c.signOut(),
      throwsA(
        isA<AppException>().having(
          (e) => e.message,
          'message',
          'Could not log out.',
        ),
      ),
    );
    expect(container.read(sessionControllerProvider), isA<AuthSignedOut>());
    expect(c.currentUserId, isNull);
    expect(fake.signOutCalls, 1);
  });
}
