import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

import '../../../core/errors/app_exception.dart';
import '../../../core/errors/friendly_error.dart';
import '../../../core/widgets/cover_art.dart';
import '../../library/domain/playlist.dart';
import '../../library/domain/track.dart';
import '../../player/presentation/player_providers.dart';
import 'search_controller.dart';
import 'search_providers.dart';

class SearchScreen extends ConsumerStatefulWidget {
  const SearchScreen({super.key});

  @override
  ConsumerState<SearchScreen> createState() => _SearchScreenState();
}

class _SearchScreenState extends ConsumerState<SearchScreen> {
  final TextEditingController _queryController = TextEditingController();

  @override
  void dispose() {
    _queryController.dispose();
    super.dispose();
  }

  Future<void> _showActions(
    Track track,
    List<Track> results,
    int index,
  ) async {
    final action = await showModalBottomSheet<_TrackAction>(
      context: context,
      useRootNavigator: true,
      isScrollControlled: true,
      builder: (_) => _TrackActionsSheet(track: track),
    );
    if (!mounted || action == null) return;
    if (action.playNow) {
      await playWithFeedback(ref, context, track, queue: results, index: index);
      return;
    }
    final playlist = action.playlist;
    if (playlist == null) return;
    await ref
        .read(searchControllerProvider.notifier)
        .addTrackToPlaylist(track, playlist);
  }

  Widget _buildBody(SearchState state, SongSearchController controller) {
    if (state.isSearching && state.results.isEmpty) {
      return const Center(child: CircularProgressIndicator());
    }
    if (state.error != null && state.results.isEmpty) {
      return Center(
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            Padding(
              padding: const EdgeInsets.symmetric(horizontal: 24),
              child: Text(state.error!, textAlign: TextAlign.center),
            ),
            const SizedBox(height: 12),
            FilledButton(
              onPressed: controller.submit,
              child: const Text('Retry'),
            ),
          ],
        ),
      );
    }
    if (!state.hasSearched) {
      return const Center(
        child: Padding(
          padding: EdgeInsets.symmetric(horizontal: 24),
          child: Text(
            'Search songs, artists or albums in your library.',
            textAlign: TextAlign.center,
          ),
        ),
      );
    }
    if (state.results.isEmpty) {
      return Center(
        child: Padding(
          padding: const EdgeInsets.symmetric(horizontal: 24),
          child: Text(
            'No songs in your library match "${state.query.trim()}".',
            textAlign: TextAlign.center,
          ),
        ),
      );
    }
    return ListView.builder(
      padding: const EdgeInsets.only(bottom: 96),
      itemCount: state.results.length,
      itemBuilder: (context, index) {
        final track = state.results[index];
        return ListTile(
          key: Key('search-result-$index'),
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
                tooltip: 'More options',
                icon: const Icon(Icons.more_vert),
                onPressed: () => _showActions(track, state.results, index),
              ),
            ],
          ),
          onTap: () => playWithFeedback(
            ref,
            context,
            track,
            queue: state.results,
            index: index,
          ),
          onLongPress: () => _showActions(track, state.results, index),
        );
      },
    );
  }

  @override
  Widget build(BuildContext context) {
    final state = ref.watch(searchControllerProvider);
    final controller = ref.read(searchControllerProvider.notifier);

    ref.listen<String?>(
      searchControllerProvider.select((s) => s.message),
      (previous, next) {
        if (next == null || !mounted) return;
        ScaffoldMessenger.of(context)
          ..hideCurrentSnackBar()
          ..showSnackBar(
            SnackBar(
              content: Text(next),
              action: SnackBarAction(
                label: 'Dismiss',
                onPressed: () => ref
                    .read(searchControllerProvider.notifier)
                    .dismissMessage(),
              ),
            ),
          ).closed.then((_) {
            if (mounted) {
              ref.read(searchControllerProvider.notifier).dismissMessage();
            }
          });
      },
    );

    return Scaffold(
      appBar: AppBar(title: const Text('Search')),
      body: Column(
        children: [
          Padding(
            padding: const EdgeInsets.fromLTRB(16, 8, 16, 8),
            child: TextField(
              key: const Key('search-field'),
              controller: _queryController,
              textInputAction: TextInputAction.search,
              onChanged: (value) => ref
                  .read(searchControllerProvider.notifier)
                  .onQueryChanged(value),
              onSubmitted: (_) =>
                  ref.read(searchControllerProvider.notifier).submit(),
              decoration: InputDecoration(
                prefixIcon: const Icon(Icons.search),
                hintText: 'Search your library',
                suffixIcon: state.query.isEmpty
                    ? null
                    : IconButton(
                        key: const Key('search-clear'),
                        tooltip: 'Clear search',
                        icon: const Icon(Icons.clear),
                        onPressed: () {
                          _queryController.clear();
                          ref.read(searchControllerProvider.notifier).clear();
                        },
                      ),
              ),
            ),
          ),
          Expanded(child: _buildBody(state, controller)),
        ],
      ),
    );
  }
}

