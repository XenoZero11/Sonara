import 'package:cached_network_image/cached_network_image.dart';
import 'package:flutter/foundation.dart' show kIsWeb;
import 'package:material_ui/material_ui.dart';

/// Square album artwork with a themed music-note fallback.
class CoverArt extends StatelessWidget {
  const CoverArt({super.key, this.url, required this.size, this.radius = 12});

  final String? url;
  final double size;
  final double radius;

  @override
  Widget build(BuildContext context) {
    final colorScheme = Theme.of(context).colorScheme;
    final trimmed = url?.trim();
    final fallback = Container(
      width: size,
      height: size,
      color: colorScheme.surfaceContainerHighest,
      alignment: Alignment.center,
      child: Icon(
        Icons.music_note,
        size: size * 0.4,
        color: colorScheme.onSurfaceVariant,
      ),
    );

    final cacheDimension = kIsWeb
        ? null
        : (size * MediaQuery.devicePixelRatioOf(context))
            .round()
            .clamp(1, 2048);

    return ClipRRect(
      borderRadius: BorderRadius.circular(radius),
      child: trimmed == null || trimmed.isEmpty
          ? fallback
          : CachedNetworkImage(
              key: ValueKey(_stableCacheKey(trimmed)),
              imageUrl: trimmed,
              width: size,
              height: size,
              fit: BoxFit.cover,
              fadeInDuration: const Duration(milliseconds: 120),
              fadeOutDuration: Duration.zero,
              placeholder: (_, _) => fallback,
              errorWidget: (_, _, _) => fallback,
              cacheKey: _stableCacheKey(trimmed),
              memCacheWidth: cacheDimension,
              memCacheHeight: cacheDimension,
            ),
    );
  }

  /// Strips rotating query parameters (e.g. Supabase signed URL tokens) so
  /// covers remain cached across Library, History, Search, and Now Playing.
  static String _stableCacheKey(String url) {
    final uri = Uri.tryParse(url);
    if (uri == null || !uri.hasQuery) return url;
    return uri
        .replace(query: '', fragment: '')
        .toString()
        .replaceAll(RegExp(r'[?#]$'), '');
  }
}
