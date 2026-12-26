import 'dart:io';
import 'dart:typed_data';

import 'package:audio_metadata_reader/audio_metadata_reader.dart';

import '../../../core/utils/formatters.dart';

Future<int> readAudioDurationMs({
  required String? path,
  required Uint8List bytes,
}) async {
  File? tempFile;
  try {
    final File source;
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
