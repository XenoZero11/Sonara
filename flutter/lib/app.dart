import 'package:material_ui/material_ui.dart';

import 'package:sonara/core/theme/app_theme.dart';
import 'package:sonara/core/theme/app_theme_data.dart';

class SonaraApp extends StatelessWidget {
  const SonaraApp({super.key, required this.theme});

  final AppTheme theme;

  @override
  Widget build(BuildContext context) {
    return MaterialApp(
      title: 'Sonara',
      debugShowCheckedModeBanner: false,
      theme: buildThemeData(theme),
      home: const Scaffold(body: Center(child: Text('Sonara'))),
    );
  }
}
