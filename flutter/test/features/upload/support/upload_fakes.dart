import 'dart:async';
import 'dart:typed_data';

import 'package:sonara/features/upload/domain/media_file_reader.dart';

class FakeMediaFileReader implements MediaFileReader {
  PickedAudio? audio;
  PickedImage? cover;
  Object? audioError;
  Object? coverError;
  Completer<void>? audioCompleter;
  Completer<void>? coverCompleter;
  int pickAudioCalls = 0;
  int pickCoverCalls = 0;

  @override
  Future<PickedAudio?> pickAudio() async {
    pickAudioCalls++;
    final gate = audioCompleter;
    if (gate != null) await gate.future;
    final error = audioError;
    if (error != null) {
      throw error == true ? Exception('audio read failed') : error;
    }
    return audio;
  }

  @override
  Future<PickedImage?> pickCover() async {
    pickCoverCalls++;
    final gate = coverCompleter;
    if (gate != null) await gate.future;
    final error = coverError;
    if (error != null) {
      throw error == true ? Exception('cover read failed') : error;
    }
    return cover;
  }
}

PickedAudio fakePickedAudio({
  String fileName = 'My Song.mp3',
  int durationMs = 212000,
  List<int>? bytes,
}) {
  return PickedAudio(
    fileName: fileName,
    durationMs: durationMs,
    bytes: Uint8List.fromList(bytes ?? [1]),
  );
}

PickedImage fakePickedImage({
  String extension = 'png',
  List<int>? bytes,
}) {
  return PickedImage(
    bytes: Uint8List.fromList(bytes ?? [2]),
    extension: extension,
  );
}
