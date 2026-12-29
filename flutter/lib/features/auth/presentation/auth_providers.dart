import 'dart:async';

import 'package:flutter_riverpod/flutter_riverpod.dart';

import 'package:sonara/core/errors/app_exception.dart';
import 'package:sonara/core/errors/friendly_error.dart';
import 'package:sonara/core/providers.dart';
import 'package:sonara/features/auth/data/supabase_auth_gateway.dart';
import 'package:sonara/features/auth/domain/auth_gateway.dart';
import 'package:sonara/features/auth/domain/auth_models.dart';
import 'package:sonara/features/history/presentation/history_providers.dart';
import 'package:sonara/features/library/presentation/library_providers.dart';
import 'package:sonara/features/player/presentation/player_providers.dart';

final authGatewayProvider = Provider<AuthGateway>(
  (ref) => SupabaseAuthGateway(ref.watch(supabaseClientProvider)),
);

final sessionControllerProvider =
    NotifierProvider<SessionController, AuthState>(SessionController.new);

/// User id yang sedang login, atau null saat belum/sedang keluar.
final currentUserIdProvider = Provider<String?>((ref) {
  final state = ref.watch(sessionControllerProvider);
  return state is AuthSignedIn ? state.session.userId : null;
});

class SessionController extends Notifier<AuthState> {
  bool _initialized = false;
  Future<void>? _ensureFuture;
  int _generation = 0;
  StreamSubscription<AuthSession?>? _authSub;

  @override
  AuthState build() {
    _initialized = false;
    _ensureFuture = null;
    _generation = 0;
    _authSub = null;
    ref.onDispose(() {
      unawaited(_authSub?.cancel());
      _authSub = null;
    });
    Future.microtask(ensureInitialized);
    return const AuthLoading();
  }

  void _attachAuthStreamIfSupported(AuthGateway gateway) {
    if (_authSub != null || gateway is! AuthStateStreamGateway) return;
    _authSub = (gateway as AuthStateStreamGateway).onAuthStateChange.listen(
      (session) {
        if (!ref.mounted || !_initialized) return;
        _generation++;
        _setAuthState(
          session == null ? const AuthSignedOut() : AuthSignedIn(session),
        );
      },
      onError: (_, _) {
        // Swallow transient offline token-refresh errors cleanly.
      },
    );
  }

  String? get currentUserId {
    final current = state;
    return current is AuthSignedIn ? current.session.userId : null;
  }

  void _setAuthState(AuthState next) {
    final previousUserId = currentUserId;
    state = next;
    final nextUserId = currentUserId;
    if (previousUserId == nextUserId) return;

    if (previousUserId != null &&
        isProviderActive(ref, playerControllerProvider)) {
      final snapshot = ref.read(playerControllerProvider);
      if (snapshot.track != null || snapshot.isPlaying) {
        ref.read(playerControllerProvider.notifier).stop();
      }
    }
    if (isProviderActive(ref, libraryControllerProvider)) {
      ref.invalidate(libraryControllerProvider);
    }
    if (isProviderActive(ref, historyControllerProvider)) {
      ref.invalidate(historyControllerProvider);
    }
  }

  Future<void> ensureInitialized() {
    if (_initialized) return Future<void>.value();
    final inFlight = _ensureFuture;
    if (inFlight != null) return inFlight;

    final generation = _generation;
    final completer = Completer<void>();
    final future = completer.future;
    _ensureFuture = future;

    // Deferred start guarantees the in-flight future is assigned before
    // `_initialize` can complete (including synchronous throws), so cleanup
    // can never race with assignment and leave a stale future behind.
    Future<void>.microtask(() async {
      try {
        await _initialize(generation);
      } finally {
        if (identical(_ensureFuture, future)) {
          _ensureFuture = null;
        }
        if (!completer.isCompleted) {
          completer.complete();
        }
      }
    });

    return future;
  }

  Future<void> _initialize(int generation) async {
    try {
      final gateway = ref.read(authGatewayProvider);
      _attachAuthStreamIfSupported(gateway);
      final session = await gateway.currentSession();
      if (!ref.mounted) return;
      if (generation != _generation) {
        _initialized = true;
        return;
      }
      _setAuthState(
        session == null ? const AuthSignedOut() : AuthSignedIn(session),
      );
      _initialized = true;
    } catch (_) {
      if (!ref.mounted) return;
      if (generation == _generation) {
        _setAuthState(const AuthSignedOut());
      }
    }
  }

  Future<void> signIn(String email, String password) {
    return _authenticate(
      email: email,
      password: password,
      call: (gateway, trimmedEmail) => gateway.signIn(trimmedEmail, password),
    );
  }

  Future<void> signUp(String email, String password) {
    return _authenticate(
      email: email,
      password: password,
      call: (gateway, trimmedEmail) => gateway.signUp(trimmedEmail, password),
    );
  }

  Future<void> _authenticate({
    required String email,
    required String password,
    required Future<AuthUser> Function(AuthGateway gateway, String email) call,
  }) async {
    final trimmedEmail = email.trim();
    if (trimmedEmail.isEmpty) {
      throw const ValidationException('Email is required');
    }
    if (password.length < 6) {
      throw const ValidationException('Password must be at least 6 characters');
    }
    try {
      final gateway = ref.read(authGatewayProvider);
      final user = await call(gateway, trimmedEmail);
      if (!ref.mounted) return;
      _generation++;
      _initialized = true;
      _setAuthState(
        AuthSignedIn(AuthSession(userId: user.userId, email: user.email)),
      );
    } catch (error) {
      throw AppException(
        friendlyErrorMessage(error, fallback: 'Authentication failed.'),
      );
    }
  }

  Future<void> signOut() async {
    try {
      final gateway = ref.read(authGatewayProvider);
      await gateway.signOut();
    } catch (error) {
      throw AppException(
        friendlyErrorMessage(error, fallback: 'Could not log out.'),
      );
    } finally {
      _generation++;
      _initialized = true;
      if (ref.mounted) {
        _setAuthState(const AuthSignedOut());
      }
    }
  }
}
