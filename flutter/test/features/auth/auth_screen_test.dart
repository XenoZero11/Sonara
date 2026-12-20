import 'dart:async';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:sonara/core/config/supabase_config.dart';
import 'package:sonara/core/errors/app_exception.dart';
import 'package:sonara/core/providers.dart';
import 'package:sonara/features/auth/domain/auth_gateway.dart';
import 'package:sonara/features/auth/domain/auth_models.dart';
import 'package:sonara/features/auth/presentation/auth_providers.dart';
import 'package:sonara/features/auth/presentation/auth_screen.dart';

class FakeAuthGateway implements AuthGateway {
  AuthSession? session;
  Completer<AuthSession?>? currentSessionCompleter;
  int currentSessionCalls = 0;

  Object? signInError;
  Completer<AuthUser>? signInCompleter;
  final List<(String, String)> signInCalls = [];

  Object? signUpError;
  final List<(String, String)> signUpCalls = [];

  Object? signOutError;
  int signOutCalls = 0;

  @override
  Future<AuthSession?> currentSession() async {
    currentSessionCalls++;
    final pending = currentSessionCompleter;
    if (pending != null) return pending.future;
    return session;
  }

  @override
  Future<AuthUser> signIn(String email, String password) async {
    signInCalls.add((email, password));
    final pending = signInCompleter;
    if (pending != null) return pending.future;
    final error = signInError;
    if (error != null) throw error;
    return AuthUser(userId: 'u1', email: email);
  }

  @override
  Future<AuthUser> signUp(String email, String password) async {
    signUpCalls.add((email, password));
    final error = signUpError;
    if (error != null) throw error;
    return AuthUser(userId: 'u2', email: email);
  }

  @override
  Future<void> signOut() async {
    signOutCalls++;
    final error = signOutError;
    if (error != null) throw error;
  }
}

const _configured = SupabaseConfig(
  url: 'https://example.supabase.co',
  anonKey: 'anon-key',
);

Future<void> pumpAuthScreen(
  WidgetTester tester, {
  required FakeAuthGateway gateway,
  SupabaseConfig config = _configured,
  bool settle = true,
}) async {
  await tester.pumpWidget(
    ProviderScope(
      overrides: [
        authGatewayProvider.overrideWithValue(gateway),
        supabaseConfigProvider.overrideWithValue(config),
      ],
      child: const MaterialApp(home: AuthScreen()),
    ),
  );
  if (settle) {
    await tester.pumpAndSettle();
  } else {
    await tester.pump();
  }
}

ProviderContainer containerOf(WidgetTester tester) {
  return ProviderScope.containerOf(
    tester.element(find.byType(AuthScreen)),
    listen: false,
  );
}

