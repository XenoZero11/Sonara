import 'dart:io';
import 'dart:typed_data';

import 'package:audio_metadata_reader/audio_metadata_reader.dart';
import 'package:file_picker/file_picker.dart';

import '../../../core/errors/app_exception.dart';
import '../../../core/utils/formatters.dart';
import '../domain/media_file_reader.dart';

void validateAudioSize(int bytes) {
  if (bytes == 0) {
    throw const ValidationException('Audio file is empty');
  }
  if (bytes > kMaxAudioBytes) {
    throw const ValidationException('Audio file exceeds the 50 MB limit');
  }
}

void validateCoverSize(int bytes) {
  if (bytes == 0) {
    throw const ValidationException('Cover image is empty');
  }
  if (bytes > kMaxCoverBytes) {
    throw const ValidationException('Cover image exceeds the 5 MB limit');
  }
}

class FilePickerMediaReader implements MediaFileReader {
  const FilePickerMediaReader();

  @override
  Future<PickedAudio?> pickAudio() async {
    final List<PlatformFile> files;
    try {
      files = await FilePicker.pickFiles(
        type: FileType.custom,
        allowedExtensions: const ['mp3'],
      );
    } catch (_) {
      throw const AppException('Could not read that audio file.');
    }
    if (files.isEmpty) return null;
    final file = files.single;

    final knownSize = await _knownFileSize(file);
    if (knownSize != null) validateAudioSize(knownSize);

    final Uint8List bytes;
    try {
      bytes = await file.readAsBytes();
    } catch (_) {
      throw const AppException('Could not read that audio file.');
    }

    validateAudioSize(bytes.length);

    final durationMs = await _readDurationMs(file, bytes);

    return PickedAudio(
      fileName: file.name,
      durationMs: durationMs,
      bytes: bytes,
    );
  }

  @override
  Future<PickedImage?> pickCover() async {
    final List<PlatformFile> files;
    try {
      files = await FilePicker.pickFiles(
        type: FileType.custom,
        allowedExtensions: const ['jpg', 'jpeg', 'png', 'webp'],
      );
    } catch (_) {
      throw const AppException('Could not read that cover image.');
    }
    if (files.isEmpty) return null;
    final file = files.single;

    final knownSize = await _knownFileSize(file);
    if (knownSize != null) validateCoverSize(knownSize);

    final Uint8List bytes;
    try {
      bytes = await file.readAsBytes();
    } catch (_) {
      throw const AppException('Could not read that cover image.');
    }

    validateCoverSize(bytes.length);

    final extension = normalizeCoverExtension(file.extension ?? file.name);
    return PickedImage(bytes: bytes, extension: extension);
  }

  Future<int?> _knownFileSize(PlatformFile file) async {
    final cached = file.lengthSync();
    if (cached != null) return cached;
    try {
      return await file.length();
    } catch (_) {
      return null;
    }
  }

  Future<int> _readDurationMs(PlatformFile file, Uint8List bytes) async {
    File? tempFile;
    try {
      final File source;
      final path = file.path;
      if (path != null && path.isNotEmpty) {
        source = File(path);
      } else {
        tempFile = File(
          '${Directory.systemTemp.path}${Platform.pathSeparator}'
          'sonara_meta_${DateTime.now().microsecondsSinceEpoch}.mp3',
        );
        await tempFile.writeAsBytes(bytes, flush: false);
        source = tempFile;
      }
      final metadata = readMetadata(source, getImage: false);
      final duration = metadata.duration;
      if (duration == null) return 0;
      return clampDurationMs(duration.inMilliseconds);
    } catch (_) {
      return 0;
    } finally {
      if (tempFile != null) {
        try {
          if (await tempFile.exists()) {
            await tempFile.delete();
          }
        } catch (_) {
          // Best-effort cleanup of the metadata scratch file.
        }
      }
    }
  }
}
