/// Selectable application themes, persisted by [storageKey].
enum AppTheme {
  /// Dark theme with YouTube Music red accents.
  youtubeMusic('youtube_music'),

  /// Dark theme without red accents.
  darkNoRed('dark_no_red');

  const AppTheme(this.storageKey);

  final String storageKey;

  static const AppTheme defaultTheme = AppTheme.youtubeMusic;

  /// Parses a stored value, falling back to [defaultTheme] when unknown.
  static AppTheme fromStorage(String? value) {
    for (final theme in AppTheme.values) {
      if (theme.storageKey == value) {
        return theme;
      }
    }
    return defaultTheme;
  }
}
