import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

import '../../../core/utils/formatters.dart';
import 'upload_controller.dart';
import 'upload_providers.dart';

class UploadScreen extends ConsumerStatefulWidget {
  const UploadScreen({super.key});

  @override
  ConsumerState<UploadScreen> createState() => _UploadScreenState();
}

class _UploadScreenState extends ConsumerState<UploadScreen> {
  final TextEditingController _titleController = TextEditingController();
  final TextEditingController _artistController = TextEditingController();
  final TextEditingController _albumController = TextEditingController();

  @override
  void initState() {
    super.initState();
    _titleController.addListener(_handleTitleChanged);
    _artistController.addListener(_handleArtistChanged);
    _albumController.addListener(_handleAlbumChanged);
  }

  void _handleTitleChanged() {
    ref.read(uploadControllerProvider).setTitle(_titleController.text);
  }

  void _handleArtistChanged() {
    ref.read(uploadControllerProvider).setArtist(_artistController.text);
  }

  void _handleAlbumChanged() {
    ref.read(uploadControllerProvider).setAlbum(_albumController.text);
  }

  @override
  void dispose() {
    _titleController.removeListener(_handleTitleChanged);
    _artistController.removeListener(_handleArtistChanged);
    _albumController.removeListener(_handleAlbumChanged);
    _titleController.dispose();
    _artistController.dispose();
    _albumController.dispose();
    super.dispose();
  }

  Future<void> _pickAudio() async {
    final controller = ref.read(uploadControllerProvider);
    await controller.pickAudio();
    if (!mounted) return;
    final title = controller.state.title;
    if (_titleController.text != title) {
      _titleController.value = TextEditingValue(
        text: title,
        selection: TextSelection.collapsed(offset: title.length),
      );
    }
  }

  Future<void> _submit(UploadController controller) async {
    final track = await controller.upload();
    if (track != null && mounted) {
      Navigator.of(context).maybePop();
    }
  }

  @override
  Widget build(BuildContext context) {
    final controller = ref.watch(uploadControllerProvider);
    return ListenableBuilder(
      listenable: controller,
      builder: (context, _) {
        final s = controller.state;
        return Scaffold(
          appBar: AppBar(title: const Text('Upload')),
          body: ListView(
            padding: const EdgeInsets.all(16),
            children: [
              FilledButton.tonal(
                key: const Key('pick-audio-button'),
                onPressed: s.isUploading ? null : _pickAudio,
                child: const Text('Choose MP3'),
              ),
              if (s.fileName != null)
                Padding(
                  padding: const EdgeInsets.symmetric(vertical: 8),
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(s.fileName!, key: const Key('upload-file-name')),
                      Text(
                        formatDuration(s.durationMs),
                        key: const Key('upload-duration'),
                      ),
                    ],
                  ),
                ),
              TextField(
                key: const Key('upload-title'),
                controller: _titleController,
                decoration: const InputDecoration(labelText: 'Judul'),
              ),
              const SizedBox(height: 12),
              TextField(
                key: const Key('upload-artist'),
                controller: _artistController,
                decoration: const InputDecoration(labelText: 'Artis'),
              ),
              const SizedBox(height: 12),
              TextField(
                key: const Key('upload-album'),
                controller: _albumController,
                decoration: const InputDecoration(labelText: 'Album'),
              ),
              const SizedBox(height: 12),
              OutlinedButton(
                key: const Key('pick-cover-button'),
                onPressed: s.isUploading ? null : controller.pickCover,
                child: const Text('Choose cover (optional)'),
              ),
              if (s.coverName != null)
                Padding(
                  padding: const EdgeInsets.symmetric(vertical: 8),
                  child: Text(
                    s.coverName!,
                    key: const Key('upload-cover-name'),
                  ),
                ),
              if (s.error != null)
                Row(
                  children: [
                    Expanded(
                      child: Text(
                        s.error!,
                        key: const Key('upload-error'),
                      ),
                    ),
                    TextButton(
                      key: const Key('upload-dismiss'),
                      onPressed: controller.dismissError,
                      child: const Text('Dismiss'),
                    ),
                  ],
                ),
              const SizedBox(height: 16),
              FilledButton(
                key: const Key('upload-submit'),
                onPressed: controller.canUpload
                    ? () => _submit(controller)
                    : null,
                child: s.isUploading
                    ? SizedBox(
                        width: 20,
                        height: 20,
                        child: CircularProgressIndicator(
                          strokeWidth: 2,
                          color: Theme.of(context).colorScheme.onPrimary,
                        ),
                      )
                    : const Text('Upload'),
              ),
            ],
          ),
        );
      },
    );
  }
}
