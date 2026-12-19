import 'dart:typed_data';

const int kMaxAudioBytes = 50 * 1024 * 1024;
const int kMaxCoverBytes = 5 * 1024 * 1024;

class PickedAudio {
  const PickedAudio({
    required this.fileName,
    required this.durationMs,
    required this.bytes,
  });

  final String fileName;
  final int durationMs;
  final Uint8List bytes;
}

class PickedImage {
  const PickedImage({required this.bytes, required this.extension});

  final Uint8List bytes;

  /// File extension without a leading dot, lowercase.
  final String extension;
}

abstract class MediaFileReader {
  Future<PickedAudio?> pickAudio();
  Future<PickedImage?> pickCover();
}

/// Maps a cover file name, path, or bare extension to one of `jpg`, `png`,
/// or `webp`, defaulting to `jpg` for anything else.
String normalizeCoverExtension(String? fileNameOrExtension) {
  if (fileNameOrExtension == null) return 'jpg';
  final value = fileNameOrExtension.trim().toLowerCase();
  if (value.isEmpty) return 'jpg';

  final lastDot = value.lastIndexOf('.');
  final lastSlash = value.lastIndexOf('/');
  final lastBackslash = value.lastIndexOf(r'\');
  final lastSeparator = lastSlash > lastBackslash ? lastSlash : lastBackslash;

  final String extension;
  if (lastDot > lastSeparator) {
    extension = value.substring(lastDot + 1);
  } else {
    extension = value;
  }

  switch (extension) {
    case 'jpeg':
    case 'jpg':
      return 'jpg';
    case 'png':
      return 'png';
    case 'webp':
      return 'webp';
    default:
      return 'jpg';
  }
}
