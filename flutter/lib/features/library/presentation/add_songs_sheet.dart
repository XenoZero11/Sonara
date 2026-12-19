import 'package:material_ui/material_ui.dart';

import '../../../core/errors/app_exception.dart';
import '../../../core/widgets/confirm_dialog.dart';
import '../domain/track.dart';
import 'playlist_detail_controller.dart';

/// Bottom sheet listing library songs not yet in the playlist.
class AddSongsSheet extends StatefulWidget {
  const AddSongsSheet({super.key, required this.controller});

  final PlaylistDetailController controller;

  @override
  State<AddSongsSheet> createState() => _AddSongsSheetState();
}

class _AddSongsSheetState extends State<AddSongsSheet> {
  List<Track>? _tracks;
  bool _loading = true;
  String? _error;

  @override
  void initState() {
    super.initState();
    _load();
  }

  Future<void> _load() async {
    try {
      final tracks = await widget.controller.availableForAdd();
      if (!mounted) return;
      setState(() {
        _tracks = tracks;
        _loading = false;
        _error = null;
      });
    } catch (e) {
      if (!mounted) return;
      setState(() {
        _error = e is AppException ? e.message : 'Could not load your library.';
        _loading = false;
      });
    }
  }

  void _retry() {
    setState(() {
      _loading = true;
      _error = null;
    });
    _load();
  }

  Future<void> _add(Track track) async {
    try {
      await widget.controller.addTrack(track);
      if (!mounted) return;
      setState(() {
        _tracks = [
          for (final entry in _tracks ?? const <Track>[])
            if (entry.videoId != track.videoId) entry,
        ];
      });
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(content: Text('Added to playlist')),
      );
    } catch (e) {
      if (!mounted) return;
      showErrorMessage(
        context,
        e is AppException
            ? e.message
            : 'Could not add the track to this playlist.',
      );
    }
  }

  Widget _buildContent(BuildContext context) {
    if (_loading) {
      return const Padding(
        padding: EdgeInsets.all(24),
        child: Center(child: CircularProgressIndicator()),
      );
    }
    final error = _error;
    if (error != null) {
      return Padding(
        padding: const EdgeInsets.symmetric(vertical: 24),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            Text(error, textAlign: TextAlign.center),
            const SizedBox(height: 12),
            FilledButton(onPressed: _retry, child: const Text('Retry')),
          ],
        ),
      );
    }
    final tracks = _tracks ?? const <Track>[];
    if (tracks.isEmpty) {
      return const Padding(
        padding: EdgeInsets.symmetric(vertical: 24),
        child: Center(
          child: Text(
            'All songs in your library are already in this playlist.',
            textAlign: TextAlign.center,
          ),
        ),
      );
    }
    return ListView.builder(
      shrinkWrap: true,
      itemCount: tracks.length,
      itemBuilder: (context, index) {
        final track = tracks[index];
        return ListTile(
          key: ValueKey('add-song-row-${track.videoId}'),
          contentPadding: EdgeInsets.zero,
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
          trailing: TextButton(
            key: Key('add-song-${track.videoId}'),
            onPressed: () => _add(track),
            child: const Text('Add'),
          ),
        );
      },
    );
  }

  @override
  Widget build(BuildContext context) {
    return SafeArea(
      child: Padding(
        padding: EdgeInsets.fromLTRB(
          16,
          16,
          16,
          16 + MediaQuery.of(context).viewInsets.bottom,
        ),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Text('Add songs', style: Theme.of(context).textTheme.titleLarge),
            const SizedBox(height: 8),
            Flexible(child: _buildContent(context)),
          ],
        ),
      ),
    );
  }
}
