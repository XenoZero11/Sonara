import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';

import '../../../core/errors/app_exception.dart';
import '../../../core/errors/friendly_error.dart';
import '../../../core/widgets/confirm_dialog.dart';
import '../../auth/presentation/auth_providers.dart';
import '../domain/playlist.dart';
import '../domain/track.dart';
import 'library_providers.dart';
import 'liked_tab.dart';
import 'playlists_tab.dart';
import 'songs_tab.dart';

class LibraryScreen extends ConsumerStatefulWidget {
  const LibraryScreen({super.key});

  @override
  ConsumerState<LibraryScreen> createState() => _LibraryScreenState();
}

class _LibraryScreenState extends ConsumerState<LibraryScreen>
    with SingleTickerProviderStateMixin, WidgetsBindingObserver {
  late final TabController _tabController;

  @override
  void initState() {
    super.initState();
    _tabController = TabController(length: 3, vsync: this);
    _tabController.addListener(_handleTabChanged);
    WidgetsBinding.instance.addObserver(this);
  }

  void _handleTabChanged() {
    // Hanya rebuild saat index tab benar-benar berubah, bukan saat animasi sedang berjalan
    if (mounted && !_tabController.indexIsChanging) setState(() {});
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    _tabController.removeListener(_handleTabChanged);
    _tabController.dispose();
    super.dispose();
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.resumed) {
      ref
          .read(libraryControllerProvider.notifier)
          .refresh(silent: true);
    }
  }

  Future<void> _refresh() async {
    await ref.read(libraryControllerProvider.notifier).refresh();
  }

  void _showError(Object error, String fallback) {
    if (!mounted) return;
    final message = error is AppException
        ? error.message
        : friendlyErrorMessage(error, fallback: fallback);
    showErrorMessage(context, message);
  }

  Future<void> _openUpload() async {
    await context.push('/library/upload');
    if (!mounted) return;
    await _refresh();
  }

  Future<void> _openPlaylist(Playlist playlist) async {
    await context.push('/library/playlists/${playlist.playlistId}');
    if (!mounted) return;
    await _refresh();
  }

  Future<void> _deleteTrack(Track track) async {
    final confirmed = await showConfirmDialog(
      context,
      title: 'Delete song?',
      message:
          '"${track.title}" will be removed from your library, along with its audio file.',
      confirmLabel: 'Delete',
    );
    if (!confirmed || !mounted) return;
    try {
      await ref.read(libraryControllerProvider.notifier).deleteTrack(track);
    } catch (error) {
      _showError(error, 'Could not delete this song.');
    }
  }

  Future<void> _unlike(Track track) async {
    try {
      await ref.read(libraryControllerProvider.notifier).unlike(track);
    } catch (error) {
      _showError(error, 'Could not update like.');
    }
  }

  Future<void> _deletePlaylist(Playlist playlist) async {
    final confirmed = await showConfirmDialog(
      context,
      title: 'Delete playlist?',
      message: '"${playlist.title}" and its track list will be removed.',
      confirmLabel: 'Delete',
    );
    if (!confirmed || !mounted) return;
    try {
      await ref
          .read(libraryControllerProvider.notifier)
          .deletePlaylist(playlist);
    } catch (error) {
      _showError(error, 'Could not delete this playlist.');
    }
  }

  Future<void> _openCreatePlaylistDialog() async {
    final created = await showDialog<Playlist>(
      context: context,
      useRootNavigator: true,
      builder: (_) => const _CreatePlaylistDialog(),
    );
    if (!mounted || created == null) return;
    await context.push('/library/playlists/${created.playlistId}');
    if (!mounted) return;
    await _refresh();
  }

  Widget _buildBody(
    AsyncValue<LibrarySnapshot> library,
    LibrarySnapshot? snapshot,
    String? currentUserId,
  ) {
    if (snapshot != null) {
      return TabBarView(
        controller: _tabController,
        children: [
          SongsTab(
            tracks: snapshot.tracks,
            onDelete: _deleteTrack,
            currentUserId: currentUserId,
            onRefresh: _refresh,
          ),
          LikedTab(
            liked: snapshot.liked,
            onUnlike: _unlike,
            onRefresh: _refresh,
          ),
          PlaylistsTab(
            playlists: snapshot.playlists,
            onOpen: _openPlaylist,
            onDelete: _deletePlaylist,
            onRefresh: _refresh,
          ),
        ],
      );
    }
    if (library.isLoading) {
      return const Center(child: CircularProgressIndicator());
    }
    final error = library.error;
    return Center(
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: [
          Padding(
            padding: const EdgeInsets.symmetric(horizontal: 24),
            child: Text(
              error == null
                  ? 'Could not load your library.'
                  : friendlyErrorMessage(
                      error,
                      fallback: 'Could not load your library.',
                    ),
              textAlign: TextAlign.center,
            ),
          ),
          const SizedBox(height: 12),
          FilledButton(onPressed: _refresh, child: const Text('Retry')),
        ],
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final library = ref.watch(libraryControllerProvider);
    final currentUserId = ref.watch(currentUserIdProvider);
    final isPlaylistsTab = _tabController.index == 2;
    return Scaffold(
      appBar: AppBar(
        title: const Text('Library'),
        bottom: TabBar(
          controller: _tabController,
          tabs: const [
            Tab(text: 'Songs'),
            Tab(text: 'Liked'),
            Tab(text: 'Playlists'),
          ],
        ),
      ),
      body: _buildBody(library, library.value, currentUserId),
      floatingActionButton: isPlaylistsTab
          ? FloatingActionButton(
              key: const Key('new-playlist-fab'),
              tooltip: 'Create playlist',
              onPressed: _openCreatePlaylistDialog,
              child: const Icon(Icons.add),
            )
          : FloatingActionButton.extended(
              key: const Key('upload-fab'),
              onPressed: _openUpload,
              icon: const Icon(Icons.upload),
              label: const Text('Upload'),
            ),
    );
  }
}

