import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import 'package:sonara/core/config/supabase_config.dart';
import 'package:sonara/core/errors/friendly_error.dart';
import 'package:sonara/core/providers.dart';
import 'package:sonara/features/auth/domain/auth_models.dart';
import 'package:sonara/features/auth/presentation/auth_providers.dart';

enum _AuthMode { signIn, signUp }

class AuthScreen extends ConsumerStatefulWidget {
  const AuthScreen({super.key});

  @override
  ConsumerState<AuthScreen> createState() => _AuthScreenState();
}

class _AuthScreenState extends ConsumerState<AuthScreen> {
  final _emailController = TextEditingController();
  final _passwordController = TextEditingController();
  final _confirmPasswordController = TextEditingController();

  _AuthMode _mode = _AuthMode.signIn;
  bool _loading = false;
  String? _error;

  @override
  void dispose() {
    _emailController.dispose();
    _passwordController.dispose();
    _confirmPasswordController.dispose();
    super.dispose();
  }

  void _onTabTapped(int index) {
    setState(() {
      _mode = index == 0 ? _AuthMode.signIn : _AuthMode.signUp;
      _confirmPasswordController.clear();
      _error = null;
    });
  }

  Future<void> _submit() async {
    if (_loading) return;
    if (!ref.read(supabaseConfigProvider).isConfigured) return;

    final email = _emailController.text.trim();
    final password = _passwordController.text;
    String? validationError;
    if (email.isEmpty) {
      validationError = 'Email is required.';
    } else if (password.length < 6) {
      validationError = 'Password must be at least 6 characters.';
    } else if (_mode == _AuthMode.signUp &&
        _confirmPasswordController.text != password) {
      validationError = 'Passwords do not match.';
    }
    if (validationError != null) {
      setState(() => _error = validationError);
      return;
    }

    setState(() {
      _loading = true;
      _error = null;
    });

    try {
      final controller = ref.read(sessionControllerProvider.notifier);
      if (_mode == _AuthMode.signIn) {
        await controller.signIn(email, password);
      } else {
        await controller.signUp(email, password);
      }
    } catch (error) {
      if (mounted) {
        setState(() {
          _error = friendlyErrorMessage(
            error,
            fallback: 'Authentication failed.',
          );
        });
      }
    } finally {
      if (mounted) {
        setState(() {
          _loading = false;
          _passwordController.clear();
          _confirmPasswordController.clear();
        });
      }
    }
  }

  @override
  Widget build(BuildContext context) {
    final sessionState = ref.watch(sessionControllerProvider);
    if (sessionState is AuthLoading) {
      return const Scaffold(body: Center(child: CircularProgressIndicator()));
    }
    final configured = ref.watch(supabaseConfigProvider).isConfigured;
    final theme = Theme.of(context);
    final error = _error;

    return DefaultTabController(
      length: 2,
      child: Scaffold(
        body: SafeArea(
          child: Center(
            child: SingleChildScrollView(
              padding: const EdgeInsets.all(24),
              child: ConstrainedBox(
                constraints: const BoxConstraints(maxWidth: 420),
                child: Column(
                  mainAxisSize: MainAxisSize.min,
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [
                    Text(
                      'Sonara',
                      textAlign: TextAlign.center,
                      style: theme.textTheme.headlineMedium?.copyWith(
                        fontWeight: FontWeight.bold,
                        color: theme.colorScheme.primary,
                      ),
                    ),
                    const SizedBox(height: 8),
                    Text(
                      'Your music, your library.',
                      textAlign: TextAlign.center,
                      style: theme.textTheme.bodyMedium?.copyWith(
                        color: theme.colorScheme.onSurfaceVariant,
                      ),
                    ),
                    const SizedBox(height: 24),
                    TabBar(
                      onTap: _onTabTapped,
                      tabs: const [
                        Tab(text: 'Sign in'),
                        Tab(text: 'Create account'),
                      ],
                    ),
                    const SizedBox(height: 24),
                    if (!configured) ...[
                      Card(
                        color: theme.colorScheme.errorContainer,
                        child: Padding(
                          padding: const EdgeInsets.all(12),
                          child: Text(
                            kSupabaseNotConfiguredMessage,
                            style: TextStyle(
                              color: theme.colorScheme.onErrorContainer,
                            ),
                          ),
                        ),
                      ),
                      const SizedBox(height: 16),
                    ],
                    if (error != null) ...[
                      Card(
                        color: theme.colorScheme.errorContainer,
                        child: Padding(
                          padding: const EdgeInsets.all(12),
                          child: Row(
                            children: [
                              Expanded(
                                child: Text(
                                  error,
                                  style: TextStyle(
                                    color: theme.colorScheme.onErrorContainer,
                                  ),
                                ),
                              ),
                              TextButton(
                                key: const Key('auth-dismiss'),
                                style: TextButton.styleFrom(
                                  foregroundColor:
                                      theme.colorScheme.onErrorContainer,
                                ),
                                onPressed: () => setState(() => _error = null),
                                child: const Text('Dismiss'),
                              ),
                            ],
                          ),
                        ),
                      ),
                      const SizedBox(height: 16),
                    ],
                    TextField(
                      key: const Key('email-field'),
                      controller: _emailController,
                      keyboardType: TextInputType.emailAddress,
                      textInputAction: TextInputAction.next,
                      autofillHints: const [AutofillHints.email],
                      decoration: const InputDecoration(labelText: 'Email'),
                    ),
                    const SizedBox(height: 16),
                    TextField(
                      key: const Key('password-field'),
                      controller: _passwordController,
                      obscureText: true,
                      textInputAction: _mode == _AuthMode.signUp
                          ? TextInputAction.next
                          : TextInputAction.done,
                      onSubmitted: _mode == _AuthMode.signIn && configured
                          ? (_) => _submit()
                          : null,
                      decoration: const InputDecoration(labelText: 'Password'),
                    ),
                    if (_mode == _AuthMode.signUp) ...[
                      const SizedBox(height: 16),
                      TextField(
                        key: const Key('confirm-password-field'),
                        controller: _confirmPasswordController,
                        obscureText: true,
                        textInputAction: TextInputAction.done,
                        onSubmitted: configured ? (_) => _submit() : null,
                        decoration: const InputDecoration(
                          labelText: 'Confirm password',
                        ),
                      ),
                    ],
                    const SizedBox(height: 24),
                    FilledButton(
                      key: const Key('auth-submit'),
                      onPressed: _loading || !configured ? null : _submit,
                      child: _loading
                          ? SizedBox(
                              height: 20,
                              width: 20,
                              child: CircularProgressIndicator(
                                strokeWidth: 2,
                                color: theme.colorScheme.onPrimary,
                              ),
                            )
                          : Text(
                              _mode == _AuthMode.signIn
                                  ? 'Sign in'
                                  : 'Create account',
                            ),
                    ),
                  ],
                ),
              ),
            ),
          ),
        ),
      ),
    );
  }
}