void main() {
  late FakeAuthGateway gateway;

  setUp(() {
    gateway = FakeAuthGateway();
  });

  testWidgets('shows spinner while session state is loading', (tester) async {
    gateway.currentSessionCompleter = Completer<AuthSession?>();
    await pumpAuthScreen(tester, gateway: gateway, settle: false);
    expect(find.byType(CircularProgressIndicator), findsOneWidget);
    expect(find.byKey(const Key('email-field')), findsNothing);

    gateway.currentSessionCompleter!.complete(null);
    await tester.pumpAndSettle();
    expect(find.byType(CircularProgressIndicator), findsNothing);
    expect(find.byKey(const Key('email-field')), findsOneWidget);
  });

  testWidgets('renders title, tagline, tabs, and fields', (tester) async {
    await pumpAuthScreen(tester, gateway: gateway);
    expect(find.text('Sonara'), findsOneWidget);
    expect(find.text('Your music, your library.'), findsOneWidget);
    expect(find.byType(TabBar), findsOneWidget);
    expect(find.text('Sign in'), findsWidgets);
    expect(find.text('Create account'), findsOneWidget);
    expect(find.byKey(const Key('email-field')), findsOneWidget);
    expect(find.byKey(const Key('password-field')), findsOneWidget);
    expect(find.byKey(const Key('confirm-password-field')), findsNothing);
    expect(find.byKey(const Key('auth-submit')), findsOneWidget);
    expect(find.byType(CircularProgressIndicator), findsNothing);
  });

  testWidgets('empty submit shows email error and does not call gateway', (
    tester,
  ) async {
    await pumpAuthScreen(tester, gateway: gateway);
    await tester.tap(find.byKey(const Key('auth-submit')));
    await tester.pump();
    expect(find.text('Email is required.'), findsOneWidget);
    expect(gateway.signInCalls, isEmpty);
    expect(gateway.signUpCalls, isEmpty);
  });

  testWidgets('short password shows length error and does not call gateway', (
    tester,
  ) async {
    await pumpAuthScreen(tester, gateway: gateway);
    await tester.enterText(
      find.byKey(const Key('email-field')),
      'demo@sonara.app',
    );
    await tester.enterText(find.byKey(const Key('password-field')), '12345');
    await tester.tap(find.byKey(const Key('auth-submit')));
    await tester.pump();
    expect(
      find.text('Password must be at least 6 characters.'),
      findsOneWidget,
    );
    expect(gateway.signInCalls, isEmpty);
  });

  testWidgets('create account mismatch shows error without calling gateway', (
    tester,
  ) async {
    await pumpAuthScreen(tester, gateway: gateway);
    await tester.tap(find.widgetWithText(Tab, 'Create account'));
    await tester.pumpAndSettle();
    expect(find.byKey(const Key('confirm-password-field')), findsOneWidget);

    await tester.enterText(
      find.byKey(const Key('email-field')),
      'new@sonara.app',
    );
    await tester.enterText(find.byKey(const Key('password-field')), 'abcdef');
    await tester.enterText(
      find.byKey(const Key('confirm-password-field')),
      'abcdeg',
    );
    await tester.tap(find.byKey(const Key('auth-submit')));
    await tester.pump();
    expect(find.text('Passwords do not match.'), findsOneWidget);
    expect(gateway.signUpCalls, isEmpty);
  });

  testWidgets(
    'shows loading, blocks double submit, then displays dismissible error',
    (tester) async {
      gateway.signInCompleter = Completer<AuthUser>();
      await pumpAuthScreen(tester, gateway: gateway);
      await tester.enterText(
        find.byKey(const Key('email-field')),
        'demo@sonara.app',
      );
      await tester.enterText(
        find.byKey(const Key('password-field')),
        'sonara12345',
      );
      await tester.tap(find.byKey(const Key('auth-submit')));
      await tester.pump();

      expect(gateway.signInCalls, hasLength(1));
      expect(find.byType(CircularProgressIndicator), findsOneWidget);
      final button = tester.widget<FilledButton>(
        find.byKey(const Key('auth-submit')),
      );
      expect(button.onPressed, isNull);

      await tester.tap(find.byKey(const Key('auth-submit')));
      await tester.pump();
      expect(gateway.signInCalls, hasLength(1));

      gateway.signInCompleter!.completeError(Exception('network'));
      await tester.pumpAndSettle();

      expect(find.byType(CircularProgressIndicator), findsNothing);
      expect(find.text('Authentication failed.'), findsOneWidget);
      final passwordField = tester.widget<TextField>(
        find.byKey(const Key('password-field')),
      );
      expect(passwordField.controller!.text, isEmpty);
      final enabledButton = tester.widget<FilledButton>(
        find.byKey(const Key('auth-submit')),
      );
      expect(enabledButton.onPressed, isNotNull);

      await tester.tap(find.byKey(const Key('auth-dismiss')));
      await tester.pump();
      expect(find.text('Authentication failed.'), findsNothing);
    },
  );

  testWidgets('successful sign in updates session state', (tester) async {
    await pumpAuthScreen(tester, gateway: gateway);
    await tester.enterText(
      find.byKey(const Key('email-field')),
      'demo@sonara.app',
    );
    await tester.enterText(
      find.byKey(const Key('password-field')),
      'sonara12345',
    );
    await tester.tap(find.byKey(const Key('auth-submit')));
    await tester.pumpAndSettle();

    expect(gateway.signInCalls.single, ('demo@sonara.app', 'sonara12345'));
    final state = containerOf(tester).read(sessionControllerProvider);
    expect(state, isA<AuthSignedIn>());
    final signedIn = state as AuthSignedIn;
    expect(signedIn.session.userId, 'u1');
    expect(signedIn.session.email, 'demo@sonara.app');
    expect(find.byType(CircularProgressIndicator), findsNothing);
  });

  testWidgets('successful sign up updates session state', (tester) async {
    await pumpAuthScreen(tester, gateway: gateway);
    await tester.tap(find.widgetWithText(Tab, 'Create account'));
    await tester.pumpAndSettle();
    await tester.enterText(
      find.byKey(const Key('email-field')),
      'new@sonara.app',
    );
    await tester.enterText(
      find.byKey(const Key('password-field')),
      'sonara12345',
    );
    await tester.enterText(
      find.byKey(const Key('confirm-password-field')),
      'sonara12345',
    );
    await tester.tap(find.byKey(const Key('auth-submit')));
    await tester.pumpAndSettle();

    expect(gateway.signUpCalls.single, ('new@sonara.app', 'sonara12345'));
    final state = containerOf(tester).read(sessionControllerProvider);
    expect(state, isA<AuthSignedIn>());
    expect((state as AuthSignedIn).session.userId, 'u2');
  });

  testWidgets(
    'sign up without session shows confirmation error and stays signed out',
    (tester) async {
      gateway.signUpError = const AppException(
        'Please confirm your email, then sign in.',
      );
      await pumpAuthScreen(tester, gateway: gateway);
      await tester.tap(find.widgetWithText(Tab, 'Create account'));
      await tester.pumpAndSettle();
      await tester.enterText(
        find.byKey(const Key('email-field')),
        'new@sonara.app',
      );
      await tester.enterText(
        find.byKey(const Key('password-field')),
        'sonara12345',
      );
      await tester.enterText(
        find.byKey(const Key('confirm-password-field')),
        'sonara12345',
      );
      await tester.tap(find.byKey(const Key('auth-submit')));
      await tester.pumpAndSettle();

      expect(gateway.signUpCalls.single, ('new@sonara.app', 'sonara12345'));
      expect(
        find.text('Please confirm your email, then sign in.'),
        findsOneWidget,
      );
      expect(
        containerOf(tester).read(sessionControllerProvider),
        isA<AuthSignedOut>(),
      );
      expect(find.byKey(const Key('auth-submit')), findsOneWidget);
    },
  );

  testWidgets('switching tab clears confirm password and error', (
    tester,
  ) async {
    await pumpAuthScreen(tester, gateway: gateway);
    await tester.tap(find.byKey(const Key('auth-submit')));
    await tester.pump();
    expect(find.text('Email is required.'), findsOneWidget);

    await tester.tap(find.widgetWithText(Tab, 'Create account'));
    await tester.pumpAndSettle();
    expect(find.text('Email is required.'), findsNothing);

    await tester.enterText(find.byKey(const Key('password-field')), 'abcdef');
    await tester.enterText(
      find.byKey(const Key('confirm-password-field')),
      'abcdef',
    );
    await tester.tap(find.widgetWithText(Tab, 'Sign in'));
    await tester.pumpAndSettle();
    await tester.tap(find.widgetWithText(Tab, 'Create account'));
    await tester.pumpAndSettle();
    final confirm = tester.widget<TextField>(
      find.byKey(const Key('confirm-password-field')),
    );
    expect(confirm.controller!.text, isEmpty);
  });

  testWidgets('keyboard done does not submit when config is missing', (
    tester,
  ) async {
    await pumpAuthScreen(
      tester,
      gateway: gateway,
      config: const SupabaseConfig(url: '', anonKey: ''),
    );

    await tester.enterText(
      find.byKey(const Key('email-field')),
      'demo@sonara.app',
    );
    final passwordField = find.byKey(const Key('password-field'));
    await tester.enterText(passwordField, 'sonara12345');
    await tester.showKeyboard(passwordField);
    await tester.testTextInput.receiveAction(TextInputAction.done);
    await tester.pumpAndSettle();

    expect(gateway.signInCalls, isEmpty);
    expect(gateway.signUpCalls, isEmpty);
    expect(find.byType(CircularProgressIndicator), findsNothing);
    expect(find.text('Email is required.'), findsNothing);
    expect(find.text('Authentication failed.'), findsNothing);

    await tester.tap(find.widgetWithText(Tab, 'Create account'));
    await tester.pumpAndSettle();
    await tester.enterText(
      find.byKey(const Key('email-field')),
      'new@sonara.app',
    );
    await tester.enterText(
      find.byKey(const Key('password-field')),
      'sonara12345',
    );
    final confirmField = find.byKey(const Key('confirm-password-field'));
    await tester.enterText(confirmField, 'sonara12345');
    await tester.showKeyboard(confirmField);
    await tester.testTextInput.receiveAction(TextInputAction.done);
    await tester.pumpAndSettle();

    expect(gateway.signInCalls, isEmpty);
    expect(gateway.signUpCalls, isEmpty);
    expect(find.byType(CircularProgressIndicator), findsNothing);
    expect(find.text('Authentication failed.'), findsNothing);
    expect(
      containerOf(tester).read(sessionControllerProvider),
      isNot(isA<AuthSignedIn>()),
    );
  });

  testWidgets('shows not configured message and disables submit', (
    tester,
  ) async {
    await pumpAuthScreen(
      tester,
      gateway: gateway,
      config: const SupabaseConfig(url: '', anonKey: ''),
    );
    expect(find.text(kSupabaseNotConfiguredMessage), findsOneWidget);
    final button = tester.widget<FilledButton>(
      find.byKey(const Key('auth-submit')),
    );
    expect(button.onPressed, isNull);
    await tester.tap(find.byKey(const Key('auth-submit')));
    await tester.pump();
    expect(gateway.signInCalls, isEmpty);
  });
}