class _CreatePlaylistDialog extends ConsumerStatefulWidget {
  const _CreatePlaylistDialog();

  @override
  ConsumerState<_CreatePlaylistDialog> createState() =>
      _CreatePlaylistDialogState();
}

class _CreatePlaylistDialogState extends ConsumerState<_CreatePlaylistDialog> {
  final TextEditingController _titleController = TextEditingController();
  final TextEditingController _descriptionController = TextEditingController();
  String? _error;
  bool _submitting = false;

  @override
  void initState() {
    super.initState();
    _titleController.addListener(_handleChanged);
  }

  void _handleChanged() {
    if (mounted) setState(() {});
  }

  @override
  void dispose() {
    _titleController.removeListener(_handleChanged);
    _titleController.dispose();
    _descriptionController.dispose();
    super.dispose();
  }

  bool get _canCreate =>
      !_submitting && _titleController.text.trim().isNotEmpty;

  Future<void> _create() async {
    if (!_canCreate) return;
    setState(() {
      _submitting = true;
      _error = null;
    });
    try {
      final description = _descriptionController.text.trim();
      final playlist = await ref
          .read(libraryControllerProvider.notifier)
          .createPlaylist(
            _titleController.text.trim(),
            description.isEmpty ? null : description,
          );
      if (!mounted) return;
      Navigator.of(context).pop(playlist);
    } catch (error) {
      if (!mounted) return;
      setState(() {
        _submitting = false;
        _error = error is AppException
            ? error.message
            : friendlyErrorMessage(
                error,
                fallback: 'Could not create playlist.',
              );
      });
    }
  }

  @override
  Widget build(BuildContext context) {
    return AlertDialog(
      title: const Text('New playlist'),
      content: Column(
        mainAxisSize: MainAxisSize.min,
        children: [
          TextField(
            key: const Key('playlist-title-field'),
            controller: _titleController,
            autofocus: true,
            decoration: const InputDecoration(labelText: 'Title'),
          ),
          const SizedBox(height: 12),
          TextField(
            key: const Key('playlist-description-field'),
            controller: _descriptionController,
            decoration: const InputDecoration(labelText: 'Description'),
          ),
          if (_error != null) ...[
            const SizedBox(height: 12),
            Text(
              _error!,
              style: TextStyle(color: Theme.of(context).colorScheme.error),
            ),
          ],
        ],
      ),
      actions: [
        TextButton(
          onPressed: () => Navigator.of(context).pop(),
          child: const Text('Cancel'),
        ),
        FilledButton(
          onPressed: _canCreate ? _create : null,
          child: const Text('Create'),
        ),
      ],
    );
  }
}
