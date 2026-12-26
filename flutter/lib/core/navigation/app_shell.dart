import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';

import '../../features/player/presentation/mini_player_bar.dart';

class AppShell extends StatelessWidget {
  const AppShell({super.key, required this.navigationShell});

  final StatefulNavigationShell navigationShell;

  @override
  Widget build(BuildContext context) {
    final colorScheme = Theme.of(context).colorScheme;
    final showMiniPlayer = navigationShell.currentIndex != 1;
    return Scaffold(
      body: navigationShell,
      bottomNavigationBar: Column(
        mainAxisSize: MainAxisSize.min,
        children: [
          if (showMiniPlayer)
            MiniPlayerBar(
              onTap: () => navigationShell.goBranch(1),
            ),
          NavigationBarTheme(
            data: NavigationBarThemeData(
              labelTextStyle: WidgetStateProperty.resolveWith((states) {
                final selected = states.contains(WidgetState.selected);
                return TextStyle(
                  fontSize: 11,
                  fontWeight: selected ? FontWeight.w600 : FontWeight.w500,
                  color: selected
                      ? colorScheme.onSurface
                      : colorScheme.onSurfaceVariant,
                );
              }),
            ),
            child: NavigationBar(
              selectedIndex: navigationShell.currentIndex,
              onDestinationSelected: (index) => navigationShell.goBranch(
                index,
                initialLocation: index == navigationShell.currentIndex,
              ),
              destinations: const [
                _NavDestination(
                  destinationKey: ValueKey('nav-library'),
                  icon: Icon(Icons.library_music),
                  label: 'Library',
                ),
                _NavDestination(
                  destinationKey: ValueKey('nav-playing'),
                  icon: Icon(Icons.play_circle),
                  label: 'Playing',
                ),
                _NavDestination(
                  destinationKey: ValueKey('nav-search'),
                  icon: Icon(Icons.search),
                  label: 'Search',
                ),
                _NavDestination(
                  destinationKey: ValueKey('nav-history'),
                  icon: Icon(Icons.history),
                  label: 'History',
                ),
                _NavDestination(
                  destinationKey: ValueKey('nav-settings'),
                  icon: Icon(Icons.settings),
                  label: 'Settings',
                ),
              ],
            ),
          ),
        ],
      ),
    );
  }
}

class _NavDestination extends StatelessWidget {
  const _NavDestination({
    required this.destinationKey,
    required this.icon,
    required this.label,
  });

  final Key destinationKey;
  final Widget icon;
  final String label;

  @override
  Widget build(BuildContext context) {
    return DefaultTextStyle.merge(
      softWrap: false,
      maxLines: 1,
      overflow: TextOverflow.ellipsis,
      child: NavigationDestination(
        key: destinationKey,
        icon: icon,
        label: label,
      ),
    );
  }
}
