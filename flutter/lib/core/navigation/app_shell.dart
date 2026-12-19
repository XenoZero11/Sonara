import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';

class AppShell extends StatelessWidget {
  const AppShell({super.key, required this.navigationShell});

  final StatefulNavigationShell navigationShell;

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      body: navigationShell,
      bottomNavigationBar: NavigationBarTheme(
        data: NavigationBarThemeData(
          labelTextStyle: WidgetStateProperty.resolveWith((states) {
            return TextStyle(
              fontSize: 11,
              fontWeight: states.contains(WidgetState.selected)
                  ? FontWeight.w600
                  : FontWeight.w500,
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
    return DefaultTextStyle(
      style: const TextStyle(),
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
