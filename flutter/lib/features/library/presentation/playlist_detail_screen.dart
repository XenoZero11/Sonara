import 'dart:math';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

import '../../../core/errors/app_exception.dart';
import '../../../core/errors/friendly_error.dart';
import '../../../core/widgets/confirm_dialog.dart';
import '../../../core/widgets/cover_art.dart';
import '../../player/presentation/player_providers.dart';
import '../domain/track.dart';
import 'add_songs_sheet.dart';
import 'library_providers.dart';
import 'playlist_detail_controller.dart';

class PlaylistDetailScreen extends ConsumerStatefulWidget {
  const PlaylistDetailScreen({super.key, required this.playlistId});

  final String playlistId;

  @override
  ConsumerState<PlaylistDetailScreen> createState() =>
      _PlaylistDetailScreenState();
}

class _PlaylistDetailScreenState extends ConsumerState<PlaylistDetailScreen> {
  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!mounted) return;
      final controller = ref.read(
        playlistDetailControllerProvider(widget.playlistId),
      );
      if (!controller.hasLoaded && !controller.isLoading) {
        controller.load();
      }
    });
  }

  PlaylistDetailController _controller() {
    return ref.read(playlistDetailControllerProvider(widget.playlistId));
  }

  Future<void> _playShuffled(List<Track> tracks) async {
    final player = ref.read(playerControllerProvider.notifier);
    await player.setShuffle(true);
    if (!mounted || tracks.isEmpty) return;
    final pick = tracks[Random().nextInt(tracks.length)];
    await playWithFeedback(ref, context, pick, queue: tracks);
  }

  Future<void> _openAddSongs() async {
    final controller = _controller();
    await showModalBottomSheet<void>(
      context: context,
      useRootNavigator: true,
      isScrollControlled: true,
      builder: (_) => AddSongsSheet(controller: controller),
    );
  }

  Future<void> _openEdit() async {
    final playlist = _controller().playlist;
    if (playlist == null) return;
    await showDialog<void>(
      context: context,
      useRootNavigator: true,
      builder: (_) => _EditPlaylistDialog(controller: _controller()),
    );
  }

  Future<void> _handleReorder(int oldIndex, int newIndex) async {
    final target = newIndex > oldIndex ? newIndex - 1 : newIndex;
    try {
      await _controller().reorder(oldIndex, target);
    } catch (e) {
      if (!mounted) return;
      showErrorMessage(
        context,
        e is AppException ? e.message : 'Could not reorder this playlist.',
      );
    }
  }

  Future<void> _remove(Track track) async {
    try {
      await _controller().removeTrack(track);
    } catch (e) {
      if (!mounted) return;
      showErrorMessage(
        context,
        e is AppException
            ? e.message
            : 'Could not remove the track from this playlist.',
      );
    }
  }

  Future<void> _confirmDelete() async {
    final controller = _controller();
    final title = controller.playlist?.title ?? 'Playlist';
    final confirmed = await showConfirmDialog(
      context,
      title: 'Delete playlist?',
      message: '"$title" and its track list will be removed.',
      confirmLabel: 'Delete',
    );
    if (!confirmed || !mounted) return;
    try {
      await controller.deletePlaylist();
      if (mounted) Navigator.of(context).pop();
    } catch (e) {
      if (!mounted) return;
      showErrorMessage(
        context,
        e is AppException ? e.message : 'Could not delete this playlist.',
      );
    }
  }

  Widget _buildHeader(BuildContext context, PlaylistDetailController controller) {
    final theme = Theme.of(context);
    final description = controller.playlist?.description?.trim();
    final tracks = controller.tracks;
    final hasTracks = tracks.isNotEmpty;
    return Padding(
      padding: const EdgeInsets.fromLTRB(16, 16, 16, 8),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(
            controller.playlist?.title ?? 'Playlist',
            style: theme.textTheme.headlineSmall,
          ),
          if (description != null && description.isNotEmpty) ...[
            const SizedBox(height: 4),
            Text(description, style: theme.textTheme.bodyMedium),
          ],
          const SizedBox(height: 4),
          Text('${tracks.length} tracks', style: theme.textTheme.bodySmall),
          const SizedBox(height: 12),
          Wrap(
            spacing: 8,
            runSpacing: 8,
            children: [
              FilledButton.icon(
                key: const Key('playlist-play-all-button'),
                onPressed: hasTracks
                    ? () => playWithFeedback(
                        ref,
                        context,
                        tracks.first,
                        queue: tracks,
                        index: 0,
                      )
                    : null,
                icon: const Icon(Icons.play_arrow),
                label: const Text('Play all'),
              ),
              OutlinedButton.icon(
                key: const Key('playlist-shuffle-button'),
                onPressed: hasTracks ? () => _playShuffled(tracks) : null,
                icon: const Icon(Icons.shuffle),
                label: const Text('Shuffle'),
              ),
              OutlinedButton.icon(
                key: const Key('add-songs-button'),
                onPressed: _openAddSongs,
                icon: const Icon(Icons.add),
                label: const Text('Add songs'),
              ),
            ],
          ),
        ],
      ),
    );
  }

  Widget _buildBody(BuildContext context, PlaylistDetailController controller) {
    if (controller.isLoading ||
        (!controller.hasLoaded && controller.error == null)) {
      return const Center(child: CircularProgressIndicator());
    }
    final error = controller.error;
    if (error != null) {
      return Center(
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            Padding(
              padding: const EdgeInsets.symmetric(horizontal: 24),
              child: Text(error, textAlign: TextAlign.center),
            ),
            const SizedBox(height: 12),
            FilledButton(
              onPressed: controller.load,
              child: const Text('Retry'),
            ),
          ],
        ),
      );
    }
    final tracks = controller.tracks;
    return Column(
      children: [
        _buildHeader(context, controller),
        Expanded(
          child: tracks.isEmpty
              ? const Center(
                  child: Padding(
                    padding: EdgeInsets.symmetric(horizontal: 24),
                    child: Text(
                      'This playlist is empty. Tap Add songs to add from your library.',
                      textAlign: TextAlign.center,
                    ),
                  ),
                )
              : ReorderableListView.builder(
                  buildDefaultDragHandles: false,
                  padding: const EdgeInsets.only(bottom: 24),
                  itemCount: tracks.length,
                  // Brief/ruling requires onReorder's Flutter index convention
                  // and the screen adjusts newIndex before calling controller.
                  // ignore: deprecated_member_use
                  onReorder: _handleReorder,
                  itemBuilder: (context, index) {
                    final track = tracks[index];
                    return ListTile(
                      key: ValueKey(track.videoId),
                      leading: Row(
                        mainAxisSize: MainAxisSize.min,
                        children: [
                          ReorderableDragStartListener(
                            index: index,
                            child: Tooltip(
                              message: 'Reorder ${track.title}',
                              child: const Icon(Icons.drag_handle),
                            ),
                          ),
                          const SizedBox(width: 8),
                          CoverArt(url: track.thumbnailUrl, size: 48),
                        ],
                      ),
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
                            tooltip: 'Remove ${track.title}',
                            icon: const Icon(Icons.close),
                            onPressed: () => _remove(track),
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
      ],
    );
  }

  @override
  Widget build(BuildContext context) {
    final controller = ref.watch(
      playlistDetailControllerProvider(widget.playlistId),
    );
    return ListenableBuilder(
      listenable: controller,
      builder: (context, _) {
        return Scaffold(
          appBar: AppBar(
            title: Text(controller.playlist?.title ?? 'Playlist'),
            actions: [
              if (controller.playlist != null)
                IconButton(
                  key: const Key('edit-playlist-button'),
                  tooltip: 'Edit playlist',
                  icon: const Icon(Icons.edit_outlined),
                  onPressed: _openEdit,
                ),
              IconButton(
                tooltip: 'Delete playlist',
                icon: const Icon(Icons.delete_outline),
                onPressed: _confirmDelete,
              ),
            ],
          ),
          body: _buildBody(context, controller),
        );
      },
    );
  }
}

class _EditPlaylistDialog extends StatefulWidget {
  const _EditPlaylistDialog({required this.controller});

  final PlaylistDetailController controller;

  @override
  State<_EditPlaylistDialog> createState() => _EditPlaylistDialogState();
}

class _EditPlaylistDialogState extends State<_EditPlaylistDialog> {
  late final TextEditingController _titleController;
  late final TextEditingController _descriptionController;
  bool _saving = false;
  String? _error;

  @override
  void initState() {
    super.initState();
    _titleController = TextEditingController(
      text: widget.controller.playlist?.title ?? '',
    );
    _descriptionController = TextEditingController(
      text: widget.controller.playlist?.description ?? '',
    );
  }

  @override
  void dispose() {
    _titleController.dispose();
    _descriptionController.dispose();
    super.dispose();
  }

  Future<void> _save() async {
    if (_saving) return;
    final title = _titleController.text.trim();
    if (title.isEmpty) {
      setState(() => _error = 'Title is required.');
      return;
    }
    setState(() {
      _saving = true;
      _error = null;
    });
    final description = _descriptionController.text.trim();
    try {
      await widget.controller.updatePlaylist(
        title,
        description.isEmpty ? null : description,
      );
      if (mounted) Navigator.of(context).pop();
    } catch (e) {
      if (!mounted) return;
      setState(() {
        _saving = false;
        _error = e is AppException
            ? e.message
            : friendlyErrorMessage(
                e,
                fallback: 'Could not update this playlist.',
              );
      });
    }
  }

  @override
  Widget build(BuildContext context) {
    return AlertDialog(
      title: const Text('Edit playlist'),
      content: Column(
        mainAxisSize: MainAxisSize.min,
        children: [
          TextField(
            key: const Key('edit-playlist-title-field'),
            controller: _titleController,
            autofocus: true,
            decoration: const InputDecoration(labelText: 'Title'),
          ),
          TextField(
            key: const Key('edit-playlist-description-field'),
            controller: _descriptionController,
            decoration: const InputDecoration(labelText: 'Description'),
          ),
          if (_error != null) ...[
            const SizedBox(height: 8),
            Text(
              _error!,
              key: const Key('edit-playlist-error'),
              style: TextStyle(color: Theme.of(context).colorScheme.error),
            ),
          ],
        ],
      ),
      actions: [
        TextButton(
          key: const Key('edit-playlist-cancel'),
          onPressed: _saving ? null : () => Navigator.of(context).pop(),
          child: const Text('Cancel'),
        ),
        FilledButton(
          key: const Key('edit-playlist-save'),
          onPressed: _saving ? null : _save,
          child: _saving
              ? SizedBox(
                  width: 20,
                  height: 20,
                  child: CircularProgressIndicator(
                    strokeWidth: 2,
                    color: Theme.of(context).colorScheme.onPrimary,
                  ),
                )
              : const Text('Save'),
        ),
      ],
    );
  }
}
