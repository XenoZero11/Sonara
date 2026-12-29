import 'dart:math';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

import '../../../core/widgets/cover_art.dart';
import '../../../core/widgets/track_options_sheet.dart';
import '../../player/presentation/player_providers.dart';
import '../domain/track.dart';

class SongsTab extends ConsumerWidget {
  const SongsTab({
    super.key,
    required this.tracks,
    required this.onDelete,
    required this.currentUserId,
    this.onRefresh,
  });

  final List<Track> tracks;
  final Future<void> Function(Track track) onDelete;
  final String? currentUserId;
  final Future<void> Function()? onRefresh;

  Future<void> _playShuffled(WidgetRef ref, BuildContext context) async {
    final controller = ref.read(playerControllerProvider.notifier);
    await controller.setShuffle(true);
    if (!context.mounted || tracks.isEmpty) return;
    final pick = tracks[Random().nextInt(tracks.length)];
    await playWithFeedback(ref, context, pick, queue: tracks);
  }

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    if (tracks.isEmpty) {
      return RefreshIndicator(
        onRefresh: onRefresh ?? () async {},
        child: LayoutBuilder(
          builder: (context, constraints) => SingleChildScrollView(
            physics: const AlwaysScrollableScrollPhysics(),
            child: ConstrainedBox(
              constraints: BoxConstraints(minHeight: constraints.maxHeight),
              child: const Center(
                child: Text('No songs yet. Tap Upload to add an MP3.'),
              ),
            ),
          ),
        ),
      );
    }

    return Column(
      children: [
        Padding(
          padding: const EdgeInsets.fromLTRB(16, 12, 16, 8),
          child: Row(
            children: [
              FilledButton.icon(
                key: const Key('play-all-button'),
                onPressed: () => playWithFeedback(
                  ref,
                  context,
                  tracks.first,
                  queue: tracks,
                  index: 0,
                ),
                icon: const Icon(Icons.play_arrow),
                label: const Text('Play all'),
              ),
              const SizedBox(width: 12),
              OutlinedButton.icon(
                key: const Key('shuffle-button'),
                onPressed: () => _playShuffled(ref, context),
                icon: const Icon(Icons.shuffle),
                label: const Text('Shuffle'),
              ),
            ],
          ),
        ),
        const Divider(height: 1),
        Expanded(
          child: RefreshIndicator(
            onRefresh: onRefresh ?? () async {},
            child: ListView.builder(
              physics: const AlwaysScrollableScrollPhysics(),
              padding: const EdgeInsets.only(bottom: 120),
              itemCount: tracks.length,
              itemBuilder: (context, index) {
                final track = tracks[index];
                final isOwner =
                    currentUserId != null && track.ownerId == currentUserId;
                return ListTile(
                  key: ValueKey('song-${track.videoId}'),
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
                      if (isOwner)
                        IconButton(
                          tooltip: 'Delete song',
                          icon: const Icon(Icons.delete_outline),
                          onPressed: () => onDelete(track),
                        ),
                      IconButton(
                        tooltip: 'More options',
                        icon: const Icon(Icons.more_vert),
                        onPressed: () => showTrackOptionsSheet(
                          context,
                          ref,
                          track: track,
                          queue: tracks,
                          index: index,
                          onDelete: isOwner ? onDelete : null,
                        ),
                      ),
                    ],
                  ),
                  onTap: () => playWithFeedback(
                    ref,
                    context,
                    track,
                    queue: tracks,
                    index: index,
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
