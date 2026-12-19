// Pure formatting and SQL-pattern helpers shared by domain models and data
// layers.

/// Escapes LIKE wildcards so user input matches literally.
///
/// Backslash is replaced first so the escapes added for `%` and `_` are not
/// themselves doubled. Callers wrap the result in `%...%`.
String escapeLikePattern(String raw) => raw
    .replaceAll(r'\', r'\\')
    .replaceAll('%', r'\%')
    .replaceAll('_', r'\_');

/// Builds a PostgREST `or` filter matching [pattern] against title, artist,
/// and album.
///
/// [pattern] is expected to already be LIKE-escaped (see [escapeLikePattern])
/// and wrapped in `%...%` by the caller. This function only escapes the value
/// for PostgREST double-quoted filter syntax (`\` -> `\\`, `"` -> `\"`).
String buildSearchFilter(String pattern) {
  final escaped = pattern.replaceAll(r'\', r'\\').replaceAll('"', r'\"');
  return 'title.ilike."$escaped",artist.ilike."$escaped",album.ilike."$escaped"';
}

/// Strips only the last extension, trims, and falls back to "Untitled" when
/// the result is blank (empty name, or a dot-only name like ".mp3").
String defaultTitleFromFileName(String fileName) {
  final trimmed = fileName.trim();
  if (trimmed.isEmpty) return 'Untitled';
  final lastDotIdx = trimmed.lastIndexOf('.');
  final base = lastDotIdx < 0 ? trimmed : trimmed.substring(0, lastDotIdx);
  final cleaned = base.trim();
  return cleaned.isEmpty ? 'Untitled' : cleaned;
}

/// Renders milliseconds as `m:ss`, truncating partial seconds.
String formatDuration(int durationMs) {
  final totalSeconds = durationMs ~/ 1000;
  final minutes = totalSeconds ~/ 60;
  final seconds = totalSeconds % 60;
  return '$minutes:${seconds.toString().padLeft(2, '0')}';
}

/// Formats an ISO-8601 timestamp as local `yyyy-MM-dd HH:mm`.
///
/// Falls back to the raw [iso] string when it cannot be parsed.
String formatPlayedAt(String iso) {
  final parsed = DateTime.tryParse(iso);
  if (parsed == null) return iso;
  final local = parsed.toLocal();
  String two(int value) => value.toString().padLeft(2, '0');
  final year = local.year.toString().padLeft(4, '0');
  return '$year-${two(local.month)}-${two(local.day)} '
      '${two(local.hour)}:${two(local.minute)}';
}

/// Clamps a raw duration into the 32-bit signed integer range `0..2147483647`.
int clampDurationMs(int raw) {
  if (raw < 0) return 0;
  if (raw > 2147483647) return 2147483647;
  return raw;
}
