import 'dart:async';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

import 'package:sonara/core/app_info.dart';
import 'package:sonara/core/errors/app_exception.dart';
import 'package:sonara/core/theme/app_theme.dart';
import 'package:sonara/core/widgets/confirm_dialog.dart';
import 'package:sonara/features/auth/domain/auth_models.dart';
import 'package:sonara/features/auth/presentation/auth_providers.dart';
import 'package:sonara/features/player/presentation/player_providers.dart';
import 'package:sonara/features/settings/presentation/theme_providers.dart';

class SettingsScreen extends ConsumerStatefulWidget {
  const SettingsScreen({super.key});

  @override
  ConsumerState<SettingsScreen> createState() => _SettingsScreenState();
}

class _SettingsScreenState extends ConsumerState<SettingsScreen> {
  bool _isLoggingOut = false;

  Future<void> _logout() async {
    setState(() => _isLoggingOut = true);
    ref.read(playerControllerProvider.notifier).stop();
    try {
      await ref.read(sessionControllerProvider.notifier).signOut();
    } catch (e) {
      if (mounted) {
        showErrorMessage(
          context,
          e is AppException ? e.message : 'Could not log out.',
        );
      }
    } finally {
      if (mounted) {
        setState(() => _isLoggingOut = false);
      }
    }
  }

  @override
  Widget build(BuildContext context) {
    final authState = ref.watch(sessionControllerProvider);
    final email = authState is AuthSignedIn ? authState.session.email : null;
    final theme = ref.watch(themeControllerProvider);
    final colorScheme = Theme.of(context).colorScheme;

    return Scaffold(
      appBar: AppBar(title: const Text('Settings')),
      body: ListView(
        children: [
          const _SectionHeader('Account'),
          ListTile(
            leading: const Icon(Icons.account_circle),
            title: Text(email ?? 'Not signed in'),
            subtitle: const Text('Signed in with Supabase'),
          ),
          const _SectionHeader('Theme'),
          RadioGroup<AppTheme>(
            groupValue: theme,
            onChanged: (value) {
              if (value != null) {
                unawaited(
                  ref.read(themeControllerProvider.notifier).setTheme(value),
                );
              }
            },
            child: Column(
              children: [
                const RadioListTile<AppTheme>(
                  key: Key('theme-youtube-music'),
                  value: AppTheme.youtubeMusic,
                  title: Text('Red Themes'),
                  subtitle: Text('Dark theme with vibrant red accents'),
                ),
                const RadioListTile<AppTheme>(
                  key: Key('theme-dark'),
                  value: AppTheme.darkNoRed,
                  title: Text('Blue Themes'),
                  subtitle: Text('Midnight dark theme with sapphire blue accents'),
                ),
              ],
            ),
          ),
          const _SectionHeader('About'),
          ListTile(
            leading: ClipRRect(
              borderRadius: BorderRadius.circular(8),
              child: Image.asset(
                'assets/images/logo_master.png',
                width: 36,
                height: 36,
                fit: BoxFit.cover,
              ),
            ),
            title: Text('Sonara'),
            subtitle: Text('Version $kAppVersion'),
          ),
          Padding(
            padding: const EdgeInsets.all(16),
            child: FilledButton.icon(
              key: const Key('logout-button'),
              style: FilledButton.styleFrom(
                backgroundColor: colorScheme.error,
                foregroundColor: colorScheme.onError,
              ),
              onPressed: _isLoggingOut ? null : _logout,
              icon: _isLoggingOut
                  ? const SizedBox(
                      width: 18,
                      height: 18,
                      child: CircularProgressIndicator(strokeWidth: 2),
                    )
                  : const Icon(Icons.logout),
              label: Text(_isLoggingOut ? 'Logging out…' : 'Log out'),
            ),
          ),
        ],
      ),
    );
  }
}

class _SectionHeader extends StatelessWidget {
  const _SectionHeader(this.title);

  final String title;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Padding(
      padding: const EdgeInsets.fromLTRB(16, 16, 16, 4),
      child: Text(
        title,
        style: theme.textTheme.labelLarge?.copyWith(
          color: theme.colorScheme.primary,
          fontWeight: FontWeight.w600,
        ),
      ),
    );
  }
}
