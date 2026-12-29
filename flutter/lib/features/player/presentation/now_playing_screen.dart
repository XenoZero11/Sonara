import 'dart:math';
import 'dart:ui' show ImageFilter;

import 'package:cached_network_image/cached_network_image.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart' hide RepeatMode;

import '../../../core/utils/formatters.dart';
import '../../../core/widgets/cover_art.dart';
import '../domain/playback_models.dart';
import 'player_providers.dart';
import 'queue_sheet.dart';

class NowPlayingScreen extends ConsumerStatefulWidget {
  const NowPlayingScreen({super.key});

  @override
  ConsumerState<NowPlayingScreen> createState() => _NowPlayingScreenState();
}

class _NowPlayingScreenState extends ConsumerState<NowPlayingScreen> {
  void showQueueSheet() {
    showModalBottomSheet<void>(
      context: context,
      useRootNavigator: true,
      isScrollControlled: true,
      builder: (_) => const QueueSheet(),
    );
  }

  @override
  Widget build(BuildContext context) {
    final state = ref.watch(playerControllerProvider);
    final controller = ref.read(playerControllerProvider.notifier);
    final theme = Theme.of(context);
    final colorScheme = theme.colorScheme;
    final track = state.track;
    final thumbnail = track?.thumbnailUrl?.trim();

    ref.listen<String?>(playerControllerProvider.select((s) => s.error), (
      previous,
      next,
    ) {
      if (next == null || !mounted) return;
      ScaffoldMessenger.of(context)
        ..hideCurrentSnackBar()
        ..showSnackBar(
          SnackBar(
            content: Text(next),
            action: SnackBarAction(
              label: 'Dismiss',
              onPressed: controller.clearError,
            ),
          ),
        ).closed.then((_) {
          if (mounted) controller.clearError();
        });
    });

    return Scaffold(
      body: Stack(
        children: [
          if (thumbnail != null && thumbnail.isNotEmpty) ...[
            Positioned.fill(
              child: ImageFiltered(
                imageFilter: ImageFilter.blur(sigmaX: 48, sigmaY: 48),
                child: CachedNetworkImage(
                  imageUrl: thumbnail,
                  fit: BoxFit.cover,
                  placeholder: (_, _) => const SizedBox.shrink(),
                  errorWidget: (_, _, _) => const SizedBox.shrink(),
                ),
              ),
            ),
            Positioned.fill(
              child: ColoredBox(
                color: colorScheme.surface.withValues(alpha: 0.86),
              ),
            ),
          ],
          SafeArea(
            child: Column(
              children: [
                Padding(
                  padding: const EdgeInsets.fromLTRB(20, 8, 8, 0),
                  child: Row(
                    children: [
                      Expanded(
                        child: Text(
                          'Now Playing',
                          style: theme.textTheme.titleLarge,
                        ),
                      ),
                      IconButton(
                        key: const Key('queue-button'),
                        icon: const Icon(Icons.queue_music),
                        tooltip: 'Queue',
                        onPressed: showQueueSheet,
                      ),
                    ],
                  ),
                ),
                Expanded(
                  child: track == null
                      ? Center(
                          child: Column(
                            mainAxisSize: MainAxisSize.min,
                            children: [
                              Text(
                                'Nothing playing',
                                style: theme.textTheme.titleMedium,
                              ),
                              const SizedBox(height: 8),
                              Text(
                                'Pick a song from your library',
                                style: theme.textTheme.bodyMedium?.copyWith(
                                  color: colorScheme.onSurfaceVariant,
                                ),
                              ),
                            ],
                          ),
                        )
                      : _buildTrackContent(context, state),
                ),
              ],
            ),
          ),
        ],
      ),
    );
  }