class _TrackAction {
  const _TrackAction.playNow() : playNow = true, playlist = null;

  const _TrackAction.playlist(this.playlist) : playNow = false;

  final bool playNow;
  final Playlist? playlist;
}

class _TrackActionsSheet extends ConsumerStatefulWidget {
  const _TrackActionsSheet({required this.track});

  final Track track;

  @override
  ConsumerState<_TrackActionsSheet> createState() => _TrackActionsSheetState();
}

class _TrackActionsSheetState extends ConsumerState<_TrackActionsSheet> {
  late Future<List<Playlist>> _playlists;

  @override
  void initState() {
    super.initState();
    _playlists = ref.read(searchControllerProvider.notifier).loadPlaylists();
  }

  void _retry() {
    setState(() {
      _playlists = ref.read(searchControllerProvider.notifier).loadPlaylists();
    });
  }

  Widget _buildPlaylists() {
    return FutureBuilder<List<Playlist>>(
      future: _playlists,
      builder: (context, snapshot) {
        if (snapshot.connectionState == ConnectionState.waiting) {
          return const Padding(
            padding: EdgeInsets.all(24),
            child: Center(child: CircularProgressIndicator()),
          );
        }
        final error = snapshot.error;
        if (error != null) {
          final message = error is AppException
              ? error.message
              : friendlyErrorMessage(
                  error,
                  fallback: 'Could not load your playlists.',
                );
          return Padding(
            padding: const EdgeInsets.symmetric(vertical: 24),
            child: Column(
              mainAxisSize: MainAxisSize.min,
              children: [
                Text(message, textAlign: TextAlign.center),
                const SizedBox(height: 12),
                FilledButton(onPressed: _retry, child: const Text('Retry')),
              ],
            ),
          );
        }
        final playlists = snapshot.data ?? const <Playlist>[];
        if (playlists.isEmpty) {
          return const Padding(
            padding: EdgeInsets.fromLTRB(16, 12, 16, 24),
            child: Text(
              'No playlists yet. Create one in Library first.',
              textAlign: TextAlign.center,
            ),
          );
        }
        return ListView.builder(
          shrinkWrap: true,
          itemCount: playlists.length,
          itemBuilder: (context, index) {
            final playlist = playlists[index];
            return ListTile(
              key: Key('add-to-playlist-${playlist.playlistId}'),
              leading: const Icon(Icons.playlist_add),
              title: Text(
                playlist.title,
                maxLines: 1,
                overflow: TextOverflow.ellipsis,
              ),
              onTap: () =>
                  Navigator.of(context).pop(_TrackAction.playlist(playlist)),
            );
          },
        );
      },
    );
  }

  @override
  Widget build(BuildContext context) {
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
              leading: const Icon(Icons.play_arrow),
              title: const Text('Play now'),
              subtitle: Text(
                widget.track.title,
                maxLines: 1,
                overflow: TextOverflow.ellipsis,
              ),
              onTap: () => Navigator.of(context).pop(const _TrackAction.playNow()),
            ),
            const Divider(height: 1),
            Padding(
              padding: const EdgeInsets.fromLTRB(16, 16, 16, 8),
              child: Text(
                'Add to playlist',
                style: Theme.of(context).textTheme.titleMedium,
              ),
            ),
            Flexible(child: _buildPlaylists()),
          ],
        ),
      ),
    );
  }
}
