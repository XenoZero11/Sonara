import 'dart:math';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

import '../../../core/widgets/cover_art.dart';
import '../../player/presentation/player_providers.dart';
import '../domain/track.dart';

class LikedTab extends ConsumerStatefulWidget {
  const LikedTab({
    super.key,
    required this.liked,
    required this.onUnlike,
    this.onRefresh,
  });

  final List<Track> liked;
  final Future<void> Function(Track track) onUnlike;
  final Future<void> Function()? onRefresh;

  @override
  ConsumerState<LikedTab> createState() => _LikedTabState();
}

class _LikedTabState extends ConsumerState<LikedTab> {
  final Map<String, int> _dismissGenerations = {};

  Future<void> _playShuffled() async {
    final tracks = widget.liked;
    final controller = ref.read(playerControllerProvider.notifier);
    await controller.setShuffle(true);
    if (!mounted || tracks.isEmpty) return;
    final pick = tracks[Random().nextInt(tracks.length)];
    await playWithFeedback(ref, context, pick, queue: tracks);
  }

  void _handleDismissed(Track track) {
    setState(() {
      _dismissGenerations[track.videoId] =
          (_dismissGenerations[track.videoId] ?? 0) + 1;
    });
    widget.onUnlike(track);
  }

  @override
  Widget build(BuildContext context) {
    final liked = widget.liked;
    if (liked.isEmpty) {
      return RefreshIndicator(
        onRefresh: widget.onRefresh ?? () async {},
        child: LayoutBuilder(
          builder: (context, constraints) => SingleChildScrollView(
            physics: const AlwaysScrollableScrollPhysics(),
            child: ConstrainedBox(
              constraints: BoxConstraints(minHeight: constraints.maxHeight),
              child: const Center(
                child: Padding(
                  padding: EdgeInsets.symmetric(horizontal: 24),
                  child: Text(
                    'No liked songs yet. Tap the like button on Now Playing to save one.',
                    textAlign: TextAlign.center,
                  ),
                ),
              ),
            ),
          ),
        ),
      );
    }

    final colorScheme = Theme.of(context).colorScheme;

    return Column(
      children: [
        Padding(
          padding: const EdgeInsets.fromLTRB(16, 12, 16, 8),
          child: Row(
            children: [
              FilledButton.icon(
                key: const Key('liked-play-all-button'),
                onPressed: () => playWithFeedback(
                  ref,
                  context,
                  liked.first,
                  queue: liked,
                  index: 0,
                ),
                icon: const Icon(Icons.play_arrow),
                label: const Text('Play all'),
              ),
              const SizedBox(width: 12),
              OutlinedButton.icon(
                key: const Key('liked-shuffle-button'),
                onPressed: _playShuffled,
                icon: const Icon(Icons.shuffle),
                label: const Text('Shuffle'),
              ),
            ],
          ),
        ),
        const Divider(height: 1),
        Expanded(
          child: RefreshIndicator(
            onRefresh: widget.onRefresh ?? () async {},
            child: ListView.builder(
              physics: const AlwaysScrollableScrollPhysics(),
              padding: const EdgeInsets.only(bottom: 120),
              itemCount: liked.length,
            itemBuilder: (context, index) {
              final track = liked[index];
              final generation = _dismissGenerations[track.videoId] ?? 0;
              return KeyedSubtree(
                key: ValueKey('liked-row-${track.videoId}-$generation'),
                child: Dismissible(
                  key: ValueKey('liked-${track.videoId}'),
                  direction: DismissDirection.endToStart,
                  background: Container(
                    color: colorScheme.error,
                    alignment: Alignment.centerRight,
                    padding: const EdgeInsets.only(right: 16),
                    child: Icon(Icons.delete, color: colorScheme.onError),
                  ),
                  confirmDismiss: (_) async => true,
                  onDismissed: (_) => _handleDismissed(track),
                  child: ListTile(
                    leading: CoverArt(url: track.thumbnailUrl, size: 48),
                    title: Text(
                      track.title,
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                    ),
                    subtitle: Text(
                      track.artist,
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                    ),
                    trailing: Row(
                      mainAxisSize: MainAxisSize.min,
                      children: [
                        Text(
                          track.durationLabel,
                          style: Theme.of(context).textTheme.bodySmall,
                        ),
                        IconButton(
                          tooltip: 'Remove from liked songs',
                          icon: Icon(
                            Icons.favorite,
                            color: colorScheme.primary,
                          ),
                          onPressed: () => widget.onUnlike(track),
                        ),
                      ],
                    ),
                    onTap: () => playWithFeedback(
                      ref,
                      context,
                      track,
                      queue: liked,
                      index: index,
                    ),
                  ),
                ),
              );
            },
            ),
          ),
        ),
      ],
    );
  }
}
