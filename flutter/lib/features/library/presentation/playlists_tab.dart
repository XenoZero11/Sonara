import 'package:material_ui/material_ui.dart';

import '../../../core/widgets/cover_art.dart';
import '../domain/playlist.dart';

class PlaylistsTab extends StatelessWidget {
  const PlaylistsTab({
    super.key,
    required this.playlists,
    required this.onOpen,
    required this.onDelete,
    this.onRefresh,
  });

  final List<Playlist> playlists;
  final Future<void> Function(Playlist playlist) onOpen;
  final Future<void> Function(Playlist playlist) onDelete;
  final Future<void> Function()? onRefresh;

  Widget _cover(BuildContext context, Playlist playlist) {
    final colorScheme = Theme.of(context).colorScheme;
    final thumbnail = playlist.thumbnailUrl?.trim();
    if (thumbnail != null && thumbnail.isNotEmpty) {
      return Center(child: CoverArt(url: thumbnail, size: 96));
    }
    return Container(
      color: colorScheme.surfaceContainerHighest,
      alignment: Alignment.center,
      child: Icon(
        Icons.queue_music,
        size: 40,
        color: colorScheme.onSurfaceVariant,
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    if (playlists.isEmpty) {
      return RefreshIndicator(
        onRefresh: onRefresh ?? () async {},
        child: LayoutBuilder(
          builder: (context, constraints) => SingleChildScrollView(
            physics: const AlwaysScrollableScrollPhysics(),
            child: ConstrainedBox(
              constraints: BoxConstraints(minHeight: constraints.maxHeight),
              child: const Center(
                child: Text('No playlists yet. Tap + to create one.'),
              ),
            ),
          ),
        ),
      );
    }

    return RefreshIndicator(
      onRefresh: onRefresh ?? () async {},
      child: GridView.builder(
        physics: const AlwaysScrollableScrollPhysics(),
        padding: const EdgeInsets.fromLTRB(16, 16, 16, 120),
      gridDelegate: const SliverGridDelegateWithMaxCrossAxisExtent(
        maxCrossAxisExtent: 220,
        mainAxisExtent: 200,
        crossAxisSpacing: 12,
        mainAxisSpacing: 12,
      ),
      itemCount: playlists.length,
      itemBuilder: (context, index) {
        final playlist = playlists[index];
        return Card(
          clipBehavior: Clip.antiAlias,
          child: InkWell(
            key: ValueKey('playlist-${playlist.playlistId}'),
            onTap: () => onOpen(playlist),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                Expanded(child: _cover(context, playlist)),
                Padding(
                  padding: const EdgeInsets.fromLTRB(12, 0, 4, 8),
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Row(
                        children: [
                          Expanded(
                            child: Text(
                              playlist.title,
                              maxLines: 1,
                              overflow: TextOverflow.ellipsis,
                              style: Theme.of(context).textTheme.titleMedium,
                            ),
                          ),
                          IconButton(
                            tooltip: 'Delete playlist',
                            icon: const Icon(Icons.delete_outline),
                            onPressed: () => onDelete(playlist),
                          ),
                        ],
                      ),
                      Text(
                        playlist.trackCount == 1
                            ? '1 track'
                            : '${playlist.trackCount} tracks',
                        style: Theme.of(context).textTheme.bodySmall,
                      ),
                    ],
                  ),
                ),
              ],
            ),
          ),
        );
      },
      ),
    );
  }
}
