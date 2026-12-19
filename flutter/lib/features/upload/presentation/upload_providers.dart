import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../library/presentation/library_providers.dart';
import '../data/file_picker_media_reader.dart';
import '../domain/media_file_reader.dart';
import 'upload_controller.dart';

final mediaFileReaderProvider = Provider<MediaFileReader>(
  (ref) => const FilePickerMediaReader(),
);

final uploadControllerProvider = Provider.autoDispose<UploadController>((ref) {
  final controller = UploadController(
    reader: ref.watch(mediaFileReaderProvider),
    trackRepository: ref.watch(trackRepositoryProvider),
  );
  ref.onDispose(controller.dispose);
  return controller;
});
