import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart' hide RepeatMode;

import '../../../core/widgets/cover_art.dart';
import '../domain/playback_models.dart';
import 'player_providers.dart';

class MiniPlayerBar extends ConsumerWidget {
  const MiniPlayerBar({super.key, required this.onTap});

  final VoidCallback onTap;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final snapshot = ref.watch(playerControllerProvider);
    final track = snapshot.track;
    if (track == null) return const SizedBox.shrink();

    final controller = ref.read(playerControllerProvider.notifier);
    final theme = Theme.of(context);
    final colorScheme = theme.colorScheme;
    final effectiveDurationMs = snapshot.durationMs > 0
        ? snapshot.durationMs
        : track.durationMs;
    final progress = effectiveDurationMs > 0
        ? (snapshot.positionMs / effectiveDurationMs).clamp(0.0, 1.0)
        : 0.0;
    final canNext =
        snapshot.currentIndex < snapshot.queue.length - 1 ||
        snapshot.repeatMode == RepeatMode.all;

    return Material(
      key: const ValueKey('mini-player-bar'),
      color: colorScheme.surfaceContainerHighest,
      child: InkWell(
        onTap: onTap,
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            LinearProgressIndicator(
              value: progress,
              minHeight: 2,
              backgroundColor: Colors.transparent,
              valueColor: AlwaysStoppedAnimation<Color>(colorScheme.primary),
            ),
            Padding(
              padding: const EdgeInsets.fromLTRB(12, 6, 4, 6),
              child: Row(
                children: [
                  CoverArt(url: track.thumbnailUrl, size: 42, radius: 6),
                  const SizedBox(width: 12),
                  Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      mainAxisSize: MainAxisSize.min,
                      children: [
                        Text(
                          track.title,
                          maxLines: 1,
                          overflow: TextOverflow.ellipsis,
                          style: theme.textTheme.bodyMedium?.copyWith(
                            color: colorScheme.onSurface,
                            fontWeight: FontWeight.w500,
                          ),
                        ),
                        Text(
                          track.artist,
                          maxLines: 1,
                          overflow: TextOverflow.ellipsis,
                          style: theme.textTheme.bodySmall?.copyWith(
                            color: colorScheme.onSurfaceVariant,
                          ),
                        ),
                      ],
                    ),
                  ),
                  IconButton(
                    key: const ValueKey('mini-player-previous'),
                    tooltip: 'Previous',
                    visualDensity: VisualDensity.compact,
                    icon: const Icon(Icons.skip_previous),
                    onPressed: controller.previous,
                  ),
                  IconButton(
                    key: const ValueKey('mini-player-play-pause'),
                    tooltip: snapshot.isPlaying ? 'Pause' : 'Play',
                    visualDensity: VisualDensity.compact,
                    icon: Icon(
                      snapshot.isPlaying ? Icons.pause : Icons.play_arrow,
                    ),
                    onPressed: controller.togglePlayPause,
                  ),
                  IconButton(
                    key: const ValueKey('mini-player-next'),
                    tooltip: 'Next',
                    visualDensity: VisualDensity.compact,
                    icon: const Icon(Icons.skip_next),
                    onPressed: canNext ? controller.next : null,
                  ),
                ],
              ),
            ),
          ],
        ),
      ),
    );
  }
}