  Widget _buildTrackContent(BuildContext context, PlaybackSnapshot state) {
    final theme = Theme.of(context);
    final colorScheme = theme.colorScheme;
    final controller = ref.read(playerControllerProvider.notifier);
    final track = state.track!;
    final liked = track.isLiked || state.likeStatus == LikeStatus.like;

    return LayoutBuilder(
      builder: (context, constraints) {
        final artSize = min(
          constraints.maxWidth * 0.82,
          max(140.0, constraints.maxHeight - 330.0),
        );
        return SingleChildScrollView(
          key: const Key('now-playing-scroll'),
          padding: const EdgeInsets.fromLTRB(20, 8, 20, 24),
          child: ConstrainedBox(
            constraints: BoxConstraints(minHeight: constraints.maxHeight),
            child: Column(
              children: [
                SizedBox(
                  key: const Key('now-playing-artwork'),
                  width: artSize,
                  height: artSize,
                  child: CoverArt(url: track.thumbnailUrl, size: artSize),
                ),
                const SizedBox(height: 16),
                Row(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Expanded(
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          Text(
                            track.title,
                            key: const Key('now-playing-title'),
                            maxLines: 2,
                            overflow: TextOverflow.ellipsis,
                            style: theme.textTheme.titleLarge,
                          ),
                          const SizedBox(height: 4),
                          Text(
                            track.artist,
                            key: const Key('now-playing-artist'),
                            maxLines: 1,
                            overflow: TextOverflow.ellipsis,
                            style: theme.textTheme.bodyMedium?.copyWith(
                              color: colorScheme.onSurfaceVariant,
                            ),
                          ),
                        ],
                      ),
                    ),
                    IconButton(
                      key: const Key('like-button'),
                      tooltip: liked ? 'Unlike' : 'Like',
                      icon: Icon(
                        liked ? Icons.favorite : Icons.favorite_border,
                        color: liked ? colorScheme.primary : null,
                      ),
                      onPressed: controller.toggleLike,
                    ),
                  ],
                ),
                const SizedBox(height: 8),
                _SeekBar(
                  positionMs: state.positionMs,
                  durationMs: state.durationMs,
                  fallbackDurationMs: track.durationMs,
                  onSeek: controller.seekTo,
                ),
                Row(
                  mainAxisAlignment: MainAxisAlignment.spaceEvenly,
                  children: [
                    IconButton(
                      key: const Key('shuffle-button'),
                      tooltip: 'Shuffle',
                      icon: Icon(
                        Icons.shuffle,
                        color: state.shuffle
                            ? colorScheme.primary
                            : colorScheme.onSurfaceVariant,
                      ),
                      onPressed: () => controller.setShuffle(!state.shuffle),
                    ),
                    IconButton(
                      key: const Key('previous-button'),
                      tooltip: 'Previous',
                      icon: const Icon(Icons.skip_previous),
                      onPressed: controller.previous,
                    ),
                    IconButton(
                      key: const Key('play-pause-button'),
                      tooltip: state.isPlaying ? 'Pause' : 'Play',
                      iconSize: 64,
                      color: colorScheme.onSurface,
                      icon: Icon(
                        state.isPlaying
                            ? Icons.pause_circle_filled
                            : Icons.play_circle_filled,
                      ),
                      onPressed: controller.togglePlayPause,
                    ),
                    IconButton(
                      key: const Key('next-button'),
                      tooltip: 'Next',
                      icon: const Icon(Icons.skip_next),
                      onPressed: controller.next,
                    ),
                    IconButton(
                      key: const Key('repeat-button'),
                      tooltip: 'Repeat',
                      icon: Icon(
                        state.repeatMode == RepeatMode.one
                            ? Icons.repeat_one
                            : Icons.repeat,
                        color: state.repeatMode == RepeatMode.none
                            ? colorScheme.onSurfaceVariant
                            : colorScheme.primary,
                      ),
                      onPressed: controller.cycleRepeat,
                    ),
                  ],
                ),
                const SizedBox(height: 4),
                Row(
                  children: [
                    IconButton(
                      key: const Key('mute-button'),
                      tooltip: state.muted ? 'Unmute' : 'Mute',
                      icon: Icon(
                        state.muted ? Icons.volume_off : Icons.volume_up,
                      ),
                      onPressed: controller.toggleMute,
                    ),
                    Expanded(
                      child: Slider(
                        key: const Key('volume-slider'),
                        min: 0,
                        max: 1,
                        value: state.muted ? 0 : state.volume,
                        onChanged: (v) {
                          controller.setMuted(false);
                          controller.setVolume(v);
                        },
                      ),
                    ),
                  ],
                ),
              ],
            ),
          ),
        );
      },
    );
  }
}

class _SeekBar extends StatefulWidget {
  const _SeekBar({
    required this.positionMs,
    required this.durationMs,
    required this.fallbackDurationMs,
    required this.onSeek,
  });

  final int positionMs;
  final int durationMs;
  final int fallbackDurationMs;
  final ValueChanged<int> onSeek;

  @override
  State<_SeekBar> createState() => _SeekBarState();
}

class _SeekBarState extends State<_SeekBar> {
  double? _dragMs;

  @override
  Widget build(BuildContext context) {
    final effectiveDurationMs = widget.durationMs > 0
        ? widget.durationMs
        : widget.fallbackDurationMs;
    final canSeek = widget.durationMs > 0;
    final max = effectiveDurationMs > 0 ? effectiveDurationMs.toDouble() : 1.0;
    final rawDisplayed = _dragMs ?? widget.positionMs.toDouble();
    final clampedDisplayed = effectiveDurationMs > 0
        ? rawDisplayed.clamp(0.0, max).toDouble()
        : 0.0;
    final labelStyle = Theme.of(context).textTheme.bodySmall;

    return Column(
      children: [
        Slider(
          key: const Key('seek-slider'),
          min: 0,
          max: max,
          value: clampedDisplayed,
          onChanged: canSeek ? (v) => setState(() => _dragMs = v) : null,
          onChangeEnd: (v) {
            setState(() => _dragMs = null);
            widget.onSeek(v.round());
          },
        ),
        Padding(
          padding: const EdgeInsets.symmetric(horizontal: 12),
          child: Row(
            mainAxisAlignment: MainAxisAlignment.spaceBetween,
            children: [
              Text(formatDuration(clampedDisplayed.round()), style: labelStyle),
              Text(formatDuration(effectiveDurationMs), style: labelStyle),
            ],
          ),
        ),
      ],
    );
  }
}
