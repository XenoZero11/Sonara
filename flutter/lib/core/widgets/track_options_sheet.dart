import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

import '../../features/history/presentation/history_providers.dart';
import '../../features/library/domain/playlist.dart';
import '../../features/library/domain/track.dart';
import '../../features/library/presentation/library_providers.dart';
import '../../features/player/presentation/player_providers.dart';
import '../errors/app_exception.dart';
import '../errors/friendly_error.dart';

/// Opens a reusable action sheet for a track (`Play now`, `Like/Unlike`,
/// `Add to playlist`, and optional `Delete song` for the track owner).
Future<void> showTrackOptionsSheet(
  BuildContext context,
  WidgetRef ref, {
  required Track track,
  required List<Track> queue,
  required int index,
  Future<void> Function(Track track)? onDelete,
}) async {
  final trackRepo = ref.read(trackRepositoryProvider);
  final playlistRepo = ref.read(playlistRepositoryProvider);
  final libraryNotifier = ref.read(libraryControllerProvider.notifier);
  final playerNotifier = ref.read(playerControllerProvider.notifier);
  final historyNotifier = ref.read(historyControllerProvider.notifier);

  await showModalBottomSheet<void>(
    context: context,
    useRootNavigator: true,
    isScrollControlled: true,
    builder: (sheetContext) => _TrackOptionsSheet(
      track: track,
      onPlayNow: () {
        Navigator.of(sheetContext).pop();
        playWithFeedback(ref, context, track, queue: queue, index: index);
      },
      onToggleLike: () async {
        Navigator.of(sheetContext).pop();
        final nextLiked = !track.isLiked;
        try {
          await trackRepo.setLiked(track.videoId, nextLiked);
          libraryNotifier.syncTrackLiked(track.videoId, nextLiked, track: track);
          playerNotifier.syncTrackLiked(track.videoId, nextLiked);
          historyNotifier.syncTrackLiked(track.videoId, nextLiked);
          if (!context.mounted) return;
          _showSnack(
            context,
            nextLiked ? 'Added to Liked songs' : 'Removed from Liked songs',
          );
        } catch (error) {
          if (!context.mounted) return;
          _showSnack(
            context,
            error is AppException
                ? error.message
                : friendlyErrorMessage(
                    error,
                    fallback: 'Could not update like.',
                  ),
          );
        }
      },
      onAddToPlaylist: (playlist) async {
        Navigator.of(sheetContext).pop();
        try {
          await playlistRepo.addTrack(playlist.playlistId, track.videoId);
          libraryNotifier.refresh(silent: true);
          if (!context.mounted) return;
          _showSnack(context, 'Added to ${playlist.title}');
        } catch (error) {
          if (!context.mounted) return;
          _showSnack(
            context,
            error is AppException
                ? error.message
                : friendlyErrorMessage(
                    error,
                    fallback: 'Could not add song to playlist.',
                  ),
          );
        }
      },
      onDelete: onDelete == null
          ? null
          : () {
              Navigator.of(sheetContext).pop();
              onDelete(track);
            },
    ),
  );
}

void _showSnack(BuildContext context, String message) {
  ScaffoldMessenger.of(context)
    ..hideCurrentSnackBar()
    ..showSnackBar(SnackBar(content: Text(message)));
}

class _TrackOptionsSheet extends ConsumerStatefulWidget {
  const _TrackOptionsSheet({
    required this.track,
    required this.onPlayNow,
    required this.onToggleLike,
    required this.onAddToPlaylist,
    this.onDelete,
  });

  final Track track;
  final VoidCallback onPlayNow;
  final VoidCallback onToggleLike;
  final ValueChanged<Playlist> onAddToPlaylist;
  final VoidCallback? onDelete;

  @override
  ConsumerState<_TrackOptionsSheet> createState() => _TrackOptionsSheetState();
}

class _TrackOptionsSheetState extends ConsumerState<_TrackOptionsSheet> {
  late Future<List<Playlist>> _playlists;

  @override
  void initState() {
    super.initState();
    final cached = ref.read(libraryControllerProvider).value?.playlists;
    _playlists = cached != null
        ? Future.value(cached)
        : ref.read(playlistRepositoryProvider).getPlaylists();
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final track = widget.track;

    return SafeArea(
      child: ConstrainedBox(
        constraints: BoxConstraints(
          maxHeight: MediaQuery.sizeOf(context).height * 0.72,
        ),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            ListTile(
              title: Text(
                track.title,
                maxLines: 1,
                overflow: TextOverflow.ellipsis,
                style: theme.textTheme.titleMedium,
              ),
              subtitle: Text(
                track.artist,
                maxLines: 1,
                overflow: TextOverflow.ellipsis,
              ),
            ),
            const Divider(height: 1),
            ListTile(
              leading: const Icon(Icons.play_arrow),
              title: const Text('Play now'),
              onTap: widget.onPlayNow,
            ),
            ListTile(
              leading: Icon(
                track.isLiked ? Icons.favorite : Icons.favorite_border,
                color: track.isLiked ? theme.colorScheme.primary : null,
              ),
              title: Text(track.isLiked ? 'Unlike' : 'Like'),
              onTap: widget.onToggleLike,
            ),
            if (widget.onDelete != null)
              ListTile(
                leading: Icon(
                  Icons.delete_outline,
                  color: theme.colorScheme.error,
                ),
                title: Text(
                  'Delete song',
                  style: TextStyle(color: theme.colorScheme.error),
                ),
                onTap: widget.onDelete,
              ),
            const Divider(height: 1),
            Padding(
              padding: const EdgeInsets.fromLTRB(16, 12, 16, 4),
              child: Text(
                'Add to playlist',
                style: theme.textTheme.titleSmall?.copyWith(
                  color: theme.colorScheme.onSurfaceVariant,
                ),
              ),
            ),
            Flexible(
              child: FutureBuilder<List<Playlist>>(
                future: _playlists,
                builder: (context, snapshot) {
                  if (snapshot.connectionState == ConnectionState.waiting) {
                    return const Padding(
                      padding: EdgeInsets.all(20),
                      child: Center(child: CircularProgressIndicator()),
                    );
                  }
                  final playlists = snapshot.data ?? const <Playlist>[];
                  if (playlists.isEmpty) {
                    return const Padding(
                      padding: EdgeInsets.fromLTRB(16, 12, 16, 20),
                      child: Text(
                        'No playlists yet. Create one in Library first.',
                      ),
                    );
                  }
                  return ListView.builder(
                    shrinkWrap: true,
                    itemCount: playlists.length,
                    itemBuilder: (context, index) {
                      final playlist = playlists[index];
                      return ListTile(
                        leading: const Icon(Icons.playlist_add),
                        title: Text(
                          playlist.title,
                          maxLines: 1,
                          overflow: TextOverflow.ellipsis,
                        ),
                        onTap: () => widget.onAddToPlaylist(playlist),
                      );
                    },
                  );
                },
              ),
            ),
          ],
        ),
      ),
    );
  }
}
